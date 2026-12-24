package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.ParticlePasses;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.Tesselator;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.texture.TextureManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 记下当前在画的粒子类别（ParticleLayers 的 ParticleSheet）。 */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineMixin {
    /** 船上的粒子（碎屑、烟）挪到真正的地方。 */
    @org.spongepowered.asm.mixin.injection.Inject(method = "add", at = @At("HEAD"))
    private void gdynworld$aboard(net.minecraft.client.particle.Particle p, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.physics.ClientPieces.move(p);
    }

    @WrapOperation(method = "render(Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;Ljava/util/function/Predicate;)V",
            require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/particle/ParticleRenderType;begin(Lcom/mojang/blaze3d/vertex/Tesselator;Lnet/minecraft/client/renderer/texture/TextureManager;)Lcom/mojang/blaze3d/vertex/BufferBuilder;"))
    private BufferBuilder gdynworld$sheet(ParticleRenderType type, Tesselator tesselator, TextureManager textures, Operation<BufferBuilder> original) {
        ParticlePasses.sheet(type);
        return original.call(type, tesselator, textures);
    }
}
