package com.gaodynasty.gdynworld.internal.mixin.sodium;

import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 装了 Sodium 时的区段脏标通知。Sodium {@code @Overwrite} 了 {@code LevelRenderer.setSectionDirty(IIIZ)}、
 * {@code setBlocksDirty}、{@code setBlockDirty}、{@code setSectionDirtyWithNeighbors}，它们最后都落到这里
 * （方块更新和光照更新都是），和原版挂点 {@code LevelRendererVanillaTerrainMixin#gdynworld$sectionDirty} 同一语义。
 */
@Mixin(value = SodiumWorldRenderer.class, remap = false)
public abstract class SodiumSectionDirtyMixin {
    @Inject(method = "scheduleRebuildForChunk(IIIZ)V", at = @At("HEAD"))
    private void gdyn$sectionDirty(int x, int y, int z, boolean important, CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.SpatialIndex.dirty(x, y, z);
    }
}
