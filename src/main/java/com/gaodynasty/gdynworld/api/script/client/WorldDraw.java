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
    private org.joml.Quaternionf glbRotation;

    public WorldDraw(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cam, float partialTick) {
        this(pose, buffers, cam, partialTick, Stage.TRANSLUCENT);
    }

    public WorldDraw(PoseStack pose, MultiBufferSource.BufferSource buffers, Vec3 cam, float partialTick, Stage stage) {
        this.stage = stage;
        this.pose = pose;
        this.buffers = buffers;
        this.cam = cam;
        this.partialTick = partialTick;
    }

    public Vec3 camera() {
        return cam;
    }

    public Stage stage() {
        return stage;
    }

    /** 独立 GLB 的世界姿态。glTF +Y 朝上，位置单位为格。未加载完成时返回 false。 */
    public boolean glb(com.gaodynasty.gdynworld.api.script.ScriptModel model, Vec3 at,
                       org.joml.Quaterniondc orientation) {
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
            return ClientModels.draw(model,pose,buffers,LevelRenderer.getLightColor(level,block),at.distanceToSqr(cam));
        } finally { pose.popPose(); }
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

    /** 世界空间四边形，按轮廓顺序提供顶点。三角形可重复最后一个点。 */
    public void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int argb) {
        var out = buffers.getBuffer(RenderType.debugQuads());
        var matrix = pose.last().pose();
        out.addVertex(matrix,(float)(a.x-cam.x),(float)(a.y-cam.y),(float)(a.z-cam.z)).setColor(argb);
        out.addVertex(matrix,(float)(b.x-cam.x),(float)(b.y-cam.y),(float)(b.z-cam.z)).setColor(argb);
        out.addVertex(matrix,(float)(c.x-cam.x),(float)(c.y-cam.y),(float)(c.z-cam.z)).setColor(argb);
        out.addVertex(matrix,(float)(d.x-cam.x),(float)(d.y-cam.y),(float)(d.z-cam.z)).setColor(argb);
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
        buffers.endBatch(RenderType.lines());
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
