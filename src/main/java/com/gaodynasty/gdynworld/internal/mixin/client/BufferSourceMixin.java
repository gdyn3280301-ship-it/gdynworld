package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.EntityBatch;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.SequencedMap;

/** 画世界里的对象时换成分层攒着的缓冲，见 {@link EntityBatch}。 */
@Mixin(MultiBufferSource.BufferSource.class)
abstract class BufferSourceMixin {
    @Shadow @Final protected SequencedMap<RenderType, ByteBufferBuilder> fixedBuffers;

    @Inject(method = "getBuffer", at = @At("HEAD"), cancellable = true)
    private void gdynworld$layered(RenderType type, CallbackInfoReturnable<VertexConsumer> cir) {
        VertexConsumer to = EntityBatch.buffer((MultiBufferSource.BufferSource) (Object) this, fixedBuffers, type);
        if (to != null) cir.setReturnValue(to);
    }

    @Inject(method = {"endBatch()V", "endLastBatch"}, at = @At("HEAD"))
    private void gdynworld$now(CallbackInfo ci) {
        EntityBatch.interrupted((MultiBufferSource.BufferSource) (Object) this);
    }
}
