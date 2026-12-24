package com.gaodynasty.gdynworld.internal.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 客户端脚本的氛围覆盖（{@code ClientEnv}）改天空颜色。 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    /** 船上的声音挪到它真正的地方。 */
    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "playSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZJ)V")
    private void gdynworld$aboard(double x, double y, double z, net.minecraft.sounds.SoundEvent sound, net.minecraft.sounds.SoundSource source, float volume, float pitch,
                                  boolean delay, long seed, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> vanilla) {
        Vec3 at = com.gaodynasty.gdynworld.internal.physics.space.FarZone.real((ClientLevel) (Object) this, x, y, z);
        if (at == null) vanilla.call(x, y, z, sound, source, volume, pitch, delay, seed);
        else vanilla.call(at.x, at.y, at.z, sound, source, volume, pitch, delay, seed);
    }

    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void lordera$skyColor(Vec3 pos, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        cir.setReturnValue(com.gaodynasty.gdynworld.api.script.client.ClientEnv.sky(cir.getReturnValue()));
    }
}
