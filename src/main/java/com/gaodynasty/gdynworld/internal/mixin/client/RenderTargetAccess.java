package com.gaodynasty.gdynworld.internal.mixin.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RenderTarget.class)
public interface RenderTargetAccess {
    @Accessor("colorTextureId") void gdynworld$color(int texture);
}
