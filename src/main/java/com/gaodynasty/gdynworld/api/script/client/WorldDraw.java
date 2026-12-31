package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.control.GhostBlocks;
import com.gaodynasty.gdynworld.internal.client.control.XrayRenderTypes;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 客户端脚本在世界里画东西的入口（世界坐标，引擎负责减去镜头位置、合批）。颜色都是 ARGB。
 * 虚影方块有每帧上限，超过的不画。
 */
public final class WorldDraw {
    /** 每帧最多画多少个虚影方块。 */
    public static final int MAX_GHOSTS = 6000;

    private final PoseStack pose;
    private final MultiBufferSource.BufferSource buffers;
    private final MultiBufferSource target;
    private final Vec3 cam;
    private final float partialTick;
    private int ghostBudget = MAX_GHOSTS;

    /**
     * 渲染阶段（{@code ClientScript.renderStage} 收到的）：天空之后、实心方块之后、实体之后、半透明方块之后（{@code renderWorld} 也在这），
     * 粒子之后、天气之后。挑合适的阶段画：要被半透明挡住的早画，要盖在粒子上的晚画。
     */
    public enum Stage { SKY, SOLID, ENTITIES, TRANSLUCENT, PARTICLES, WEATHER }

    private final Stage stage;
    private boolean ghosts;
    private int damage, damageBatches;

    /** 0 disables overlay, 1..10 select vanilla destroy stages. Restore the returned value in finally. */
    public int damageStage(int value) {
        int old=damage;
        damage=Math.clamp(value,0,10);
        return old;
    }
    private RenderType damageType() {
        if(damage==0) return null;
        damageBatches|=1<<(damage-1);
        return net.minecraft.client.resources.model.ModelBakery.DESTROY_TYPES.get(damage-1);
    }
    private org.joml.Quaternionf glbRotation;

    public WorldDraw(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cam, float partialTick) {
        this(pose, buffers, cam, partialTick, Stage.TRANSLUCENT);
    }

    public WorldDraw(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cam, float partialTick, Stage stage) {
        this.stage = stage;
        this.pose = pose;
        this.buffers = buffers;
        this.target = buffers;
        this.cam = cam;
        this.partialTick = partialTick;
    }

    /** 引擎用：给阴影和额外视图收 GLB 模型，只有 {@link #glb} 能用。 */
    public WorldDraw(PoseStack pose, com.gaodynasty.gdynworld.internal.client.asset.SecondaryBuffers view, Vec3 cam, float partialTick) {
        this.stage = Stage.ENTITIES;
        this.pose = pose;
        this.buffers = null;
        this.target = view;
        this.cam = cam;
        this.partialTick = partialTick;
    }

    public Vec3 camera() {
        return cam;
    }

    public Stage stage() {
        return stage;
    }

    /** Immutable world transform in blocks. Quaternion is normalized when captured. */
    public record GlbInstance(Vec3 position,double x,double y,double z,double w,double sampleSeconds,GlbPose animation) {
        public GlbInstance(Vec3 position,double x,double y,double z,double w,double sampleSeconds) {
            this(position,x,y,z,w,sampleSeconds,null);
        }
        public GlbInstance(Vec3 position,org.joml.Quaterniondc q,GlbPose animation) {
            this(position,q.x(),q.y(),q.z(),q.w(),Double.NaN,java.util.Objects.requireNonNull(animation));
        }
        public GlbInstance(Vec3 position,double x,double y,double z,double w) {
            this(position,x,y,z,w,Double.NaN);
        }
        /** Explicit local clip time in seconds, looping at clip duration. NaN follows model speed. */
        public GlbInstance(Vec3 position,org.joml.Quaterniondc q,double sampleSeconds) {
            this(position,q.x(),q.y(),q.z(),q.w(),sampleSeconds);
        }
        public GlbInstance(Vec3 position,org.joml.Quaterniondc q) {
            this(position,q.x(),q.y(),q.z(),q.w());
        }
        public GlbInstance {
            if (sampleSeconds<0 || Double.isInfinite(sampleSeconds) || animation!=null && !Double.isNaN(sampleSeconds)) throw new IllegalArgumentException("Invalid clip time");
            double norm=Math.sqrt(x*x+y*y+z*z+w*w);
            if(!Double.isFinite(position.lengthSqr()) || !(norm>1e-10 && Double.isFinite(norm)))
                throw new IllegalArgumentException("Invalid GLB instance");
            x/=norm; y/=norm; z/=norm; w/=norm;
        }
    }

    /** Render thread only. Submit visible copies of one model with independent animation tracks during one stage.
     * Returns number submitted via hardware instancing. Remaining copies follow glb()
     * including resource loading and shader pack fallback. No list retained. */
    public int glbInstances(com.gaodynasty.gdynworld.api.script.ScriptModel model,java.util.List<GlbInstance> copies) {
        if(copies.isEmpty()) return 0;
        if(damage==0 && dents==null && copies.size()>1 && model.geometry().endsWith(".glb")) {
            int count=com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.drawInstances(
                    this,model,copies,pose.last(),buffers,cam);
            if(count>=0) return count;
        }
        float[] all=dents;
        for(var copy:copies) dents(all).drawCopy(model,copy);
        dents=null;
        return 0;
    }

    public boolean drawCopy(com.gaodynasty.gdynworld.api.script.ScriptModel model,GlbInstance copy) {
        return glb(model,copy.position(),new org.joml.Quaterniond(copy.x(),copy.y(),copy.z(),copy.w()),copy);
    }

    private float[] dents;

    /**
     * 下一次 {@link #glb} 画的模型带几个坑，画完自动清（没画成也清）。每个坑 8 个数：中心 xyz、半径、往里的方向 xyz（单位长）、深度；最多 8 个，多的不要。
     * 坐标是 GLB 文件自己的坐标、静止姿势（挂载偏移和缩放之前）。只挪已有的顶点：整面只有几个顶点的大平板看不出坑，要坑的地方建模时多分几段。
     */
    public WorldDraw dents(@javax.annotation.Nullable float[] data) {
        dents=data==null || data.length<8?null:data;
        return this;
    }

    /** 独立 GLB 的世界姿态。glTF +Y 朝上，位置单位为格。未加载完成时返回 false。 */
    public boolean glb(com.gaodynasty.gdynworld.api.script.ScriptModel model, Vec3 at,
                       org.joml.Quaterniondc orientation) {
        return glb(model,at,orientation,null);
    }

    private boolean glb(com.gaodynasty.gdynworld.api.script.ScriptModel model,Vec3 at,
                        org.joml.Quaterniondc orientation,GlbInstance instance) {
        float[] carved=dents;
        dents=null;
        var level=Minecraft.getInstance().level;
        if(level==null || !model.geometry().endsWith(".glb") || !Double.isFinite(at.lengthSqr())
                || !Double.isFinite(orientation.lengthSquared()) || orientation.lengthSquared()<1e-20) return false;
        var block=BlockPos.containing(at);
        if(!level.hasChunkAt(block)) return false;
        pose.pushPose();
        try {
            pose.translate(at.x-cam.x,at.y-cam.y,at.z-cam.z);
            // GlbModel applies the humanoid Y/Z flip internally. Undo it for a world-space root.
            if(glbRotation==null) glbRotation=new org.joml.Quaternionf();
            glbRotation.set(orientation).normalize().mul(1,0,0,0);
            pose.mulPose(glbRotation);
            com.gaodynasty.gdynworld.internal.client.asset.GlbDents.set(carved);
            return ClientModels.drawAttached(model,pose,target,com.gaodynasty.gdynworld.internal.client.physics.WorldLight.at(level,at,1),at.distanceToSqr(cam),null,null,damageType(),instance);
        } finally {
            com.gaodynasty.gdynworld.internal.client.asset.GlbDents.clear();
            pose.popPose();
        }
    }

    /**
     * 用脚本着色器现画一块网格（这一帧画完就没了，每帧要画就每帧调）：{@code origin} 是网格原点的世界坐标。
     * 着色器、uniform、贴图和 {@code ClientShaders} 一样；{@code Time} 是游戏时间（秒）。拖尾、刀光这种每帧在变的用它。
     */
    public void shaderMesh(String shader, Mesh mesh, Vec3 origin, com.gaodynasty.gdynworld.api.script.Shaders.Look look) {
        flush();   // 先把前面攒的提交掉，顺序不乱
        com.gaodynasty.gdynworld.internal.client.fx.ShaderFx.drawNow(net.minecraft.resources.ResourceLocation.parse(shader), look, mesh,
                origin, cam, pose.last().pose(), partialTick);
    }

    /**
     * 残影：把实体（用它现在的动作）半透明地画在 {@code at}、朝向 {@code yaw}（度）。{@code argb} 的透明度是残影的透明度、RGB 乘上去染色。
     * NPC 只画皮肤一层。脚本自己记下位置、每帧画、慢慢降透明度就是渐隐残影。
     */
    public void afterimage(net.minecraft.world.entity.Entity entity, Vec3 at, float yaw, int argb) {
        ghosts = true;
        com.gaodynasty.gdynworld.internal.client.fx.Afterimages.draw(pose, buffers, cam, entity, at, yaw, argb, partialTick);
    }

    public float partialTick() {
        return partialTick;
    }

    /** 世界空间线段，沿用原版线框的深度测试和批次。 */
    public void line(Vec3 from, Vec3 to, int argb) {
        var delta = to.subtract(from);
        double length = delta.length();
        if (!(length > 1e-8) || !Double.isFinite(length)) return;
        float x = (float)(delta.x / length), y = (float)(delta.y / length), z = (float)(delta.z / length);
        var out = buffers.getBuffer(RenderType.lines());
        var transform = pose.last();
        out.addVertex(transform.pose(), (float)(from.x - cam.x), (float)(from.y - cam.y), (float)(from.z - cam.z))
                .setColor(argb).setNormal(transform, x, y, z);
        out.addVertex(transform.pose(), (float)(to.x - cam.x), (float)(to.y - cam.y), (float)(to.z - cam.z))
                .setColor(argb).setNormal(transform, x, y, z);
    }

    /**
     * 沿一串点画一根贴着方块贴图的管子：绳子、弹簧、铁轨、电缆。受光照，会被挡住。{@code half} 是半粗，{@code sides} 是几个面（4 是方的）。
     * {@code up} 是截面朝上的方向，和路线平行的地方自动换一个。
     */
    public void tube(java.util.List<Vec3> points, double half, int sides, Vec3 up, BlockState skin) {
        if (points.size() < 2) return;
        var mc = Minecraft.getInstance();
        var sprite = mc.getBlockRenderer().getBlockModelShaper().getParticleIcon(skin);
        var out = buffers.getBuffer(RenderType.entitySolid(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS));
        var last = pose.last();
        Vec3[] was = null, dirs = null;
        int light = 0;
        double run = 0;
        Vec3 side = null;
        for (int i = 0; i < points.size(); i++) {
            Vec3 p = points.get(i), f = points.get(Math.min(points.size() - 1, i + 1)).subtract(points.get(Math.max(0, i - 1)));
            if (f.lengthSqr() < 1e-12) continue;
            f = f.normalize();
            // 截面跟着上一段走，不会突然扭一下
            Vec3 r = side == null ? f.cross(Math.abs(f.dot(up)) > 0.98 ? new Vec3(up.y, up.z, up.x) : up) : side.subtract(f.scale(side.dot(f)));
            if (r.lengthSqr() < 1e-9) r = f.cross(new Vec3(0.3, 0.8, 0.5));
            side = r = r.normalize();
            Vec3 u = r.cross(f);
            Vec3[] ring = new Vec3[sides], n = new Vec3[sides];
            for (int k = 0; k < sides; k++) {
                double a = Math.PI * 2 * (k + 0.5) / sides;
                n[k] = r.scale(Math.cos(a)).add(u.scale(Math.sin(a)));
                ring[k] = p.add(n[k].scale(half * (sides == 4 ? 1.4142 : 1))).subtract(cam);
            }
            int now = mc.level == null ? 0xF000F0 : LevelRenderer.getLightColor(mc.level, BlockPos.containing(p));
            if (was != null) {
                double go = points.get(i).distanceTo(points.get(i - 1));
                float v0 = (float) (run - Math.floor(run)), v1 = (float) Math.min(1, v0 + go);
                run += go;
                for (int k = 0; k < sides; k++) {
                    int m = (k + 1) % sides;
                    Vec3 mid = sides == 4 ? dirs[k].add(dirs[m]).normalize() : null;
                    float u0 = (float) k / sides * 0.5F, u1 = u0 + 0.5F / sides;
                    corner(out, last, was[k], mid != null ? mid : dirs[k], sprite.getU(u0), sprite.getV(v0), light);
                    corner(out, last, was[m], mid != null ? mid : dirs[m], sprite.getU(u1), sprite.getV(v0), light);
                    corner(out, last, ring[m], mid != null ? mid : n[m], sprite.getU(u1), sprite.getV(v1), now);
                    corner(out, last, ring[k], mid != null ? mid : n[k], sprite.getU(u0), sprite.getV(v1), now);
                }
            }
            was = ring;
            dirs = n;
            light = now;
        }
    }

    private static void corner(com.mojang.blaze3d.vertex.VertexConsumer out, PoseStack.Pose p, Vec3 at, Vec3 n, float u, float v, int light) {
        out.addVertex(p.pose(), (float) at.x, (float) at.y, (float) at.z).setColor(-1).setUv(u, v)
                .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, (float) n.x, (float) n.y, (float) n.z);
    }

    /** 世界空间四边形，按轮廓顺序提供顶点。三角形可重复最后一个点。 */
    public void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int argb) {
        var out = buffers.getBuffer(RenderType.debugQuads());
        var matrix = pose.last().pose();
        out.addVertex(matrix,(float)(a.x-cam.x),(float)(a.y-cam.y),(float)(a.z-cam.z)).setColor(argb);
        out.addVertex(matrix,(float)(b.x-cam.x),(float)(b.y-cam.y),(float)(b.z-cam.z)).setColor(argb);
        out.addVertex(matrix,(float)(c.x-cam.x),(float)(c.y-cam.y),(float)(c.z-cam.z)).setColor(argb);
        out.addVertex(matrix,(float)(d.x-cam.x),(float)(d.y-cam.y),(float)(d.z-cam.z)).setColor(argb);
        if(damage>0) {
            var layer=buffers.getBuffer(damageType());
            var normal=b.subtract(a).cross(c.subtract(a)).normalize();
            damageCorner(layer,a,normal,0,0);
            damageCorner(layer,b,normal,1,0);
            damageCorner(layer,c,normal,1,1);
            damageCorner(layer,d,normal,0,1);
        }
    }

    private void damageCorner(com.mojang.blaze3d.vertex.VertexConsumer out,Vec3 point,Vec3 n,float u,float v) {
        out.addVertex(pose.last().pose(),(float)(point.x-cam.x),(float)(point.y-cam.y),(float)(point.z-cam.z))
                .setColor(-1).setUv(u,v).setLight(0xf000f0).setNormal(pose.last(),(float)n.x,(float)n.y,(float)n.z);
    }

    /** 线框（会被方块挡住）。 */
    public void lineBox(AABB box, int argb) {
        LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), box.move(-cam.x, -cam.y, -cam.z),
                r(argb), g(argb), b(argb), a(argb));
    }

    /** 透视线框（隔着地形也看得到，挖到地下的框用）。 */
    public void xrayLineBox(AABB box, int argb) {
        LevelRenderer.renderLineBox(pose, buffers.getBuffer(XrayRenderTypes.LINES), box.move(-cam.x, -cam.y, -cam.z),
                r(argb), g(argb), b(argb), a(argb));
    }

    /** 透视四边形（隔着东西也看得到，箭头、标记用），顶点顺序同 {@link #quad}。 */
    public void xrayQuad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int argb) {
        var out = buffers.getBuffer(XrayRenderTypes.QUADS);
        for (Vec3 v : new Vec3[]{a, b, c, d})
            out.addVertex(pose.last().pose(), (float) (v.x - cam.x), (float) (v.y - cam.y), (float) (v.z - cam.z)).setColor(argb);
    }

    /** 半透明的实心框。 */
    public void fillBox(AABB box, int argb) {
        AABB m = box.move(-cam.x, -cam.y, -cam.z);
        LevelRenderer.addChainedFilledBoxVertices(pose, buffers.getBuffer(RenderType.debugFilledBox()),
                m.minX, m.minY, m.minZ, m.maxX, m.maxY, m.maxZ, r(argb), g(argb), b(argb), a(argb));
    }

    /** 虚影方块：{@code tint} 的 RGB 乘到方块模型上，alpha 是透明度。返回还能不能画（到了每帧上限就是 false）。 */
    public boolean ghostBlock(BlockPos pos, BlockState state, int tint) {
        if (ghostBudget <= 0) {
            return false;
        }
        ghostBudget--;
        var mc = Minecraft.getInstance();
        GhostBlocks.draw(pose, buffers, Sheets.translucentCullBlockSheet(), mc.getBlockRenderer(), cam, pos, state,
                r(tint), g(tint), b(tint), (tint >>> 24) & 0xFF);
        return true;
    }

    /** 引擎用：这一帧画完，提交各批。 */
    public void flush() {
        if (ghosts) {
            ghosts = false;
            buffers.endBatch();   // 残影用了实体的各种渲染类型：全部提交
        }
        buffers.endBatch(Sheets.translucentCullBlockSheet());
        buffers.endBatch(RenderType.debugFilledBox());
        buffers.endBatch(RenderType.debugQuads());
        for(int bits=damageBatches;bits!=0;bits&=bits-1)
            buffers.endBatch(net.minecraft.client.resources.model.ModelBakery.DESTROY_TYPES.get(Integer.numberOfTrailingZeros(bits)));
        damageBatches=damage=0;
        buffers.endBatch(RenderType.lines());
        buffers.endBatch(XrayRenderTypes.QUADS);
        buffers.endBatch(XrayRenderTypes.LINES);
    }

    private static float a(int c) {
        return ((c >>> 24) & 0xFF) / 255.0F;
    }

    private static float r(int c) {
        return ((c >> 16) & 0xFF) / 255.0F;
    }

    private static float g(int c) {
        return ((c >> 8) & 0xFF) / 255.0F;
    }

    private static float b(int c) {
        return (c & 0xFF) / 255.0F;
    }
}
