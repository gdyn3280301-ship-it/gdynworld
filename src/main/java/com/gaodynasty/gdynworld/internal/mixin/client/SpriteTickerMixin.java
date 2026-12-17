package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 记下每个动画贴图的计时器（帧号表 TerrainLayers.Builder#atlasFrames 读它的当前帧）。 */
@Mixin(SpriteContents.Ticker.class)
public abstract class SpriteTickerMixin {
    @Inject(method = "<init>", at = @At("TAIL"), require = 0)
    private void gdynworld$track(CallbackInfo ci) {
        TerrainAtlas.track((SpriteContents.Ticker) (Object) this);
    }
}
