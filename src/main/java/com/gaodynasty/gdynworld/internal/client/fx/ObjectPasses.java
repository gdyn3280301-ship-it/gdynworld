package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.ObjectLayers;
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.TerrainLayers;
import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.BufferUtils;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL32C.*;

/**
 * 动态几何的对象号、材质和上一帧位置（{@link ObjectLayers}）。
 * <p>主画面画实体 / 方块实体时，被选中的对象拿到一个包了一层的缓冲源：原版照常往主缓冲写，同时把 {@code NEW_ENTITY} 四边形顶点抄一份进这里的流。
 * 一个对象画完时按顶点顺序和它上一帧的记录对齐（绘制类型和每段顶点数都一样才算同一模型），填上一帧位置。不透明边界时上传一次，
 * 每个脚本通道按记录下的绘制类型 setupRenderState（贴图、剔除）后换成自己的程序再画一遍，深度只读。
 * <p>共享批次里不会串对象：每个对象的顶点自带对象号，不靠绘制前后改全局 uniform。
 */
public final class ObjectPasses {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String PREFIX = "object:";
    private static final int LIMIT = 1 << 17, STRIDE = 60, MAX_RUNS = 1 << 14, MAX_MATERIALS = 255;
    private static final double TELEPORT = 8 * 8;

    // ---- 通道 ----

    public static final class Pass implements RenderHooks.Binding {
        final ResourceLocation shader;
        final List<TerrainLayers.Output> outputs;
        final Map<String, Supplier<float[]>> uniforms;
        final Predicate<Entity> entities;
        final Predicate<BlockEntity> blocks;
        final double maxDistanceSq;
        final int budget;
        final boolean scene;
        final Class<?> owner = ScriptOwner.caller();
        boolean closed;

        Pass(ResourceLocation shader, List<TerrainLayers.Output> outputs, Map<String, Supplier<float[]>> uniforms,
             Predicate<Entity> entities, Predicate<BlockEntity> blocks, double maxDistance, int budget, boolean scene) {
            this.scene = scene;
            this.shader = shader;
            this.outputs = outputs;
            this.uniforms = uniforms;
            this.entities = entities;
            this.blocks = blocks;
            this.maxDistanceSq = maxDistance * maxDistance;
            this.budget = budget;
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            var next = new ArrayList<>(passes);
            next.remove(this);
            passes = List.copyOf(next);
            if (passes.isEmpty()) idle();
        }
    }

    private static List<Pass> passes = List.of();

    public static boolean active() { return !passes.isEmpty(); }

    public static RenderHooks.Binding add(ResourceLocation shader, List<TerrainLayers.Output> outputs, Map<String, Supplier<float[]>> uniforms,
                                          Predicate<Entity> entities, Predicate<BlockEntity> blocks, double maxDistance, int budget, boolean scene) {
        if (passes.size() >= 32) throw new IllegalStateException("At most 32 object passes");
        var pass = new Pass(shader, List.copyOf(outputs), Map.copyOf(uniforms), entities, blocks, maxDistance, budget, scene);
        var next = new ArrayList<>(passes);
        next.add(pass);
        passes = List.copyOf(next);
        return pass;
    }

    @Nullable
    public static String unavailable() {
        return RenderCapabilities.first(com.gaodynasty.gdynworld.api.render.RenderSupport.Feature.OBJECT_LAYERS);
    }

    // ---- 材质 ----

    private static final class Rule implements RenderHooks.Binding {
        final String key;
        final List<String> entities, blockEntities, textures;
        final Class<?> owner = ScriptOwner.caller();
        boolean closed;

        Rule(String key, List<String> entities, List<String> blockEntities, List<String> textures) {
            this.key = key;
            this.entities = entities;
            this.blockEntities = blockEntities;
            this.textures = textures;
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            var next = new ArrayList<>(rules);
            next.remove(this);
            rules = List.copyOf(next);
            materials = null;
        }
    }

    private record Materials(Map<EntityType<?>, Integer> types, List<TagKey<EntityType<?>>> tags, List<Integer> tagValues,
                             Map<BlockEntityType<?>, Integer> blocks, Map<String, Integer> exact,
                             List<String> prefixes, List<Integer> prefixValues, List<String> keys,
                             Map<RenderType, Integer> byType) {}

    private static List<Rule> rules = List.of();
    @Nullable private static Materials materials;

    public static RenderHooks.Binding material(String key, List<String> entities, List<String> blockEntities, List<String> textures) {
        ResourceLocation.parse(Objects.requireNonNull(key));
        var rule = new Rule(key, List.copyOf(entities), List.copyOf(blockEntities), List.copyOf(textures));
        var next = new ArrayList<>(rules);
        next.add(rule);
        rules = List.copyOf(next);
        materials = null;
        return rule;
    }

    public static int materialIndex(String key) {
        Materials m = materials();
        int i = m == null ? -1 : m.keys.indexOf(key);
        return i < 0 ? 0 : i + 1;
    }

    @Nullable
    private static Materials materials() {
        if (rules.isEmpty()) return null;
        Materials m = materials;
        if (m != null) return m;
        List<String> keys = new ArrayList<>();
        Map<EntityType<?>, Integer> types = new HashMap<>();
        List<TagKey<EntityType<?>>> tags = new ArrayList<>();
        List<Integer> tagValues = new ArrayList<>();
        Map<BlockEntityType<?>, Integer> blocks = new HashMap<>();
        Map<String, Integer> exact = new HashMap<>();
        List<String> prefixes = new ArrayList<>();
        List<Integer> prefixValues = new ArrayList<>();
        for (Rule r : rules) {
            int index = keys.indexOf(r.key);
            if (index < 0) {
                if (keys.size() >= MAX_MATERIALS) {
                    LOGGER.warn("Object material {} skipped: more than {} materials", r.key, MAX_MATERIALS);
                    continue;
                }
                keys.add(r.key);
                index = keys.size() - 1;
            }
            int value = index + 1;
            for (String e : r.entities) {
                if (e.startsWith("#")) {
                    tags.add(0, TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.parse(e.substring(1))));   // 后登记的先查
                    tagValues.add(0, value);
                } else BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(e)).ifPresentOrElse(
                        t -> types.put(t, value), () -> LOGGER.warn("Object material {}: unknown entity type {}", r.key, e));
            }
            for (String b : r.blockEntities) {
                BuiltInRegistries.BLOCK_ENTITY_TYPE.getOptional(ResourceLocation.parse(b)).ifPresentOrElse(
                        t -> blocks.put(t, value), () -> LOGGER.warn("Object material {}: unknown block entity {}", r.key, b));
            }
            for (String t : r.textures) {
                if (t.endsWith("*")) {
                    prefixes.add(0, t.substring(0, t.length() - 1));
                    prefixValues.add(0, value);
                } else exact.put(ResourceLocation.parse(t).toString(), value);
            }
        }
        m = new Materials(types, tags, tagValues, blocks, exact, prefixes, prefixValues, List.copyOf(keys), new IdentityHashMap<>());
        materials = m;
        return m;
    }

    private static int ownerMaterial(@Nullable Entity entity, @Nullable BlockEntity block) {
        Materials m = materials();
        if (m == null) return 0;
        if (entity != null) {
            Integer v = m.types.get(entity.getType());
            if (v != null) return v;
            for (int i = 0; i < m.tags.size(); i++) if (entity.getType().is(m.tags.get(i))) return m.tagValues.get(i);
            return 0;
        }
        Integer v = block == null ? null : m.blocks.get(block.getType());
        return v == null ? 0 : v;
    }

    /** 绘制类型所用贴图命中的材质（0 = 没有贴图规则命中）。按绘制类型缓存。 */
    private static int textureMaterial(RenderType type) {
        Materials m = materials();
        if (m == null || (m.exact.isEmpty() && m.prefixes.isEmpty())) return 0;
        Integer cached = m.byType.get(type);
        if (cached != null) return cached;
        int value = 0;
        if (type instanceof RenderType.CompositeRenderType composite) {
            var texture = composite.state().textureState.cutoutTexture().map(ResourceLocation::toString).orElse(null);
            if (texture != null) {
                Integer v = m.exact.get(texture);
                if (v != null) value = v;
                else for (int i = 0; i < m.prefixes.size(); i++) {
                    if (texture.startsWith(m.prefixes.get(i))) {
                        value = m.prefixValues.get(i);
                        break;
                    }
                }
            }
        }
        m.byType.put(type, value);
        return value;
    }

    // ---- 这一帧的记录 ----

    private static ByteBuffer stream;
    private static int vertices, runs, frame;
    private static boolean overflow;
    private static final RenderType[] runType = new RenderType[MAX_RUNS];
    private static final int[] runStart = new int[MAX_RUNS], runCount = new int[MAX_RUNS], runObject = new int[MAX_RUNS];
    private static final List<Obj> objects = new ArrayList<>();
    private static List<ObjectLayers.Tracked> tracked = List.of();
    private static int budget;
    private static double distanceSq;
    @Nullable private static Obj current;
    @Nullable private static Sink lastSink;

    private static final class Obj {
        int slot, start, firstRun, material, kind, passMask;
        @Nullable Entity entity;
        @Nullable BlockEntity block;
        Object key;
        boolean valid;
        final Map<RenderType, Sink> sinks = new IdentityHashMap<>();
        final List<RenderType> types = new ArrayList<>();
    }

    /** 上一帧的记录：位置相对当时的相机。 */
    private static final class History {
        float[] positions = new float[0];
        int count, frame;
        int[] signature = new int[0];
        int signatureLength;
        double x, y, z;
    }

    private static final Map<Object, History> history = new HashMap<>();

    static void frameBegin() {
        frame = ShaderFx.frameId();
        vertices = runs = 0;
        overflow = false;
        objects.clear();
        current = null;
        lastSink = null;
        budget = 0;
        distanceSq = 0;
        if (passes.isEmpty() || unavailable() != null) return;
        for (Pass p : passes) {
            budget = Math.max(budget, p.budget);
            distanceSq = Math.max(distanceSq, p.maxDistanceSq);
        }
    }

    static void frameEnd() {
        current = null;
        lastSink = null;
        if (!history.isEmpty() && (passes.isEmpty() || (frame & 63) == 0)) {
            int stale = frame - 2;
            history.values().removeIf(h -> h.frame < stale);
        }
    }

    /** 主画面画一个实体之前（LevelRendererMixin）：要记录就换成包一层的缓冲源，否则原样返回。 */
    public static MultiBufferSource beginEntity(Entity entity, MultiBufferSource buffers) {
        if (budget == 0 || ZoomPass.active() || current != null || objects.size() >= budget || overflow) return buffers;
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (entity.distanceToSqr(camera) > distanceSq) return buffers;
        int mask = 0;
        for (int i = 0; i < passes.size(); i++) {
            Pass p = passes.get(i);
            if (p.closed || entity.distanceToSqr(camera) > p.maxDistanceSq) continue;
            try {
                if (p.entities.test(entity)) mask |= 1 << i;
            } catch (Throwable t) {
                LOGGER.error("Object pass entity filter failed; pass removed", t);
                p.close();
                return buffers;
            }
        }
        if (mask == 0) return buffers;
        return begin(buffers, entity, null, Integer.valueOf(entity.getId()), 1, mask);
    }

    public static MultiBufferSource beginBlock(BlockEntity block, MultiBufferSource buffers) {
        if (budget == 0 || ZoomPass.active() || current != null || objects.size() >= budget || overflow) return buffers;
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double d = block.getBlockPos().getCenter().distanceToSqr(camera);
        if (d > distanceSq) return buffers;
        int mask = 0;
        for (int i = 0; i < passes.size(); i++) {
            Pass p = passes.get(i);
            if (p.closed || d > p.maxDistanceSq) continue;
            try {
                if (p.blocks.test(block)) mask |= 1 << i;
            } catch (Throwable t) {
                LOGGER.error("Object pass block entity filter failed; pass removed", t);
                p.close();
                return buffers;
            }
        }
        if (mask == 0) return buffers;
        return begin(buffers, null, block, block.getBlockPos().immutable(), 2, mask);
    }

    /** 不是实体也不是方块实体的一整批几何（物理物体、布、碎块、船上的箱子）：{@code key} 每帧一样。返回的不是原来那个就要配一次 {@link #end}。 */
    public static MultiBufferSource beginScene(String key, MultiBufferSource buffers) {
        if (budget == 0 || ZoomPass.active() || current != null || overflow) return buffers;
        int mask = 0;
        for (int i = 0; i < passes.size(); i++) if (!passes.get(i).closed && passes.get(i).scene) mask |= 1 << i;
        return mask == 0 ? buffers : begin(buffers, null, null, key, 3, mask);
    }

    private static MultiBufferSource begin(MultiBufferSource buffers, @Nullable Entity entity, @Nullable BlockEntity block,
                                           Object key, int kind, int mask) {
        if (stream == null) stream = BufferUtils.createByteBuffer(LIMIT * STRIDE);
        Obj o = new Obj();
        o.slot = objects.size() + 1;
        o.start = vertices;
        o.firstRun = runs;
        o.entity = entity;
        o.block = block;
        o.key = key;
        o.kind = kind;
        o.passMask = mask;
        o.material = ownerMaterial(entity, block);
        current = o;
        lastSink = null;
        return new Capture(buffers, o);
    }

    /** 画完（含异常）：对齐上一帧，填上一帧位置；顶点数不是四的倍数或流满了就整个丢掉。 */
    public static void end() {
        Obj o = current;
        current = null;
        lastSink = null;
        if (o == null) return;
        int count = vertices - o.start;
        boolean bad = overflow;
        for (int r = o.firstRun; r < runs && !bad; r++) bad = runCount[r] % 4 != 0;
        if (bad || count == 0) {
            vertices = o.start;
            runs = o.firstRun;
            return;
        }
        // 签名：每段（绘制类型在对象里的序号, 顶点数）
        int pairs = runs - o.firstRun;
        History h = history.get(o.key);
        boolean valid = RenderFrame.history.request() && h != null && h.frame == frame - 1 && h.count == count
                && h.signatureLength == pairs * 2;
        if (valid) {
            for (int r = 0; r < pairs && valid; r++) {
                int run = o.firstRun + r;
                valid = h.signature[r * 2] == o.types.indexOf(runType[run]) && h.signature[r * 2 + 1] == runCount[run];
            }
        }
        if (valid && o.entity != null) {
            var p = o.entity.position();
            double dx = p.x - h.x, dy = p.y - h.y, dz = p.z - h.z;
            valid = dx * dx + dy * dy + dz * dz <= TELEPORT;
        }
        ByteBuffer b = stream;
        if (h == null) history.put(o.key, h = new History());
        if (h.positions.length < count * 3) h.positions = new float[Math.max(count * 3, h.positions.length * 2)];
        for (int i = 0; i < count; i++) {
            int at = (o.start + i) * STRIDE;
            float x = b.getFloat(at), y = b.getFloat(at + 4), z = b.getFloat(at + 8);
            if (valid) {
                b.putFloat(at + 36, h.positions[i * 3]).putFloat(at + 40, h.positions[i * 3 + 1])
                        .putFloat(at + 44, h.positions[i * 3 + 2]).putFloat(at + 48, 1f);
            } else {
                b.putFloat(at + 36, x).putFloat(at + 40, y).putFloat(at + 44, z).putFloat(at + 48, 0f);
            }
            h.positions[i * 3] = x;
            h.positions[i * 3 + 1] = y;
            h.positions[i * 3 + 2] = z;
        }
        if (h.signature.length < pairs * 2) h.signature = new int[pairs * 2];
        for (int r = 0; r < pairs; r++) {
            int run = o.firstRun + r;
            h.signature[r * 2] = o.types.indexOf(runType[run]);
            h.signature[r * 2 + 1] = runCount[run];
        }
        h.signatureLength = pairs * 2;
        h.count = count;
        h.frame = frame;
        if (o.entity != null) {
            var p = o.entity.position();
            h.x = p.x;
            h.y = p.y;
            h.z = p.z;
        }
        o.valid = valid;
        objects.add(o);
    }

    /** NPC 合批、GLB 显卡绘制只认主缓冲：拆出包着的那一层。 */
    public static MultiBufferSource unwrap(MultiBufferSource buffers) {
        return buffers instanceof Capture c ? c.base : buffers;
    }

    /** 把 {@code replacement} 包回同一个对象的记录（NPC 合批时换缓冲用）。 */
    public static MultiBufferSource rebase(MultiBufferSource buffers, MultiBufferSource replacement) {
        return buffers instanceof Capture c ? new Capture(replacement, c.object) : replacement;
    }

    /** 只记录不画（GLB 走显卡蒙皮时，CPU 蒙皮的顶点只给记录用）；不在记录中返回 null。 */
    @Nullable
    public static VertexConsumer recordOnly(MultiBufferSource buffers, RenderType type) {
        return buffers instanceof Capture c && c.object == current ? c.sink(type) : null;
    }

    private static final class Capture implements MultiBufferSource {
        final MultiBufferSource base;
        final Obj object;

        Capture(MultiBufferSource base, Obj object) {
            this.base = base;
            this.object = object;
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            VertexConsumer main = base.getBuffer(type);
            Sink sink = object == current ? sink(type) : null;
            return sink == null ? main : VertexMultiConsumer.create(main, sink);
        }

        @Nullable
        Sink sink(RenderType type) {
            if (type.format() != DefaultVertexFormat.NEW_ENTITY || type.mode() != VertexFormat.Mode.QUADS || type == ItemBatch.SHADOW) return null;   // 脚下的影子贴在地上，不是物体
            return object.sinks.computeIfAbsent(type, t -> {
                if (!object.types.contains(t)) object.types.add(t);
                return new Sink(object, t, Math.min(255, object.types.indexOf(t)), textureMaterial(t));
            });
        }
    }

    /** 抄一种绘制类型的顶点。几种类型交替写时各自开新的一段。 */
    private static final class Sink implements VertexConsumer {
        final Obj object;
        final RenderType type;
        final int group, material;
        int at = -1;

        Sink(Obj object, RenderType type, int group, int material) {
            this.object = object;
            this.type = type;
            this.group = group;
            this.material = material;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            at = -1;
            if (object != current || overflow) return this;
            if (vertices >= LIMIT || (lastSink != this && runs >= MAX_RUNS)) {
                overflow = true;
                return this;
            }
            if (lastSink != this) {
                runType[runs] = type;
                runStart[runs] = vertices;
                runCount[runs] = 0;
                runObject[runs] = objects.size();   // 这个对象收进列表后的下标
                runs++;
                lastSink = this;
            }
            runCount[runs - 1]++;
            at = vertices++ * STRIDE;
            int mat = material != 0 ? material : object.material;
            stream.putFloat(at, x).putFloat(at + 4, y).putFloat(at + 8, z)
                    .putInt(at + 12, -1)                      // 颜色默认白
                    .putFloat(at + 16, 0).putFloat(at + 20, 0)
                    .putShort(at + 24, (short) 0).putShort(at + 26, (short) 10)
                    .putShort(at + 28, (short) 0).putShort(at + 30, (short) 0)
                    .putInt(at + 32, 0x00_7F_00)               // 法线朝上
                    .putShort(at + 52, (short) object.slot).putShort(at + 54, (short) mat)
                    .putShort(at + 56, (short) group).putShort(at + 58, (short) object.kind);
            return this;
        }

        @Override public VertexConsumer setColor(int r, int g, int b, int a) {
            if (at >= 0) stream.put(at + 12, (byte) r).put(at + 13, (byte) g).put(at + 14, (byte) b).put(at + 15, (byte) a);
            return this;
        }

        @Override public VertexConsumer setUv(float u, float v) {
            if (at >= 0) stream.putFloat(at + 16, u).putFloat(at + 20, v);
            return this;
        }

        @Override public VertexConsumer setUv1(int u, int v) {
            if (at >= 0) stream.putShort(at + 24, (short) u).putShort(at + 26, (short) v);
            return this;
        }

        @Override public VertexConsumer setUv2(int u, int v) {
            if (at >= 0) stream.putShort(at + 28, (short) u).putShort(at + 30, (short) v);
            return this;
        }

        @Override public VertexConsumer setNormal(float x, float y, float z) {
            if (at >= 0) stream.put(at + 32, normal(x)).put(at + 33, normal(y)).put(at + 34, normal(z));
            return this;
        }

        private static byte normal(float v) {
            return (byte) Math.round(Math.max(-1f, Math.min(1f, v)) * 127f);
        }
    }

    // ---- 画 ----

    private static int vao, vbo, ebo, fbo, attached;

    /** 不透明边界（ShaderFx.opaque）。 */
    static void draw() {
        if (passes.isEmpty() || unavailable() != null) return;   // 一个对象都没有也要把输出清一遍，后处理才读得到
        publishTracked();
        int fb = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        if (fb == 0) return;
        int depth = TerrainPasses.attachment(GL_DEPTH_ATTACHMENT);
        if (depth == 0) return;
        boolean stencil = TerrainPasses.attachment(GL_STENCIL_ATTACHMENT) == depth;
        var main = Minecraft.getInstance().getMainRenderTarget();
        int w = main.width, h = main.height;
        int vaoBefore = glGetInteger(GL_VERTEX_ARRAY_BINDING), arrayBefore = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        int textureBefore = glGetInteger(GL_TEXTURE_BINDING_2D);
        boolean blendBefore = glIsEnabled(GL_BLEND);
        boolean depthMaskBefore = org.lwjgl.opengl.GL11C.glGetBoolean(GL_DEPTH_WRITEMASK);
        var shaderBefore = RenderSystem.getShader();
        try {
            if (vertices > 0) upload();
            if (fbo == 0) fbo = glGenFramebuffers();
            for (int p = 0; p < passes.size(); p++) {
                Pass pass = passes.get(p);
                if (pass.closed) continue;
                var shader = ShaderFx.modelShader(pass.shader);
                if (shader == null) continue;
                if (!bind(pass, depth, stencil, w, h)) continue;
                try {
                    for (int r = 0; r < runs; r++) {
                        Obj o = objects.get(runObject[r]);
                        if ((o.passMask & (1 << p)) == 0) continue;
                        if (!drawRun(pass, shader, r)) break;
                    }
                } finally {
                    TerrainPasses.resetBlend(0, attached, blendBefore);
                    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fb);
                }
            }
        } catch (RuntimeException e) {
            LOGGER.error("Object passes failed; all object passes removed", e);
            for (Pass p : passes) p.closed = true;
            passes = List.of();
        } finally {
            glDisable(GL_POLYGON_OFFSET_FILL);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fb);
            glBindVertexArray(vaoBefore);
            glBindBuffer(GL_ARRAY_BUFFER, arrayBefore);
            BufferUploader.invalidate();
            RenderSystem.depthMask(depthMaskBefore);
            if (blendBefore) RenderSystem.enableBlend();
            else RenderSystem.disableBlend();
            RenderSystem.setShader(() -> shaderBefore);
            glBindTexture(GL_TEXTURE_2D, textureBefore);
        }
    }

    private static boolean bind(Pass pass, int depth, boolean stencil, int w, int h) {
        int max = glGetInteger(GL_MAX_DRAW_BUFFERS);
        int count = Math.min(pass.outputs.size(), max);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_TEXTURE_2D, 0, 0);
        glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, 0, 0);
        glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, stencil ? GL_DEPTH_STENCIL_ATTACHMENT : GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depth, 0);
        int[] buffers = new int[count];
        for (int i = 0; i < count; i++) {
            var out = pass.outputs.get(i);
            var t = TerrainPasses.target(PREFIX + out.name(), out.format(), w, h);
            glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0 + i, GL_TEXTURE_2D, t.texture, 0);
            buffers[i] = GL_COLOR_ATTACHMENT0 + i;
        }
        for (int i = count; i < attached; i++) glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0 + i, GL_TEXTURE_2D, 0, 0);
        attached = count;
        glDrawBuffers(buffers);
        if (glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            LOGGER.error("Object pass {} outputs incomplete; pass removed", pass.shader);
            pass.close();
            return false;
        }
        TerrainPasses.clearOnce(pass.outputs, 0, count, PREFIX);
        return true;
    }

    private static boolean drawRun(Pass pass, net.minecraft.client.renderer.ShaderInstance shader, int r) {
        RenderType type = runType[r];
        type.setupRenderState();
        try {
            GlStateManager._depthMask(false);
            glEnable(GL_POLYGON_OFFSET_FILL);
            glPolygonOffset(-1f, -1f);
            TerrainPasses.applyBlend(pass.outputs, 0, attached);
            var mc = Minecraft.getInstance();
            shader.setDefaultUniforms(VertexFormat.Mode.QUADS, RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(), mc.getWindow());
            RenderFrame.bindHistory(shader);
            SkyInputs.bind(shader);
            ViewPasses.bind(shader);
            GpuRes.bind(shader);
            for (var e : pass.uniforms.entrySet()) {
                float[] v;
                try {
                    v = e.getValue().get();
                } catch (Throwable t) {
                    LOGGER.error("Object pass uniform {} failed; pass removed", e.getKey(), t);
                    pass.close();
                    return false;
                }
                var u = shader.getUniform(e.getKey());
                if (u == null || v == null) continue;
                switch (v.length) {
                    case 1 -> u.set(v[0]);
                    case 2 -> u.set(v[0], v[1]);
                    case 3 -> u.set(v[0], v[1], v[2]);
                    case 4 -> u.set(v[0], v[1], v[2], v[3]);
                    default -> u.set(v);
                }
            }
            shader.apply();
            glBindVertexArray(vao);
            glDrawElements(GL_TRIANGLES, runCount[r] / 4 * 6, GL_UNSIGNED_INT, (long) runStart[r] / 4 * 6 * Integer.BYTES);
            RenderProfile.draw();
            shader.clear();
        } finally {
            type.clearRenderState();
        }
        return true;
    }

    private static void upload() {
        if (vao == 0) {
            vao = glGenVertexArrays();
            vbo = glGenBuffers();
            ebo = glGenBuffers();
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, vbo);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
            var indices = BufferUtils.createIntBuffer(LIMIT / 4 * 6);
            for (int i = 0; i < LIMIT; i += 4) indices.put(i).put(i + 1).put(i + 2).put(i).put(i + 2).put(i + 3);
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices.flip(), GL_STATIC_DRAW);
            for (int i = 0; i < 8; i++) glEnableVertexAttribArray(i);
            glVertexAttribPointer(0, 3, GL_FLOAT, false, STRIDE, 0L);
            glVertexAttribPointer(1, 4, GL_UNSIGNED_BYTE, true, STRIDE, 12L);
            glVertexAttribPointer(2, 2, GL_FLOAT, false, STRIDE, 16L);
            glVertexAttribIPointer(3, 2, GL_SHORT, STRIDE, 24L);
            glVertexAttribIPointer(4, 2, GL_SHORT, STRIDE, 28L);
            glVertexAttribPointer(5, 3, GL_BYTE, true, STRIDE, 32L);
            glVertexAttribPointer(6, 4, GL_FLOAT, false, STRIDE, 36L);
            glVertexAttribIPointer(7, 4, GL_UNSIGNED_SHORT, STRIDE, 52L);
        }
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        ByteBuffer data = stream.duplicate();
        data.position(0).limit(vertices * STRIDE);
        glBufferData(GL_ARRAY_BUFFER, data, GL_STREAM_DRAW);
    }

    private static void publishTracked() {
        var list = new ArrayList<ObjectLayers.Tracked>(objects.size());
        for (Obj o : objects) {
            list.add(new ObjectLayers.Tracked(o.slot, o.entity, o.block == null ? null : o.block.getBlockPos(), o.material, o.valid));
        }
        tracked = Collections.unmodifiableList(list);
    }

    public static List<ObjectLayers.Tracked> tracked() {
        return tracked;
    }

    public static long bytes() {
        return stream == null ? 0 : (long) LIMIT * STRIDE;
    }

    // ---- 生命周期 ----

    public static void clear() {
        for (Pass p : passes) p.closed = true;
        passes = List.of();
        for (Rule r : rules) r.closed = true;
        rules = List.of();
        materials = null;
        idle();
    }

    public static void purge(Predicate<Class<?>> stale) {
        for (Pass p : passes) if (ScriptOwner.stale(stale, p.owner)) p.close();
        for (Rule r : rules) if (ScriptOwner.stale(stale, r.owner)) r.close();
    }

    /** 没有通道了：放掉流、历史和 GL 对象。 */
    private static void idle() {
        history.clear();
        objects.clear();
        tracked = List.of();
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(ObjectPasses::idle);
            return;
        }
        if (!passes.isEmpty()) return;
        stream = null;
        if (vao != 0) {
            glDeleteVertexArrays(vao);
            glDeleteBuffers(vbo);
            glDeleteBuffers(ebo);
        }
        if (fbo != 0) glDeleteFramebuffers(fbo);
        vao = vbo = ebo = fbo = attached = 0;
        TerrainPasses.release();
    }
}
