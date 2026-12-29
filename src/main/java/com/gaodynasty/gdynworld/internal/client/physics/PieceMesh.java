package com.gaodynasty.gdynworld.internal.client.physics;

import org.jetbrains.annotations.Nullable;
import com.gaodynasty.gdynworld.internal.client.fx.MaterialSink;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainMaterials;
import com.gaodynasty.gdynworld.internal.physics.space.Bender;
import com.gaodynasty.gdynworld.internal.physics.space.HullBlock;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一段 16 格方块的画面，用原版的方块模型和着色器。顶点里的光是自己这一片的（船舱、船上的灯），
 * 走到世界里亮一点或暗一点的地方时只把光那几个字节换掉重传。
 */
final class PieceMesh {
    private static final int COLOR = DefaultVertexFormat.BLOCK.getOffset(com.mojang.blaze3d.vertex.VertexFormatElement.COLOR);
    private static final int NORMAL = DefaultVertexFormat.BLOCK.getOffset(com.mojang.blaze3d.vertex.VertexFormatElement.NORMAL);
    private static final int UV2 = DefaultVertexFormat.BLOCK.getOffset(com.mojang.blaze3d.vertex.VertexFormatElement.UV2);

    private static final class Layer {
        final VertexBuffer buffer;
        final PieceCompute compute = new PieceCompute();
        final PieceArena.Slot slot = new PieceArena.Slot();
        boolean uploaded;

        void close() {
            slot.release();
            compute.close();
            buffer.close();
        }
        final byte[] vertices, order;
        // Only UV2 changes in the CPU copy. One value for uniform meshes, one per
        // vertex otherwise. GPU packing always reads the original, never baked light.
        int[] ownLight;
        final MeshData.DrawState draw;
        /** 一个顶点多长。光影包开着时它会在后面多接几样，前面的位置、光还在原处。 */
        final int stride;
        /** 叠好世界的光的顶点，位置还是直的；光变了是 null。 */
        byte @Nullable [] lit;
        /** 刚离开原地：从这样的明暗慢慢变过来，变完是 null。 */
        byte @Nullable [] was;
        /** 每个顶点原来的位置，和两头各挪多少；不弯是 null。查表只在目标变了时做一次，每帧只是两份之间插一下。 */
        float @Nullable [] place, a, b;

        Layer(VertexBuffer buffer, byte[] vertices, byte[] order, MeshData.DrawState draw) {
            this.buffer = buffer;
            this.vertices = vertices;
            this.order = order;
            this.draw = draw;
            stride = draw.format().getVertexSize();
        }
    }

    private final BlockPos origin;
    private final Map<RenderType, Layer> layers = new IdentityHashMap<>();
    final List<BlockPos> entities = new ArrayList<>(0);
    boolean dirty = true;
    /** 有方块的范围，段内坐标，含两头。 */
    private final int[] low = {0, 0, 0}, high = {15, 15, 15};
    /** 这个范围八个角上世界的光，顶点里用的是它们之间插出来的。 */
    private final int[] lamps = new int[8], samples = new int[8];
    private boolean lit;
    /** 受力弯成什么样，和这一段在片里的位置。 */
    private @Nullable Bender from, to;
    private float along = 1;
    private BlockPos corner = BlockPos.ZERO;
    private int age;

    PieceMesh(BlockPos origin) {
        this.origin = origin;
    }

    /** 画成从 {@code from} 到 {@code to} 走了 {@code t} 的样子。 */
    void bend(@Nullable Bender from, @Nullable Bender to, float t, BlockPos corner) {
        boolean other = from != this.from || to != this.to || !corner.equals(this.corner);
        if (!other && (along == t || from == null && to == null)) return;
        this.from = from;
        this.to = to;
        this.corner = corner;
        along = t;
        if (layers.isEmpty()) return;
        for (Layer l : layers.values()) {
            if (other) aim(l);
            upload(l);
        }
        VertexBuffer.unbind();
    }

    private void aim(Layer l) {
        l.compute.invalidate();
        if (from == null && to == null) {
            l.place = l.a = l.b = null;
            return;
        }
        int n = l.vertices.length / l.stride;
        if (l.place == null) {
            l.place = new float[n * 3];
            var b = java.nio.ByteBuffer.wrap(l.vertices).order(java.nio.ByteOrder.nativeOrder());
            for (int i = 0; i < n; i++) for (int d = 0; d < 3; d++) l.place[i * 3 + d] = b.getFloat(i * l.stride + d * 4);
        }
        l.a = moves(from, l.place, l.a);
        l.b = moves(to, l.place, l.b);
    }

    private float[] moves(@Nullable Bender b, float[] place, float[] previous) {
        float[] out = previous == null ? new float[place.length] : previous;
        if (b == null && previous != null) java.util.Arrays.fill(out,0);
        if (b != null) for (int i = 0; i < out.length; i += 3) {
            b.at(corner.getX() + place[i], corner.getY() + place[i + 1], corner.getZ() + place[i + 2], moved);
            System.arraycopy(moved, 0, out, i, 3);
        }
        return out;
    }

    /** 离开原地后多久明暗变完（纳秒）。 */
    private static final float FADE = 300_000_000F;
    private long left, shown;
    private float fade = 1;
    /** 下次重画是因为离开了原地，明暗要慢慢变。 */
    boolean leaving;

    boolean fading() {
        return fade < 1;
    }

    void fade(long now) {
        if (now - shown < 16_000_000) return;
        shown = now;
        fade = Math.min(1, (now - left) / FADE);
        for (Layer l : layers.values()) {
            if (fade >= 1) l.was = null;
            upload(l);
        }
        VertexBuffer.unbind();
    }

    boolean has(RenderType type) {
        return layers.containsKey(type);
    }

    /** 要看透的那几层，得按远近排，不合起来画。 */
    static boolean clear(RenderType type) {
        return type == RenderType.translucent() || type == RenderType.tripwire();
    }

    /** 停稳以后在合起来的那份里（{@link RestMeshes}）。 */
    RestMeshes.@Nullable Bit rest;

    /** 样子定下来了，可以合。 */
    boolean settled() {
        return !dirty && fade >= 1 && (lit || still || layers.isEmpty());
    }

    boolean solid() {
        for (RenderType t : layers.keySet()) if (!clear(t)) return true;
        return false;
    }

    /** 按现在的姿态写进合起来的那份。{@code at} 是这一段的角。 */
    void put(Vec3 at, org.joml.Quaterniondc turn, RestMeshes.Sink to) {
        var m = new org.joml.Matrix3f().rotation(new org.joml.Quaternionf(turn));
        var v = new org.joml.Vector3f();
        float ox = (float) at.x, oy = (float) at.y, oz = (float) at.z;
        for (var e : layers.entrySet()) {
            Layer l = e.getValue();
            if (clear(e.getKey())) continue;
            ensureLit(l);
            // A resting aggregate owns the main draw. Its ordinary VBO remains for
            // shadows, but the optional compute input and indirect page can be rebuilt.
            l.compute.close();
            l.slot.release();
            long p = to.reserve(e.getKey(), l.draw.format(), l.lit.length);
            MemoryUtil.memByteBuffer(p, l.lit.length).put(l.lit);
            for (int i = 0, n = l.lit.length / l.stride; i < n; i++, p += l.stride) {
                if (l.place != null) v.set(l.place[i * 3] + l.b[i * 3], l.place[i * 3 + 1] + l.b[i * 3 + 1], l.place[i * 3 + 2] + l.b[i * 3 + 2]);
                else v.set(MemoryUtil.memGetFloat(p), MemoryUtil.memGetFloat(p + 4), MemoryUtil.memGetFloat(p + 8));
                m.transform(v);
                MemoryUtil.memPutFloat(p, v.x + ox);
                MemoryUtil.memPutFloat(p + 4, v.y + oy);
                MemoryUtil.memPutFloat(p + 8, v.z + oz);
                v.set(MemoryUtil.memGetByte(p + NORMAL), MemoryUtil.memGetByte(p + NORMAL + 1), MemoryUtil.memGetByte(p + NORMAL + 2));
                m.transform(v);
                for (int d = 0; d < 3; d++) MemoryUtil.memPutByte(p + NORMAL + d, (byte) Math.clamp(Math.round(v.get(d)), -127, 127));
            }
        }
    }

    /** 马上重新看世界的光，变了返回 true。 */
    boolean relook(ClientLevel level, com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose, Vec3 origin) {
        age = -1;
        int[] was = lamps.clone();
        light(level, pose, origin);
        return !java.util.Arrays.equals(was, lamps);
    }

    private java.util.concurrent.CompletableFuture<PieceBake> pending;
    private boolean synchronous;
    private static int starts, uploads;

    static void frameBudget() {
        starts = 2;
        uploads = 2;
    }

    void invalidate() {
        dirty = true;
        // 旧任务只持有快照，丢弃引用即可。不要取消已提交任务，否则不能归还并发额度。
        pending = null;
    }

    void rebuild(ClientSpace space, ClientPieces.Piece piece, BlockPos section, Vec3 eye,
                 com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose, Vec3 offset) {
        if (uploads == 0) return;
        if (!synchronous && !piece.home && !leaving && !fading()
                && com.gaodynasty.gdynworld.internal.config.GdynClientConfig.asyncPieceMesh()) {
            if (pending == null) {
                if (starts == 0 || !PieceBake.available()) return;
                starts--;
                pending = PieceBake.start(space,piece,section,eye);
                if (pending != null) return;
            } else {
                if (!pending.isDone()) return;
                var ready = pending;
                pending = null;
                if (!ready.isCompletedExceptionally()) {
                    uploads--;
                    install(ready.join(), space.real, pose, offset);
                    return;
                }
                // 需要实时世界或不支持后台调用的模型只回退本段。
                synchronous = true;
            }
        }
        uploads--;
        build(space, eye, piece.look());
    }

    private void install(PieceBake baked, ClientLevel level, com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose, Vec3 offset) {
        System.arraycopy(baked.low,0,low,0,3);
        System.arraycopy(baked.high,0,high,0,3);
        if (!baked.layers.isEmpty()) sample(level, pose, offset);
        var next = new IdentityHashMap<RenderType,Layer>();
        try {
            for (var entry : baked.layers.entrySet()) {
                var raw = entry.getValue();
                var layer = new Layer(new VertexBuffer(VertexBuffer.Usage.DYNAMIC), raw.vertices(), raw.indices(), raw.draw());
                next.put(entry.getKey(),layer);
                aim(layer);
                upload(layer);
            }
        } catch (RuntimeException | Error fail) {
            next.values().forEach(Layer::close);
            throw fail;
        } finally {
            VertexBuffer.unbind();
        }
        close();
        layers.putAll(next);
        entities.clear();
        dirty = still = leaving = false;
        age = 0;
        fade = 1;
    }

    void close() {
        pending = null;
        for (Layer l : layers.values()) l.close();
        layers.clear();
    }

    /** 画一个方块：隐藏世界里的位置，和画在这一段的哪里。返回它有没有方块实体。 */
    interface Put {
        boolean block(BlockPos at, double x, double y, double z);
    }

    /** 这一段里某一点世界的光。 */
    interface Glow {
        int at(double x, double y, double z);
    }

    /** {@code skin} 是空的就按隐藏世界里的坐标画。 */
    void build(ClientSpace space, Vec3 eye, @Nullable Skin skin) {
        Map<RenderType, byte[]> old = null;
        if (leaving) {
            old = new IdentityHashMap<>();
            for (var l : layers.entrySet()) {
                ensureLit(l.getValue());
                old.put(l.getKey(), l.getValue().lit);
            }
        }
        leaving = false;
        fade = 1;
        still = skin != null && skin.home();
        build(space, eye, put -> {
            for (int i = 0; i < 4096; i++) {
                BlockPos at = origin.offset(i & 15, i >> 8, i >> 4 & 15);
                if (put.block(at, i & 15, i >> 8, i >> 4 & 15)) entities.add(at);
            }
        }, still ? (x, y, z) -> -1 : null, skin);
        if (old == null || old.isEmpty()) return;
        for (var l : layers.entrySet()) {
            byte[] was = old.get(l.getKey());
            if (was != null && was.length == l.getValue().vertices.length) l.getValue().was = was;
        }
        left = System.nanoTime();
        fade = 0;
    }

    /** 明暗已经按原地的算死了，不用再看世界的光。 */
    private boolean still;

    /** {@code glow} 不是空的就当场把世界的光算死在顶点里，以后不再看。 */
    void build(ClientSpace space, Vec3 eye, java.util.function.Consumer<Put> all, @Nullable Glow glow, @Nullable Skin skin) {
        dirty = false;
        close();
        entities.clear();
        java.util.Arrays.fill(low, 15);
        java.util.Arrays.fill(high, 0);
        age = -1;   // 范围变了，光马上重新看
        var blocks = Minecraft.getInstance().getBlockRenderer();
        var random = RandomSource.create();
        Map<RenderType, ByteBufferBuilder> memory = new IdentityHashMap<>();
        Map<RenderType, BufferBuilder> builders = new IdentityHashMap<>();
        java.util.function.Function<RenderType, BufferBuilder> to = t -> builders.computeIfAbsent(t, k -> {
            var m = new ByteBufferBuilder(65536);
            memory.put(k, m);
            return new BufferBuilder(m, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        });
        var pose = new PoseStack();
        try {
            all.accept((at, x, y, z) -> {
                BlockState s = space.getBlockState(at);
                if (s.isAir() || HullBlock.is(s)) return false;
                int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
                low[0] = Math.min(low[0], bx); low[1] = Math.min(low[1], by); low[2] = Math.min(low[2], bz);
                high[0] = Math.max(high[0], (int) Math.ceil(x)); high[1] = Math.max(high[1], (int) Math.ceil(y)); high[2] = Math.max(high[2], (int) Math.ceil(z));
                var fluid = s.getFluidState();
                if (!fluid.isEmpty()) {
                    var out = to.apply(ItemBlockRenderTypes.getRenderLayer(fluid));
                    ((MaterialSink) out).gdynworld$material(TerrainMaterials.of(fluid, !(s.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)));
                    // 原版画液体只认方块坐标，画完再挪到位
                    blocks.renderLiquid(at, space, glow == null ? out : new Shifted(out, x - (at.getX() & 15), y - (at.getY() & 15), z - (at.getZ() & 15)), s, fluid);
                    ((MaterialSink) out).gdynworld$material(-1);
                }
                if (s.getRenderShape() != RenderShape.MODEL) return s.hasBlockEntity();
                var model = blocks.getBlockModel(s);
                net.minecraft.world.level.BlockAndTintGetter in = skin == null ? space : skin;
                BlockPos where = skin == null ? at : skin.at(at);
                var data = model.getModelData(in, where, s, space.getModelData(at));
                random.setSeed(s.getSeed(where));
                for (RenderType t : model.getRenderTypes(s, random, data)) {
                    pose.pushPose();
                    pose.translate(x, y, z);
                    var out = to.apply(t);
                    ((MaterialSink) out).gdynworld$material(TerrainMaterials.of(s));
                    blocks.renderBatched(s, where, in, pose, out, true, random, data, t);
                    ((MaterialSink) out).gdynworld$material(-1);
                    pose.popPose();
                }
                return s.hasBlockEntity();
            });
            for (var e : builders.entrySet()) {
                MeshData mesh = e.getValue().build();
                if (mesh == null) continue;
                try (var order = new ByteBufferBuilder(4096)) {
                    // ponytail: 透明面只在重画那一刻排一次序，绕着彩色玻璃转看得出来再说
                    byte[] sorted = null;
                    if (e.getKey() == RenderType.translucent()) {
                        mesh.sortQuads(order, VertexSorting.byDistance((float) eye.x, (float) eye.y, (float) eye.z));
                        if (mesh.indexBuffer() != null) sorted = bytes(mesh.indexBuffer());
                    }
                    var l = new Layer(new VertexBuffer(VertexBuffer.Usage.DYNAMIC), bytes(mesh.vertexBuffer()), sorted, mesh.drawState());
                    if (glow != null) {
                        var b = java.nio.ByteBuffer.wrap(l.lit = l.vertices).order(java.nio.ByteOrder.nativeOrder());
                        for (int p = 0; p < l.lit.length; p += l.stride) b.putInt(p + UV2, mix(b.getInt(p + UV2), glow.at(b.getFloat(p), b.getFloat(p + 4), b.getFloat(p + 8))));
                    }
                    mesh.close();
                    layers.put(e.getKey(), l);
                    aim(l);
                    upload(l);
                }
            }
            VertexBuffer.unbind();
        } finally {
            memory.values().forEach(ByteBufferBuilder::close);
        }
    }

    private record Shifted(com.mojang.blaze3d.vertex.VertexConsumer to, double x, double y, double z) implements com.mojang.blaze3d.vertex.VertexConsumer {
        @Override public com.mojang.blaze3d.vertex.VertexConsumer addVertex(float px, float py, float pz) {
            to.addVertex((float) (px + x), (float) (py + y), (float) (pz + z));
            return this;
        }

        @Override public com.mojang.blaze3d.vertex.VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(r, g, b, a);
            return this;
        }

        @Override public com.mojang.blaze3d.vertex.VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override public com.mojang.blaze3d.vertex.VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override public com.mojang.blaze3d.vertex.VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override public com.mojang.blaze3d.vertex.VertexConsumer setNormal(float nx, float ny, float nz) {
            to.setNormal(nx, ny, nz);
            return this;
        }
    }

    static byte[] bytes(java.nio.ByteBuffer b) {
        byte[] out = new byte[b.remaining()];
        b.duplicate().get(out);
        return out;
    }

    /** 自己的光叠上世界的光。 */
    static int mix(int own, int world) {
        if (world == -1) return own;
        return Math.max(own & 0xFFFF, world & 0xFFFF) | Math.max(0, (own >>> 16) - 240 + (world >>> 16)) << 16;
    }

    private final float[] moved = new float[3];

    private void ensureLit(Layer l) {
        if (l.lit != null) return;
        l.lit = l.vertices;
        if (!lit || l.vertices.length == 0) return;
        var b = java.nio.ByteBuffer.wrap(l.vertices).order(java.nio.ByteOrder.nativeOrder());
        int n = l.vertices.length / l.stride;
        boolean capture = l.ownLight == null;
        if (capture) l.ownLight = new int[]{b.getInt(UV2)};
        for (int i=0, offset=0; i<n; ++i,offset+=l.stride) {
            int own;
            if (capture) {
                own=b.getInt(offset+UV2);
                if (l.ownLight.length==1 && own!=l.ownLight[0]) {
                    int first=l.ownLight[0];
                    l.ownLight=new int[n];
                    java.util.Arrays.fill(l.ownLight,0,i,first);
                }
                if (l.ownLight.length>1) l.ownLight[i]=own;
            } else own=l.ownLight[l.ownLight.length==1 ? 0 : i];
            b.putInt(offset+UV2,mix(own,world(b.getFloat(offset),b.getFloat(offset+4),b.getFloat(offset+8))));
        }
    }

    private void upload(Layer l) {
        l.slot.changed();
        if (l.uploaded && rest == null && !still && lit && l.was == null && l.draw.format() == DefaultVertexFormat.BLOCK
                && l.stride == 32 && UV2 == 24 && l.vertices.length % 32 == 0) {
            l.buffer.bind();
            if (l.compute.update(l.vertices,l.ownLight,l.a,l.b,along,low,high,lamps)) {
                l.lit = null;
                return;
            }
            l.compute.close();
        }
        try (var memory = new ByteBufferBuilder(l.vertices.length); var order = l.order == null ? null : new ByteBufferBuilder(l.order.length)) {
            long at = memory.reserve(l.vertices.length);
            ensureLit(l);
            MemoryUtil.memByteBuffer(at, l.lit.length).put(l.lit);
            if (l.was != null) for (int p = 0; p < l.lit.length; p += l.stride) {
                for (int i = 0; i < 4; i++) MemoryUtil.memPutByte(at + p + COLOR + i, (byte) Math.round((l.was[p + COLOR + i] & 255) * (1 - fade) + (l.lit[p + COLOR + i] & 255) * fade));
                for (int i = 0; i < 4; i += 2) MemoryUtil.memPutByte(at + p + UV2 + i, (byte) Math.round((l.was[p + UV2 + i] & 255) * (1 - fade) + (l.lit[p + UV2 + i] & 255) * fade));
            }
            if (l.place != null) {
                float t = along, s = 1 - t;
                for (int i = 0; i < l.place.length; i += 3, at += l.stride) {
                    MemoryUtil.memPutFloat(at, l.place[i] + l.a[i] * s + l.b[i] * t);
                    MemoryUtil.memPutFloat(at + 4, l.place[i + 1] + l.a[i + 1] * s + l.b[i + 1] * t);
                    MemoryUtil.memPutFloat(at + 8, l.place[i + 2] + l.a[i + 2] * s + l.b[i + 2] * t);
                }
            }
            var mesh = new MeshData(memory.build(), l.draw);
            l.buffer.bind();
            l.buffer.upload(mesh);
            l.uploaded = true;
            if (order != null) {
                MemoryUtil.memByteBuffer(order.reserve(l.order.length), l.order.length).put(l.order);
                l.buffer.uploadIndexBuffer(order.build());
            }
        }
    }

    /** 段内这一点的世界的光。 */
    int world(float x, float y, float z) {
        if (!lit) return -1;
        float u = part(x, 0), v = part(y, 1), w = part(z, 2), block = 0, sky = 0;
        for (int i = 0; i < 8; i++) {
            float k = ((i & 1) == 0 ? 1 - u : u) * ((i & 2) == 0 ? 1 - v : v) * ((i & 4) == 0 ? 1 - w : w);
            block += k * (lamps[i] & 0xFFFF);
            sky += k * (lamps[i] >>> 16);
        }
        return Math.round(block) | Math.round(sky) << 16;
    }

    private float part(float x, int d) {
        return high[d] <= low[d] ? 0 : Math.clamp((x - low[d] - 0.5F) / (high[d] - low[d]), 0, 1);
    }

    Vec3 middle() {
        return new Vec3((low[0] + high[0] + 1) / 2.0, (low[1] + high[1] + 1) / 2.0, (low[2] + high[2] + 1) / 2.0);
    }

    /** 隔几帧看一次世界里的光。只看有方块的地方：一段有 16 格高，薄薄一层甲板的段中间可能在地底下。 */
    void light(ClientLevel level, com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose, Vec3 origin) {
        if (still || layers.isEmpty() && entities.isEmpty() || lit && (++age & 7) != 0) return;
        if (!sample(level,pose,origin)) return;
        for (Layer l : layers.values()) {
            l.lit = null;
            upload(l);
        }
        VertexBuffer.unbind();
    }

    private boolean sample(ClientLevel level, com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose, Vec3 origin) {
        int[] next = samples;
        int any = -1;
        boolean gap = false;
        for (int i = 0; i < 8; i++) {
            next[i] = WorldLight.sample(level, pose.world(origin.add(((i & 1) == 0 ? low : high)[0] + 0.5, ((i & 2) == 0 ? low : high)[1] + 0.5, ((i & 4) == 0 ? low : high)[2] + 0.5)));
            any = WorldLight.max(any, next[i]);
            gap |= next[i] == -1;
        }
        // 陷在实心里的角跟着别的角；全陷进去了就保持刚才的
        if (gap) for (int i = 0; i < 8; i++) if (next[i] == -1) next[i] = any != -1 ? any : lit ? lamps[i] : WorldLight.FULL;
        if (lit && java.util.Arrays.equals(next, lamps)) return false;
        lit = true;
        System.arraycopy(next, 0, lamps, 0, 8);
        return true;
    }

    private static float fogStart, fogEnd;

    static void begin(RenderType type) {
        type.setupRenderState();
        fogStart = RenderSystem.getShaderFogStart();
        fogEnd = RenderSystem.getShaderFogEnd();
    }

    void draw(RenderType type, Matrix4f view, Matrix4f projection, float distance) {
        Layer l = layers.get(type);
        if (l == null) return;
        // 着色器按顶点离原点多远算雾，这里的原点是段的角，所以把雾挪近
        float near = Math.max(0, distance - 14);
        RenderSystem.setShaderFogStart(fogStart - near);
        RenderSystem.setShaderFogEnd(fogEnd - near);
        l.buffer.bind();
        l.buffer.drawWithShader(view, projection, RenderSystem.getShader());
    }

    // Small opaque fragments share a bounded camera-relative stream. Sorted or extended
    // vertex layouts, live bends and departure fades keep their own buffers.
    static final class Stream implements AutoCloseable {
        private static final int MAX = 128 * 1024;
        private final ByteBufferBuilder data = new ByteBufferBuilder(MAX);
        private final VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        private final Matrix4f identity = new Matrix4f();
        private final org.joml.Vector3f v = new org.joml.Vector3f();
        private int bytes;

        boolean append(PieceMesh mesh, RenderType type, Matrix4f at) {
            Layer l = mesh.layers.get(type);
            if (l == null || l.order != null || l.place != null || l.was != null || l.lit == null
                    || l.lit.length > 2048 || l.lit.length % 128 != 0 || bytes + l.lit.length > MAX) return false;
            long ptr = data.reserve(l.lit.length);
            MemoryUtil.memByteBuffer(ptr,l.lit.length).put(l.lit);
            bytes += l.lit.length;
            for (long end = ptr + l.lit.length; ptr < end; ptr += 32) {
                v.set(MemoryUtil.memGetFloat(ptr),MemoryUtil.memGetFloat(ptr+4),MemoryUtil.memGetFloat(ptr+8));
                at.transformPosition(v);
                MemoryUtil.memPutFloat(ptr,v.x);
                MemoryUtil.memPutFloat(ptr+4,v.y);
                MemoryUtil.memPutFloat(ptr+8,v.z);
                v.set(MemoryUtil.memGetByte(ptr+NORMAL),MemoryUtil.memGetByte(ptr+NORMAL+1),MemoryUtil.memGetByte(ptr+NORMAL+2));
                at.transformDirection(v);
                for (int d=0; d<3; ++d) MemoryUtil.memPutByte(ptr+NORMAL+d,(byte)Math.clamp(Math.round(v.get(d)),-127,127));
            }
            return true;
        }

        void flush(ShaderInstance shader) {
            if (bytes == 0) return;
            int count = bytes / 32;
            bytes = 0;
            var mode = VertexFormat.Mode.QUADS;
            var state = new MeshData.DrawState(DefaultVertexFormat.BLOCK,count,mode.indexCount(count),mode,
                    VertexFormat.IndexType.least(count));
            var body = shader.getUniform("BodyMat");
            body.set(identity);
            body.upload();
            buffer.bind();
            buffer.upload(new MeshData(data.build(),state));
            buffer.draw();
        }

        void discard() {
            if (bytes != 0) {
                bytes = 0;
                data.clear();
            }
        }

        @Override public void close() {
            data.close();
            buffer.close();
        }
    }

    boolean indirect(RenderType type, Matrix4f pose, boolean collect) {
        Layer l = layers.get(type);
        if (l == null || l.lit == null || l.place != null || l.was != null || l.order != null
                || l.lit.length == 0 || l.lit.length > PieceArena.PAGE || l.lit.length % 128 != 0) return false;
        return !collect || PieceArena.add(l.slot,l.lit,pose);
    }

    boolean batchable(RenderType type) {
        Layer l = layers.get(type);
        return l == null || l.draw.mode() == com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS
                && l.draw.format() == DefaultVertexFormat.BLOCK && l.stride == 32;
    }

    /** 用地形通道的程序画：姿态交给 {@code BodyMat}，雾由着色器按相对相机的位置算，不用挪。 */
    void draw(RenderType type, ShaderInstance shader, Matrix4f view, Matrix4f projection, Matrix4f pose) {
        Layer l = layers.get(type);
        if (l == null) return;
        shader.getUniform("BodyMat").set(pose);
        l.buffer.bind();
        l.buffer.drawWithShader(view, projection, shader);
    }

    /** 程序和 uniform 都由外面绑好（阴影）。 */
    void draw(RenderType type) {
        Layer l = layers.get(type);
        if (l == null) return;
        l.buffer.bind();
        l.buffer.draw();
    }

    /** 有方块的范围的半对角线。 */
    double radius() {
        return Math.sqrt(sq(high[0] - low[0] + 1) + sq(high[1] - low[1] + 1) + sq(high[2] - low[2] + 1)) / 2;
    }

    private static double sq(double v) {
        return v * v;
    }

    static void end(RenderType type) {
        RenderSystem.setShaderFogStart(fogStart);
        RenderSystem.setShaderFogEnd(fogEnd);
        VertexBuffer.unbind();
        type.clearRenderState();
    }
}
