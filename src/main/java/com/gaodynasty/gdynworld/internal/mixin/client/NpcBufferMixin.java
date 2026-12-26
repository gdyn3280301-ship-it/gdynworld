package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.npc.NpcVertices;
import com.mojang.blaze3d.vertex.*;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.*;

@Mixin(BufferBuilder.class)
abstract class NpcBufferMixin implements NpcVertices.Target {
    @Shadow @Final private ByteBufferBuilder buffer;
    @Shadow @Final private VertexFormat format;
    @Shadow @Final private VertexFormat.Mode mode;
    @Shadow @Final private int vertexSize;
    @Shadow private int vertices;
    @Shadow private long vertexPointer;
    @Shadow private boolean building;
    @Shadow protected abstract void endLastVertex();

    @Override public boolean gdynworld$canBatch() {
        return building && format == DefaultVertexFormat.NEW_ENTITY && vertexSize == 36 && mode == VertexFormat.Mode.QUADS;
    }

    @Override public void gdynworld$append(long address,int count) {
        if (!gdynworld$canBatch() || count<1 || count>512) throw new IllegalStateException("Invalid NPC vertex batch");
        endLastVertex();
        int bytes=count*vertexSize;
        long ptr=buffer.reserve(bytes);
        MemoryUtil.memCopy(address,ptr,bytes);
        vertexPointer=ptr+bytes-vertexSize;
        vertices+=count;
    }
}
