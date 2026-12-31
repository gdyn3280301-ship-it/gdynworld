package com.gaodynasty.gdynworld.internal.client.npc;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** 原版 NEW_ENTITY 专用。暂存区只在渲染线程使用，写入时没有跨 reserve 持有的地址。 */
public final class NpcVertices implements VertexConsumer {
    public interface Target {
        boolean gdynworld$canBatch();
        void gdynworld$append(long address, int count);
    }
    private static final int STRIDE = 36;
    private static final ByteBuffer STORAGE = ByteBuffer.allocateDirect(512 * STRIDE);
    private static final long BASE = MemoryUtil.memAddress(STORAGE);
    // Only borrowed while drawing the exact built-in adult model. A nested
    // draw cannot borrow it; available() routes that draw to its original buffer.
    private static final NpcVertices SCRATCH = new NpcVertices();
    private VertexConsumer parent;
    private int count;
    private float nx,ny,nz;
    private int normal;

    static boolean available(VertexConsumer buffer) {
        return SCRATCH.parent == null && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                && buffer instanceof Target target && target.gdynworld$canBatch();
    }

    private NpcVertices() {}

    static NpcVertices borrow(VertexConsumer buffer) {
        SCRATCH.parent = buffer;
        return SCRATCH;
    }

    private void flush() {
        if (count != 0) ((Target)parent).gdynworld$append(BASE,count);
        count = 0;
    }

    void finish(boolean complete) {
        try { if (complete) flush(); }
        finally { count = 0; parent = null; }
    }

    @Override public VertexConsumer addVertex(float x,float y,float z) {
        flush();
        parent.addVertex(x,y,z);
        return this;
    }

    @Override public VertexConsumer setColor(int r,int g,int b,int a) { parent.setColor(r,g,b,a); return this; }
    @Override public VertexConsumer setUv(float u,float v) { parent.setUv(u,v); return this; }
    @Override public VertexConsumer setUv1(int u,int v) { parent.setUv1(u,v); return this; }
    @Override public VertexConsumer setUv2(int u,int v) { parent.setUv2(u,v); return this; }
    @Override public VertexConsumer setNormal(float x,float y,float z) { parent.setNormal(x,y,z); return this; }
    @Override public VertexConsumer misc(VertexFormatElement element, int... values) {
        parent.misc(element, values);
        return this;
    }

    private static int pack(float n) { return (int)(Mth.clamp(n,-1f,1f)*127f) & 255; }

    @Override public void addVertex(float x,float y,float z,int color,float u,float v,int overlay,int light,
                                    float a,float b,float c) {
        if (count == 512) flush();
        if (nx != a || ny != b || nz != c) {
            nx=a; ny=b; nz=c;
            normal=pack(a) | pack(b)<<8 | pack(c)<<16;
        }
        long ptr=BASE+(long)STRIDE*count++;
        MemoryUtil.memPutFloat(ptr,x);
        MemoryUtil.memPutFloat(ptr+4,y);
        MemoryUtil.memPutFloat(ptr+8,z);
        MemoryUtil.memPutInt(ptr+12,FastColor.ABGR32.fromArgb32(color));
        MemoryUtil.memPutFloat(ptr+16,u);
        MemoryUtil.memPutFloat(ptr+20,v);
        MemoryUtil.memPutInt(ptr+24,overlay);
        MemoryUtil.memPutInt(ptr+28,light);
        MemoryUtil.memPutInt(ptr+32,normal);
    }
}
