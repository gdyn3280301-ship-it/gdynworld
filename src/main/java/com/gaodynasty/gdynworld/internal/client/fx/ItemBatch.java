package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.npc.NpcBatch;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.ARBInstancedArrays;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.opengl.GL33C.*;

/**
 * 同一种物品一起画：网格留在显卡上，每一份只交一个姿态和光照，一次提交画完（掉落物、展示框、物品展示实体、生物手里的物品都从
 * {@code ItemRenderer.render} 这一个口子进来，不分是谁在画）。位置、转动、浮动、叠几份仍是原版算的，所以样子不变。
 * <ul>
 *   <li>上一帧画了 {@value #HOT} 份以上的模型才接管，平常场景照原版走；</li>
 *   <li>附魔光效、自定义渲染器、半透明贴图、带受伤颜色的、多层模型照原版画；</li>
 *   <li>离得远、厚度不到一个像素的平面物品只画正反两面，省掉几百个侧边小面。</li>
 * </ul>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ItemBatch {
    private static final int HOT = 8, COOL = 4, KEEP = 600, VERTEX = 32, COPY = 13;
    private static final int[] UNTINTED = {};
    static final RenderType SHADOW = RenderType.entityShadow(ResourceLocation.withDefaultNamespace("textures/misc/shadow.png"));
    private static final RenderType ORB = RenderType.itemEntityTranslucentCull(ResourceLocation.withDefaultNamespace("textures/entity/experience_orb.png"));

    /** 一个模型（姿势变换之前的）画了多少份。 */
    private static final class Use {
        int seen, idle;
        boolean hot;
    }

    /** 变换以后真正要画的模型。 */
    private static final class Shape {
        boolean opaque, flat, tinted;
        final List<BakedQuad> quads = new ArrayList<>();
        int[] tintIndexes = UNTINTED;
        final List<Mesh> meshes = new ArrayList<>(1);
        int idle;
    }

    private static final class Mesh {
        final int[] tints;
        int vao, vbo, ibo, all, faces, idle;
        /** 每份 13 个数：三行姿态、光照。 */
        float[] near = new float[COPY * 32], far = new float[0];
        int nears, fars;

        Mesh(int[] tints) {
            this.tints = tints;
        }

        void add(Matrix4f m, float light, boolean distant) {
            float[] to = distant ? far : near;
            int at = (distant ? fars++ : nears++) * COPY;
            if (at + COPY > to.length) {
                to = Arrays.copyOf(to, Math.max(COPY * 32, to.length * 2));
                if (distant) far = to; else near = to;
            }
            to[at] = m.m00(); to[at + 1] = m.m10(); to[at + 2] = m.m20(); to[at + 3] = m.m30();
            to[at + 4] = m.m01(); to[at + 5] = m.m11(); to[at + 6] = m.m21(); to[at + 7] = m.m31();
            to[at + 8] = m.m02(); to[at + 9] = m.m12(); to[at + 10] = m.m22(); to[at + 11] = m.m32();
            to[at + 12] = light;
        }

        void free() {
            if (vao == 0) return;
            glDeleteVertexArrays(vao);
            glDeleteBuffers(vbo);
            glDeleteBuffers(ibo);
        }
    }

    private static final Map<BakedModel, Use> USES = new IdentityHashMap<>();
    private static final Map<BakedModel, Shape> SHAPES = new IdentityHashMap<>();
    private static final List<Mesh> WAITING = new ArrayList<>();
    private static final Matrix4f MATRIX = new Matrix4f();
    private static final int[] TINTS = new int[8];
    private static boolean active, failed;
    private static float farScale;
    private static int program, copies;
    private static ByteBuffer staging;
    /** 上一帧（测试和性能面板看）。 */
    private static int drawnCopies, drawnCalls;

    public static String stats() {
        return drawnCopies + " copies in " + drawnCalls + " draws, " + SHAPES.size() + " models on the card";
    }

    /** 代替原版画这一份；返回 false 就照原版。 */
    public static boolean draw(ItemStack stack, ItemDisplayContext context, boolean left, PoseStack pose, MultiBufferSource buffers, int light, int overlay, BakedModel model) {
        if (!active || stack.isEmpty() || overlay != OverlayTexture.NO_OVERLAY) return false;
        Use use = USES.computeIfAbsent(model, m -> new Use());
        use.seen++;
        if (!use.hot || stack.hasFoil() || stack.is(Items.TRIDENT) || stack.is(Items.SPYGLASS)) return false;
        if (!(buffers instanceof Small) && !NpcBatch.world(buffers)) return false;
        pose.pushPose();
        try {
            BakedModel posed = ClientHooks.handleCameraTransforms(pose, model, context, left);
            Shape shape = SHAPES.get(posed);
            if (shape == null) SHAPES.put(posed, shape = shape(posed, stack));
            shape.idle = 0;
            if (!shape.opaque) return false;
            boolean solid = !(stack.getItem() instanceof BlockItem b) || !(b.getBlock() instanceof HalfTransparentBlock) && !(b.getBlock() instanceof StainedGlassPaneBlock);
            if (!plain(posed, stack, solid)) return false;
            Mesh mesh = mesh(shape, stack);
            if (mesh == null) return false;
            pose.translate(-0.5F, -0.5F, -0.5F);
            Matrix4f m = MATRIX.set(pose.last().pose());
            boolean distant = false;
            if (shape.flat) {
                double x = m.m30(), y = m.m31(), z = m.m32();
                double thick = m.m20() * m.m20() + m.m21() * m.m21() + m.m22() * m.m22();
                distant = thick * farScale * farScale < x * x + y * y + z * z;
            }
            if (mesh.nears + mesh.fars == 0) WAITING.add(mesh);
            mesh.add(m, (light >> 4 & 15) + (light >> 20 & 15) * 16, distant);
            mesh.idle = 0;
            copies++;
            return true;
        } finally {
            pose.popPose();
        }
    }

    /** 只有一层、用的是原版那几种方块图集材质。 */
    private static boolean plain(BakedModel posed, ItemStack stack, boolean cull) {
        var passes = posed.getRenderPasses(stack, cull);
        if (passes.size() != 1 || passes.getFirst() != posed) return false;
        var types = posed.getRenderTypes(stack, cull);
        if (types.size() != 1) return false;
        var type = types.getFirst();
        return type == Sheets.translucentCullBlockSheet() || type == Sheets.cutoutBlockSheet() || type == Sheets.translucentItemSheet() || type == Sheets.solidBlockSheet();
    }

    private static Shape shape(BakedModel model, ItemStack stack) {
        Shape s = new Shape();
        if (model.isCustomRenderer()) return s;
        var random = RandomSource.create();
        for (Direction d : Direction.values()) {
            random.setSeed(42);
            s.quads.addAll(model.getQuads(null, d, random));
        }
        random.setSeed(42);
        s.quads.addAll(model.getQuads(null, null, random));
        var tints = new IntArrayList();
        var checked = new IdentityHashMap<SpriteContents, Boolean>();
        for (BakedQuad q : s.quads) {
            if (q.isTinted() && !tints.contains(q.getTintIndex())) tints.add(q.getTintIndex());
            if (q.getSprite() == null || !checked.computeIfAbsent(q.getSprite().contents(), ItemBatch::solid)) return s;
        }
        if (s.quads.isEmpty() || tints.size() > TINTS.length) return s;
        s.tintIndexes = tints.toIntArray();
        s.flat = !model.isGui3d();
        s.opaque = true;
        return s;
    }

    /** 贴图里没有半透明的像素：先画后画都一样，不用排序。 */
    private static boolean solid(SpriteContents sprite) {
        var image = sprite.getOriginalImage();
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
            int a = image.getPixelRGBA(x, y) >>> 24;
            if (a >= 26 && a != 255) return false;   // 低于 0.1 的原版也不画
        }
        return true;
    }

    private static Mesh mesh(Shape s, ItemStack stack) {
        int n = s.tintIndexes.length;
        for (int i = 0; i < n; i++) {
            TINTS[i] = Minecraft.getInstance().getItemColors().getColor(stack, s.tintIndexes[i]);
            if (TINTS[i] >>> 24 != 255) return null;
        }
        for (Mesh m : s.meshes) if (Arrays.equals(m.tints, 0, n, TINTS, 0, n)) return m;
        Mesh m = new Mesh(n == 0 ? UNTINTED : Arrays.copyOf(TINTS, n));
        s.meshes.add(m);
        return m;
    }

    private static int tint(Shape s, Mesh m, BakedQuad q) {
        if (q.isTinted()) for (int i = 0; i < s.tintIndexes.length; i++) if (s.tintIndexes[i] == q.getTintIndex()) return m.tints[i];
        return -1;
    }

    // ---- 每帧 ----

    @SubscribeEvent
    static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) begin();
        else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES && active) {
            active = false;
            flush();
        }
    }

    private static void begin() {
        copies = 0;
        active = !failed && GdynClientConfig.itemBatching() && RenderMode.custom() && !Minecraft.useShaderTransparency();
        if (!active) {
            if (!USES.isEmpty()) clear();
            return;
        }
        if (!ZoomPass.active()) age();
        // 平面物品厚 1/16 格：投到屏幕上不足一个像素就算远
        farScale = RenderSystem.getProjectionMatrix().m11() * Minecraft.getInstance().getMainRenderTarget().height / 32F;
    }

    private static void age() {
        for (var it = USES.values().iterator(); it.hasNext(); ) {
            Use u = it.next();
            u.hot = u.seen >= HOT || u.hot && u.seen >= COOL;
            u.idle = u.seen == 0 ? u.idle + 1 : 0;
            u.seen = 0;
            if (u.idle > KEEP) it.remove();
        }
        for (var it = SHAPES.values().iterator(); it.hasNext(); ) {
            Shape s = it.next();
            s.meshes.removeIf(m -> {
                if (++m.idle <= KEEP) return false;
                m.free();
                return true;
            });
            if (++s.idle > KEEP && s.meshes.isEmpty()) it.remove();
        }
    }

    private static void flush() {
        drawnCopies = copies;
        drawnCalls = 0;
        if (WAITING.isEmpty()) return;
        RenderType state = Sheets.cutoutBlockSheet();
        var can = GL.getCapabilities();
        if (!can.OpenGL33 && !can.GL_ARB_instanced_arrays) {   // 太老的显卡：这一帧少画一次，下一帧起照原版
            failed = true;
            for (Mesh m : WAITING) m.nears = m.fars = 0;
            WAITING.clear();
            return;
        }
        state.setupRenderState();   // 图集、光照图、过滤方式照原版设好
        int atlas = RenderSystem.getShaderTexture(0), lightmap = RenderSystem.getShaderTexture(2);
        try (var saved = new PassState(2)) {
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glDepthMask(true);
            glEnable(GL_CULL_FACE);
            if (program == 0) program = PassState.program("items", "items", "Position", "Color", "UV0", "Normal", "Glow", "Row0", "Row1", "Row2", "Light");
            glUseProgram(program);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, atlas);
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D, lightmap);
            glUniform1i(glGetUniformLocation(program, "Atlas"), 0);
            glUniform1i(glGetUniformLocation(program, "Lightmap"), 1);
            glUniformMatrix4fv(glGetUniformLocation(program, "ViewProj"), false,
                    new Matrix4f(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix()).get(new float[16]));
            // 两盏灯的方向没有公开的读法：让原版填进它自己的着色器，再从那里读
            var vanilla = GameRenderer.getRendertypeEntityCutoutShader();
            RenderSystem.setupShaderLights(vanilla);
            glUniform3fv(glGetUniformLocation(program, "Light0"), vanilla.LIGHT0_DIRECTION.getFloatBuffer().duplicate().position(0).limit(3));
            glUniform3fv(glGetUniformLocation(program, "Light1"), vanilla.LIGHT1_DIRECTION.getFloatBuffer().duplicate().position(0).limit(3));
            glUniform1i(glGetUniformLocation(program, "FogShape"), RenderSystem.getShaderFogShape().getIndex());
            glUniform2f(glGetUniformLocation(program, "FogRange"), RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd());
            glUniform4fv(glGetUniformLocation(program, "FogColor"), RenderSystem.getShaderFogColor());
            for (Shape s : SHAPES.values()) for (Mesh m : s.meshes) if (m.vao == 0 && m.nears + m.fars > 0) upload(s, m);
            instances();
        } catch (RuntimeException e) {
            failed = true;
            LogUtils.getLogger().error("Instanced items disabled, back to vanilla drawing", e);
        } finally {
            for (Mesh m : WAITING) m.nears = m.fars = 0;
            WAITING.clear();
            state.clearRenderState();
        }
    }

    private static int copyBuffer;

    private static void instances() {
        int bytes = copies * COPY * 4;
        if (staging == null || staging.capacity() < bytes) staging = MemoryUtil.memRealloc(staging, Math.max(bytes * 3 / 2, 1 << 16));
        var out = staging.clear().asFloatBuffer();
        for (Mesh m : WAITING) out.put(m.near, 0, m.nears * COPY).put(m.far, 0, m.fars * COPY);
        if (copyBuffer == 0) copyBuffer = glGenBuffers();
        glBindBuffer(GL_ARRAY_BUFFER, copyBuffer);
        glBufferData(GL_ARRAY_BUFFER, staging.limit(bytes), GL_STREAM_DRAW);
        long at = 0;
        for (Mesh m : WAITING) {
            glBindVertexArray(m.vao);
            at = submit(m.all, m.nears, at);
            at = submit(m.faces, m.fars, at);
        }
    }

    private static long submit(int indexes, int count, long at) {
        if (count == 0) return at;
        for (int i = 0; i < 4; i++) glVertexAttribPointer(5 + i, i == 3 ? 1 : 4, GL_FLOAT, false, COPY * 4, at + i * 16L);
        glDrawElementsInstanced(GL_TRIANGLES, indexes, GL_UNSIGNED_INT, 0, count);
        RenderProfile.draw();
        drawnCalls++;
        return at + (long) count * COPY * 4;
    }

    private static void upload(Shape s, Mesh m) {
        int n = s.quads.size();
        ByteBuffer data = MemoryUtil.memAlloc(n * 4 * VERTEX), order = MemoryUtil.memAlloc(n * 24);
        try {
            var sink = new Sink(data);
            var identity = new PoseStack().last();
            double[] sizes = new double[n];
            double most = 0;
            for (int i = 0; i < n; i++) {
                int t = tint(s, m, s.quads.get(i));
                sink.putBulkData(identity, s.quads.get(i), (t >> 16 & 255) / 255F, (t >> 8 & 255) / 255F, (t & 255) / 255F, 1, 0, OverlayTexture.NO_OVERLAY, true);
                most = Math.max(most, sizes[i] = area(data, i));
            }
            // 大面（正反两面）排前面，远处只画这些
            for (int turn = 0; turn < 2; turn++) {
                for (int i = 0; i < n; i++) if (sizes[i] > most / 4 == (turn == 0)) for (int k : new int[]{0, 1, 2, 2, 3, 0}) order.putInt(i * 4 + k);
                if (turn == 0) m.faces = order.position() / 4;
            }
            m.all = n * 6;
            m.vao = glGenVertexArrays();
            glBindVertexArray(m.vao);
            m.ibo = glGenBuffers();
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, m.ibo);
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, order.flip(), GL_STATIC_DRAW);
            m.vbo = glGenBuffers();
            glBindBuffer(GL_ARRAY_BUFFER, m.vbo);
            glBufferData(GL_ARRAY_BUFFER, data.position(0).limit(n * 4 * VERTEX), GL_STATIC_DRAW);
            glVertexAttribPointer(0, 3, GL_FLOAT, false, VERTEX, 0);
            glVertexAttribPointer(1, 4, GL_UNSIGNED_BYTE, true, VERTEX, 12);
            glVertexAttribPointer(2, 2, GL_FLOAT, false, VERTEX, 16);
            glVertexAttribPointer(3, 4, GL_BYTE, true, VERTEX, 24);
            glVertexAttribPointer(4, 2, GL_UNSIGNED_BYTE, false, VERTEX, 28);
            for (int i = 0; i < 9; i++) {
                glEnableVertexAttribArray(i);
                if (i > 4) step(i);
            }
        } finally {
            MemoryUtil.memFree(data);
            MemoryUtil.memFree(order);
        }
    }

    private static void step(int attribute) {
        if (GL.getCapabilities().OpenGL33) glVertexAttribDivisor(attribute, 1);
        else ARBInstancedArrays.glVertexAttribDivisorARB(attribute, 1);
    }

    private static double area(ByteBuffer b, int quad) {
        float[] p = new float[9];
        for (int i = 0; i < 9; i++) p[i] = b.getFloat((quad * 4 + i / 3) * VERTEX + i % 3 * 4);
        double ax = p[3] - p[0], ay = p[4] - p[1], az = p[5] - p[2], bx = p[6] - p[3], by = p[7] - p[4], bz = p[8] - p[5];
        double x = ay * bz - az * by, y = az * bx - ax * bz, z = ax * by - ay * bx;
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** 收原版烘焙面的顶点。 */
    private static final class Sink implements VertexConsumer {
        private final ByteBuffer to;
        private int at = -VERTEX;

        Sink(ByteBuffer to) {
            this.to = to;
        }

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            at += VERTEX;
            to.putFloat(at, x).putFloat(at + 4, y).putFloat(at + 8, z);
            return this;
        }

        @Override public VertexConsumer setColor(int r, int g, int b, int a) {
            to.put(at + 12, (byte) r).put(at + 13, (byte) g).put(at + 14, (byte) b).put(at + 15, (byte) a);
            return this;
        }

        @Override public VertexConsumer setUv(float u, float v) {
            to.putFloat(at + 16, u).putFloat(at + 20, v);
            return this;
        }

        @Override public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override public VertexConsumer setUv2(int u, int v) {
            to.put(at + 28, (byte) (u >> 4 & 15)).put(at + 29, (byte) (v >> 4 & 15)).putShort(at + 30, (short) 0);
            return this;
        }

        @Override public VertexConsumer setNormal(float x, float y, float z) {
            to.put(at + 24, (byte) Math.round(x * 127)).put(at + 25, (byte) Math.round(y * 127)).put(at + 26, (byte) Math.round(z * 127)).put(at + 27, (byte) 0);
            return this;
        }
    }

    // ---- 影子和经验球 ----

    /** 掉落物的影子、经验球在原版里交替占用同一块共享缓冲，每换一次就提交一次；给它们各自的缓冲，最后一起提交。 */
    private record Small(MultiBufferSource vanilla) implements MultiBufferSource {
        @Override public VertexConsumer getBuffer(RenderType type) {
            return (type == SHADOW || type == ORB ? NpcBatch.shared() : vanilla).getBuffer(type);
        }
    }

    private static Small small;

    public static MultiBufferSource route(Entity entity, MultiBufferSource buffers) {
        if (!active || !(entity instanceof ItemEntity || entity instanceof ExperienceOrb) || !NpcBatch.world(buffers)) return buffers;
        return small != null && small.vanilla == buffers ? small : (small = new Small(buffers));
    }

    // ---- 收拾 ----

    public static void clear() {
        for (Shape s : SHAPES.values()) s.meshes.forEach(Mesh::free);
        SHAPES.clear();
        USES.clear();
        WAITING.clear();
    }

    /** 资源重载：模型和图集都换了，着色器重编。 */
    static void reload() {
        clear();
        if (program != 0) glDeleteProgram(program);
        program = 0;
        failed = false;
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        RenderSystem.recordRenderCall(ItemBatch::clear);
    }

    private ItemBatch() {}
}
