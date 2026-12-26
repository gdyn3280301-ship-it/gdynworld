package com.gaodynasty.gdynworld.internal.client.fx.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;

/** 区段一层的网格，放在 {@link Region} 里。原版照常把它当自己的顶点缓冲来传、来关；画的时候由 {@link Regions} 成批画。 */
public final class Slice extends VertexBuffer {
    private final SectionRenderDispatcher.RenderSection section;
    private boolean closed;
    // Only repeatedly rebuilt layers get a CPU mirror. No readback and no hash collisions.
    private static final java.util.LinkedHashMap<Slice, byte[]> mirrors = new java.util.LinkedHashMap<>();
    private static final long LIMIT = Math.clamp(Runtime.getRuntime().maxMemory() / 256, 4L << 20, 24L << 20);
    private static long bytes;

    private byte[] forget() {
        byte[] old = mirrors.remove(this);
        if (old != null) bytes -= old.length;
        return old;
    }

    private void remember(java.nio.ByteBuffer data, byte[] old) {
        int n = data.remaining();
        if (n > (1 << 19) || n == 0) return;
        while (bytes + n > LIMIT) bytes -= mirrors.pollFirstEntry().getValue().length;
        byte[] copy = old != null && old.length == n ? old : new byte[n];
        data.get(data.position(), copy);
        mirrors.put(this, copy);
        bytes += n;
    }

    // Render thread only. Cap both driver calls and staging storage.
    private static final int PAGE = 4096;
    private static final int[] spans = new int[16];
    private static java.nio.ByteBuffer staging;

    private boolean sparse(java.nio.ByteBuffer data, java.nio.ByteBuffer prev, int from, int to) {
        if (to-from < 4*PAGE) return false;
        int count = 0, changed = 0;
        var src = data.duplicate();
        for (int p = from; p < to; p += PAGE) {
            int end = Math.min(to, p+PAGE);
            src.limit(data.position()+end).position(data.position()+p);
            prev.limit(end).position(p);
            if (src.mismatch(prev) < 0) continue;
            changed += end-p;
            if (count > 0 && spans[count-1] == p) spans[count-1] = end;
            else {
                if (count == spans.length) return false;
                spans[count++] = p;
                spans[count++] = end;
            }
        }
        if (count < 4 || changed * 2 > to-from) return false;
        if (staging == null) staging = java.nio.ByteBuffer.allocateDirect(1 << 19);
        staging.clear();
        for (int i = 0; i < count; i += 2) {
            src.limit(data.position()+spans[i+1]).position(data.position()+spans[i]);
            staging.put(src);
        }
        region.patchRanges(staging.flip(), at, spans, count);
        return true;
    }

    private void update(java.nio.ByteBuffer data, byte[] old, int n) {
        int start = 0, end = n;
        if (old != null && old.length == data.remaining()) {
            var prev = java.nio.ByteBuffer.wrap(old).order(data.order());
            int mismatch = data.mismatch(prev);
            if (mismatch < 0) return;
            start = mismatch / MeshRuns.STRIDE;
            int tail = old.length;
            // Byte order independent comparison. Stop at a whole vertex boundary.
            while (tail >= (start + 1) * MeshRuns.STRIDE + 8
                    && data.getLong(data.position()+tail-8) == prev.getLong(tail-8)) tail -= 8;
            end = (tail + MeshRuns.STRIDE - 1) / MeshRuns.STRIDE;
            if (sparse(data, prev, start*MeshRuns.STRIDE, end*MeshRuns.STRIDE)) return;
        }
        region.patch(data.slice(data.position()+start*MeshRuns.STRIDE, (end-start)*MeshRuns.STRIDE), at+start, end-start);
    }
    Region region;
    int at, size;
    MeshRuns runs;

    public Slice(SectionRenderDispatcher.RenderSection section) {
        super(Usage.STATIC);
        super.close();   // 用不着它自己那三个
        this.section = section;
    }

    @Override
    public void upload(MeshData mesh) {
        try (mesh) {
            RenderSystem.assertOnRenderThread();
            byte[] old = forget();
            runs = ((MeshRuns.Holder) (Object) mesh).gdynworld$runs();
            if (closed || runs == null) { drop(); return; }
            int n = mesh.drawState().vertexCount();
            var data = mesh.vertexBuffer();
            boolean reuse = region != null && n > 0 && com.gaodynasty.gdynworld.internal.config.GdynClientConfig.terrainBudget()
                    && region == Regions.of(section.getOrigin());
            if (reuse && n <= size) {
                update(data, old, n);
                if (n < size) region.give(at+n, size-n);
                size = n;
            } else {
                drop();
                size = n;
                region = Regions.of(section.getOrigin());
                at = region.put(data, size);
            }
            if (reuse) remember(data, old);
            Regions.longest(size);
        }
    }

    private void drop() {
        if (region == null) return;
        region.give(at, size);
        if (region.empty()) Regions.remove(region);
        region = null;
        size = 0;
    }

    @Override public void bind() {}

    @Override public void draw() {}

    @Override public boolean isInvalid() { return closed; }

    @Override public VertexFormat getFormat() { return com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK; }

    @Override
    public void close() {
        if (section == null) return;   // 父类构造时
        forget();
        drop();
        closed = true;
    }
}
