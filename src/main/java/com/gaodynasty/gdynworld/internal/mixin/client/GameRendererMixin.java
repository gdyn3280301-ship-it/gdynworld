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
        com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.render(delta);
        com.gaodynasty.gdynworld.internal.client.fx.Resolution.end();
    }

    /** 世界按低一些的分辨率画，画手之前放大；不画手时画完世界就放大。 */
    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "renderLevel")
    private void gdynworld$scaled(DeltaTracker delta, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        com.gaodynasty.gdynworld.internal.client.fx.Resolution.begin();
        try {
            original.call(delta);
        } finally {
            com.gaodynasty.gdynworld.internal.client.fx.Resolution.end();
        }
    }

    @Inject(method = "renderLevel", require = 0, at = @At("TAIL"))
    private void gdynworld$afterHand(DeltaTracker delta, CallbackInfo ci) {
        ShaderFx.afterHand(delta.getGameTimeDeltaPartialTick(false));
    }

    /** 远景开着时把远平面推出去。 */
    @com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "getDepthFar", at = @At("RETURN"))
    private float gdynworld$far(float original) {
        return com.gaodynasty.gdynworld.internal.client.far.FarTerrain.depthFar(original);
    }

    /** 着色器文件没变就不重编。 */
    @Inject(method = "reloadShaders", at = @At("HEAD"), cancellable = true)
    private void gdynworld$sameShaders(net.minecraft.server.packs.resources.ResourceProvider from, CallbackInfo ci) {
        if (com.gaodynasty.gdynworld.internal.client.reload.ShaderFiles.same(from)) ci.cancel();
    }

    @Inject(method = "reloadShaders", at = @At("TAIL"))
    private void gdynworld$builtShaders(net.minecraft.server.packs.resources.ResourceProvider from, CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.reload.ShaderFiles.built();
    }

    /** 准星穿过传送门接着走。 */
    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;")
    private net.minecraft.world.phys.HitResult gdynworld$through(net.minecraft.world.entity.Entity who, double blocks, double entities, float partial,
                                                                 com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.minecraft.world.phys.HitResult> vanilla) {
        return com.gaodynasty.gdynworld.internal.client.portal.ClientReach.pick(who, blocks, entities, partial, () -> vanilla.call(who, blocks, entities, partial));
    }

    /** 准星按这一帧画出来的位置算。 */
    @Inject(method = "pick(F)V", at = @At("HEAD"))
    private void gdynworld$aim(float partial, CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.physics.ClientPieces.frame = partial;
    }

    @Inject(method = "pick(F)V", at = @At("TAIL"))
    private void gdynworld$bodies(float partial, CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.physics.ClientPieces.frame = -1;
    }

    /** 粒子 / 天气程序替换（ParticleLayers）：没登记时原样返回。 */
    @Inject(method = "getParticleShader", require = 0, at = @At("HEAD"), cancellable = true)
    private static void gdynworld$particleShader(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.client.renderer.ShaderInstance> cir) {
        var s = com.gaodynasty.gdynworld.internal.client.fx.ParticlePasses.replace();
        if (s != null) cir.setReturnValue(s);
    }
}
