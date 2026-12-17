package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.ShaderFx;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 手持物阶段：原版画完世界、AFTER_LEVEL 之后清深度画手；清之前留世界深度，手画完跑 HAND 阶段的后处理（GUI 之前）。 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(method = "renderLevel", require = 0, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;clear(IZ)V"))
    private void gdynworld$beforeHand(DeltaTracker delta, CallbackInfo ci) {
        ShaderFx.beforeHand();
    }

    @Inject(method = "renderLevel", require = 0, at = @At("TAIL"))
    private void gdynworld$afterHand(DeltaTracker delta, CallbackInfo ci) {
        ShaderFx.afterHand(delta.getGameTimeDeltaPartialTick(false));
    }

    /** 粒子 / 天气程序替换（ParticleLayers）：没登记时原样返回。 */
    @Inject(method = "getParticleShader", require = 0, at = @At("HEAD"), cancellable = true)
    private static void gdynworld$particleShader(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.client.renderer.ShaderInstance> cir) {
        var s = com.gaodynasty.gdynworld.internal.client.fx.ParticlePasses.replace();
        if (s != null) cir.setReturnValue(s);
    }
}
