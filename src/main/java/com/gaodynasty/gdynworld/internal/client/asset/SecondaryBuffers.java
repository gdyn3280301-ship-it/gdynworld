package com.gaodynasty.gdynworld.internal.client.asset;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/** Explicit material boundaries for the isolated cutout pass. Never queue main-view layers. */
public interface SecondaryBuffers extends MultiBufferSource {
    double distanceSquared();
    boolean fits(int vertices, int materials);
    VertexConsumer vertices();
    boolean shadow();
    default void commit(ResourceLocation texture) { commit(texture,false,null,0); }
    void commit(ResourceLocation texture,boolean transparent,ResourceLocation mask,int glow);

    @Override default VertexConsumer getBuffer(RenderType type) {
        throw new UnsupportedOperationException("Secondary pass requires an explicit texture");
    }
}
