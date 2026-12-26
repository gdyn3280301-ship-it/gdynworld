package com.gaodynasty.gdynworld.internal.client.npc;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** 原版 NEW_ENTITY 专用。暂存区只在渲染线程使用，写入时没有跨 reserve 持有的地址。 */
public final class NpcVertices extends VertexConsumerWrapper {
    public interface Target {
        boolean gdynworld$canBatch();
        void gdynworld$append(long address, int count);
    }
    private static final int STRIDE = 36;
    private static final ByteBuffer STORAGE = ByteBuffer.allocateDirect(512 * STRIDE);
    private static final long BASE = MemoryUtil.memAddress(STORAGE);
    private static boolean busy;
    private int count;
    private float nx,ny,nz;
    private int normal;

    static boolean available(VertexConsumer buffer) {
        return !busy && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                && buffer instanceof Target target && target.gdynworld$canBatch();
    }

    NpcVertices(VertexConsumer buffer) {
        super(buffer);
        busy = true;
    }

    private void flush() {
        if (count != 0) ((Target)parent).gdynworld$append(BASE,count);
        count = 0;
    }

    void finish(boolean complete) {
        try { if (complete) flush(); }
        finally { busy = false; }
    }

    @Override public VertexConsumer addVertex(float x,float y,float z) {
        flush();
        return super.addVertex(x,y,z);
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
