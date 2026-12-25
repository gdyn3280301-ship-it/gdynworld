package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.sound.Samples;
import com.mojang.blaze3d.audio.SoundBuffer;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** 脚本包里的、合成的采样也走原版那份缓存和声道。 */
@Mixin(SoundBufferLibrary.class)
public abstract class SoundBufferLibraryMixin {
    @Shadow @Final private Map<ResourceLocation, CompletableFuture<SoundBuffer>> cache;

    @Inject(method = "getCompleteBuffer", at = @At("HEAD"), cancellable = true)
    private void gdynworld$ours(ResourceLocation id, CallbackInfoReturnable<CompletableFuture<SoundBuffer>> cir) {
        if (id.getNamespace().equals(Samples.SPACE)) cir.setReturnValue(cache.computeIfAbsent(id, Samples::buffer));
    }

    @Inject(method = "clear", at = @At("HEAD"))
    private void gdynworld$clear(CallbackInfo ci) {
        Samples.clear();
    }
}
