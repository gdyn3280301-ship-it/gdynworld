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
            drop();
            runs = ((MeshRuns.Holder) (Object) mesh).gdynworld$runs();
            if (closed || runs == null) return;
            size = mesh.drawState().vertexCount();
            region = Regions.of(section.getOrigin());
            at = region.put(mesh.vertexBuffer(), size);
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
        drop();
        closed = true;
    }
}
