package com.gaodynasty.gdynworld.internal.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 仅在未安装 Sodium 时应用的原版 {@link LevelRenderer} 地形渲染与区块脏标挂点。
 * Sodium 会 {@code @Overwrite} {@code renderSectionLayer} / {@code setSectionDirty}，导致任何注入器在准备阶段直接抛出
 * {@code InvalidInjectionException}，因此由 {@link com.gaodynasty.gdynworld.internal.mixin.GdynMixinPlugin} 在检测到 Sodium 时跳过。
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererVanillaTerrainMixin {
    // Terrain layer programs: swap the shader vanilla is about to apply, bind extra outputs around the section draws.
    @ModifyExpressionValue(method = "renderSectionLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;getShader()Lnet/minecraft/client/renderer/ShaderInstance;"))
    private ShaderInstance gdynworld$terrainShader(ShaderInstance original, RenderType type) {
        return original == null ? null : com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.choose(type, original);
    }

    @Inject(method = "renderSectionLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ShaderInstance;apply()V", shift = At.Shift.AFTER))
    private void gdynworld$terrainBegin(CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.beginDraw();
    }

    @Inject(method = "renderSectionLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ShaderInstance;clear()V"))
    private void gdynworld$terrainEnd(CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.endDraw();
    }

    // Spatial data: block and light updates both mark the section dirty here (the 4-arg private overload every path ends in).
    @Inject(method = "setSectionDirty(IIIZ)V", require = 0, at = @At("HEAD"))
    private void gdynworld$sectionDirty(int x, int y, int z, boolean mainThread, CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.SpatialIndex.dirty(x, y, z);
        com.gaodynasty.gdynworld.internal.client.physics.ClientPieces.world(x, y, z);
    }
}
