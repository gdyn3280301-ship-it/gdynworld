package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL15;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 停稳的物体合起来画：每 32 格见方一堆，每种绘制类型只画一次。合好之前还是各画各的，看不出换了。
 * 有一件动了，只把它那段顶点清成零，别的不用重拼；攒够了新停下的再拼一次。
 */
final class RestMeshes {
    private static final int SHIFT = 5;
    private static final long GATHER = 200_000_000L, AGAIN = 700_000_000L;

    /** 一件停稳的东西怎么写进去。 */
    interface Source {
        void put(Vec3 origin, Sink to);

        /** 世界的光变了没有，变了要重拼。 */
        boolean relit();
    }

    /** 顶点坐标从这一堆的角算起。 */
    interface Sink extends MultiBufferSource {
        /** 要 {@code bytes} 这么大一段，返回写到哪。 */
        long reserve(RenderType type, VertexFormat format, int bytes);
    }

    private record Span(VertexBuffer in, int from, int bytes) {}

    static final class Bit {
        private final Source source;
        private final Cell cell;
        private List<Span> spans = List.of();
        /** 已经画在合起来的那份里，自己不用再画。 */
        boolean in;

        private Bit(Source source, Cell cell) {
            this.source = source;
            this.cell = cell;
        }
    }

    static final class Cell {
        final long key;
        final Vec3 origin;
        private final Set<Bit> bits = new LinkedHashSet<>();
        private Map<RenderType, VertexBuffer> layers = new IdentityHashMap<>();
        private boolean dirty, relook;
        private java.util.Iterator<Bit> lighting;
        private long next = System.nanoTime() + GATHER;
        /** 画出来的范围，相对 {@link #origin}。 */
        AABB bounds = new AABB(0, 0, 0, 1, 1, 1);

        private Cell(long key) {
            this.key = key;
            origin = new Vec3((double) (SectionPos.x(key) << SHIFT), SectionPos.y(key) << SHIFT, SectionPos.z(key) << SHIFT);
        }

        private Builder staging;
        private java.util.Iterator<Bit> cursor;

        private void abandon() {
            if (staging != null) staging.close();
            staging = null;
            cursor = null;
        }

        private void close() {
            abandon();
            layers.values().forEach(VertexBuffer::close);
            layers = new IdentityHashMap<>();
        }

        // Keep the previous spans live until all bits have been copied and uploaded.
        private void build(long deadline) {
            if (staging == null) {
                staging = new Builder();
                cursor = bits.iterator();
            }
            Builder to = staging;
            try {
                int copied = 0;
                while (cursor.hasNext()) {
                    Bit b = cursor.next();
                    to.starts.clear();
                    b.source.put(origin, to);
                    to.settle();
                    to.starts.forEach((t, from) -> to.later.add(new Later(b, t, from, to.sizes.get(t) - from)));
                    if (++copied >= 16 || System.nanoTime() >= deadline) return;
                }
                Map<RenderType, VertexBuffer> ready = new IdentityHashMap<>();
                try {
                    to.upload(ready);
                } catch (RuntimeException | Error failure) {
                    ready.values().forEach(VertexBuffer::close);
                    throw failure;
                }
                layers.values().forEach(VertexBuffer::close);
                layers = ready;
                bounds = to.bounds();
                for (Bit b : bits) { b.spans = new ArrayList<>(); b.in = true; }
                for (Later l : to.later) if (layers.get(l.type) != null)
                    l.bit.spans.add(new Span(layers.get(l.type), l.from, l.bytes));
                dirty = false;
                next = System.nanoTime() + AGAIN;
                abandon();
            } catch (RuntimeException | Error failure) {
                abandon();
                throw failure;
            }
        }
    }

    private record Later(Bit bit, RenderType type, int from, int bytes) {}

    /** 一堆东西拼成几份大的。 */
    private static final class Builder implements Sink, AutoCloseable {
        final Map<RenderType, ByteBufferBuilder> memory = new IdentityHashMap<>(), scratch = new IdentityHashMap<>();
        final Map<RenderType, VertexFormat> formats = new IdentityHashMap<>();
        final Map<RenderType, BufferBuilder> open = new IdentityHashMap<>();
        final Map<RenderType, Integer> sizes = new IdentityHashMap<>(), starts = new IdentityHashMap<>();
        final List<Later> later = new ArrayList<>();
        final float[] box = {1e9F, 1e9F, 1e9F, -1e9F, -1e9F, -1e9F};

        @Override public long reserve(RenderType type, VertexFormat format, int bytes) {
            int from = sizes.getOrDefault(type, 0);
            starts.putIfAbsent(type, from);
            sizes.put(type, from + bytes);
            formats.put(type, format);
            return memory.computeIfAbsent(type, k -> new ByteBufferBuilder(65536)).reserve(bytes);
        }

        @Override public VertexConsumer getBuffer(RenderType type) {
            return open.computeIfAbsent(type, k -> new BufferBuilder(scratch.computeIfAbsent(k, x -> new ByteBufferBuilder(4096)), type.mode(), type.format()));
        }

        /** 一件写完了：用原版画法攒的也收进来。 */
        void settle() {
            open.forEach((type, b) -> {
                try (MeshData mesh = b.build()) {
                    if (mesh == null) return;
                    var from = mesh.vertexBuffer();
                    MemoryUtil.memCopy(MemoryUtil.memAddress(from), reserve(type, mesh.drawState().format(), from.remaining()), from.remaining());
                }
            });
            open.clear();
        }

        void upload(Map<RenderType, VertexBuffer> out) {
            memory.forEach((type, m) -> {
                var format = formats.get(type);
                int count = sizes.get(type) / format.getVertexSize();
                var vertices = m.build();
                if (vertices == null || count == 0) return;
                long at = MemoryUtil.memAddress(vertices.byteBuffer());
                for (int i = 0; i < count; i++, at += format.getVertexSize()) for (int d = 0; d < 3; d++) {
                    float v = MemoryUtil.memGetFloat(at + d * 4);
                    box[d] = Math.min(box[d], v);
                    box[d + 3] = Math.max(box[d + 3], v);
                }
                int n = VertexFormat.Mode.QUADS.indexCount(count);
                var buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                buffer.bind();
                buffer.upload(new MeshData(vertices, new MeshData.DrawState(format, count, n, VertexFormat.Mode.QUADS, VertexFormat.IndexType.least(count))));
                out.put(type, buffer);
            });
            VertexBuffer.unbind();
        }

        AABB bounds() {
            return box[0] > box[3] ? new AABB(0, 0, 0, 0, 0, 0) : new AABB(box[0], box[1], box[2], box[3], box[4], box[5]);
        }

        @Override public void close() {
            memory.values().forEach(ByteBufferBuilder::close);
            scratch.values().forEach(ByteBufferBuilder::close);
        }
    }

    // Only dirty/relighting cells participate in the frame budget. One partial builder at a time.
    private static final LinkedHashSet<Cell> pending=new LinkedHashSet<>();
    private static final Long2ObjectOpenHashMap<Cell> ALL = new Long2ObjectOpenHashMap<>();
    private static int atlas = -1;

    private RestMeshes() {}

    static boolean on() {
        return GdynClientConfig.restBatching() && RenderMode.custom();
    }

    static int size() {
        return ALL.size();
    }

    private static long key(int x, int y, int z) {
        return SectionPos.asLong(x, y, z);
    }

    static Bit add(Vec3 middle, Source source) {
        long k = key((int) Math.floor(middle.x) >> SHIFT, (int) Math.floor(middle.y) >> SHIFT, (int) Math.floor(middle.z) >> SHIFT);
        Cell c = ALL.computeIfAbsent(k, Cell::new);
        var b = new Bit(source, c);
        c.abandon();
        c.bits.add(b);
        if (c.lighting != null) { c.lighting = null; c.relook = true; }
        c.dirty = true;
        pending.add(c);
        return b;
    }

    static void remove(@Nullable Bit b) {
        if (b == null || !b.cell.bits.remove(b)) return;
        b.cell.abandon();
        if (b.cell.lighting != null) { b.cell.lighting = null; b.cell.relook = true; }
        if (b.cell.bits.isEmpty()) {
            pending.remove(b.cell);
            ALL.remove(b.cell.key);
            b.cell.close();
            return;
        }
        if (b.in && !b.spans.isEmpty()) {
            int prior=org.lwjgl.opengl.GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            try {
                for (Span s : b.spans) {
                    GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,s.in.vertexBufferId);
                    for(int offset=0;offset<s.bytes;) {
                        int n=Math.min(empty.capacity(),s.bytes-offset);
                        GL15.nglBufferSubData(GL15.GL_ARRAY_BUFFER,(long)s.from+offset,n,MemoryUtil.memAddress0(empty));
                        offset+=n;
                    }
                }
            } finally { GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,prior); }
        }
        b.in = false;
    }

    // JVM-owned direct buffer, bounded even if a single removed span is very large.
    private static final java.nio.ByteBuffer empty=java.nio.ByteBuffer.allocateDirect(65536);

    static void clear() {
        ALL.values().forEach(Cell::close);
        pending.clear();
        ALL.clear();
    }

    /** 世界的这一段变了，光可能不一样了。 */
    static void world(int x, int y, int z) {
        if (ALL.isEmpty()) return;
        for (int cx = x - 1 >> 1; cx <= x + 1 >> 1; cx++) for (int cy = y - 1 >> 1; cy <= y + 1 >> 1; cy++) for (int cz = z - 1 >> 1; cz <= z + 1 >> 1; cz++) {
            Cell c = ALL.get(key(cx, cy, cz));
            if (c != null) { c.relook = true; pending.add(c); }
        }
    }

    /** 每帧开画前：该拼的拼，最多到 {@code until}。 */
    private static boolean refreshed;
    static void beginFrame() { refreshed = false; }

    static void refresh(long until) {
        if (refreshed || ALL.isEmpty() || System.nanoTime() >= until) return;
        refreshed = true;
        if (atlas != TerrainAtlas.generation()) {   // 贴图重排了
            atlas = TerrainAtlas.generation();
            for (Cell c : ALL.values()) {
                c.abandon();
                c.dirty = true;
                c.next = 0;
                pending.add(c);
            }
        }
        long now = System.nanoTime();
        until = Math.min(until, now + 850_000L);
        int remaining=pending.size();
        while(remaining-->0 && System.nanoTime()<until) {
            Cell c=pending.getFirst();
            if(System.nanoTime()<c.next) {
                pending.addLast(c);
                continue;
            }
            if(c.relook && c.lighting==null) {
                c.relook=false;
                c.lighting=c.bits.iterator();
            }
            if(c.lighting!=null) {
                while(c.lighting.hasNext()) {
                    if(System.nanoTime()>=until) return;
                    if(c.lighting.next().source.relit()) { c.abandon(); c.dirty=true; }
                }
                c.lighting=null;
            }
            if(c.dirty) {
                if(System.nanoTime()<until) c.build(until);
                if(!c.dirty && !c.relook) pending.remove(c);
                return;
            }
            if(c.relook) pending.addLast(c);
            else pending.remove(c);
        }
    }

    static List<Cell> seen(Frustum frustum, Vec3 cam, double reach) {
        if (ALL.isEmpty()) return List.of();
        List<Cell> out = new ArrayList<>();
        for (Cell c : ALL.values()) {
            if (c.layers.isEmpty()) continue;
            var box = c.bounds.move(c.origin);
            if (box.distanceToSqr(cam) < reach * reach && frustum.isVisible(box)) out.add(c);
        }
        return out;
    }

    static boolean has(List<Cell> cells, RenderType type) {
        for (Cell c : cells) if (c.layers.containsKey(type)) return true;
        return false;
    }

    /** 方块那几种，绘制类型已经设好。{@code shader} 不是空的就是光影的地形程序，姿态交给 {@code BodyMat}。 */
    static void blocks(List<Cell> cells, RenderType type, @Nullable ShaderInstance shader, Matrix4f view, Matrix4f projection, Vec3 cam) {
        var use = shader != null ? shader : RenderSystem.getShader();
        if (use == null) return;
        for (Cell c : cells) {
            VertexBuffer b = c.layers.get(type);
            if (b == null) continue;
            float x = (float) (c.origin.x - cam.x), y = (float) (c.origin.y - cam.y), z = (float) (c.origin.z - cam.z);
            if (shader != null) shader.getUniform("BodyMat").set(new Matrix4f().translation(x, y, z));
            else if (use.CHUNK_OFFSET != null) use.CHUNK_OFFSET.set(x, y, z);
            b.bind();
            b.drawWithShader(view, projection, use);
        }
        if (shader == null && use.CHUNK_OFFSET != null) use.CHUNK_OFFSET.set(0F, 0F, 0F);
    }

    /** 整块当外观的那种物体，用原版实体的着色器。 */
    static void bodies(List<Cell> cells, Matrix4f view, Matrix4f projection, Vec3 cam) {
        var types = new LinkedHashSet<RenderType>();
        for (Cell c : cells) types.addAll(c.layers.keySet());
        types.removeAll(RenderType.chunkBufferLayers());
        for (RenderType type : types) {
            type.setupRenderState();
            for (Cell c : cells) {
                VertexBuffer b = c.layers.get(type);
                if (b == null) continue;
                b.bind();
                b.drawWithShader(new Matrix4f(view).translate((float) (c.origin.x - cam.x), (float) (c.origin.y - cam.y), (float) (c.origin.z - cam.z)), projection, RenderSystem.getShader());
            }
            VertexBuffer.unbind();
            type.clearRenderState();
        }
    }

    /** 画进阴影。只有方块那几种，别的由 {@link BodyScene} 收。 */
    static boolean shadow(Vec3 eye, double reach, Shadow each) {
        boolean any = false;
        for (Cell c : ALL.values()) {
            if (!has(List.of(c), RenderType.solid()) && !has(List.of(c), RenderType.cutoutMipped()) && !has(List.of(c), RenderType.cutout())) continue;
            if (c.bounds.move(c.origin).distanceToSqr(eye) > reach * reach) continue;
            if (!each.test(new Matrix4f().translation((float) (c.origin.x - eye.x), (float) (c.origin.y - eye.y), (float) (c.origin.z - eye.z)), c.bounds)) continue;
            for (var t : new RenderType[]{RenderType.solid(), RenderType.cutoutMipped(), RenderType.cutout()}) {
                VertexBuffer b = c.layers.get(t);
                if (b == null) continue;
                b.bind();
                b.draw();
                any = true;
            }
        }
        return any;
    }

    /** 设好 uniform，看得见返回 true。{@code bounds} 是自己坐标里的范围。 */
    public interface Shadow {
        boolean test(Matrix4f at, AABB bounds);
    }
}
