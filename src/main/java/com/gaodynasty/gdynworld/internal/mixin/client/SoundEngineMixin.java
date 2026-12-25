package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import net.minecraft.client.Camera;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.world.phys.Vec3;
import com.gaodynasty.gdynworld.internal.client.sound.Acoustics;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngineExecutor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Map;

/**
 * 在控制模式下，摄像机漂浮在地面上，远远远离其上的所有东西的听力范围。就像游戏RTS一样，把听者放在正在看的位置 (导向仍然是摄像机的，因此left/right仍然与屏幕匹配).
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin implements com.gaodynasty.gdynworld.internal.client.sound.Mixer.SoundManagerView {
    @Shadow @Final private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;
    @Shadow @Final private SoundEngineExecutor executor;

    @Inject(method = "play", at = @At(value = "INVOKE", target = "Lcom/google/common/collect/Multimap;put(Ljava/lang/Object;Ljava/lang/Object;)Z", shift = At.Shift.AFTER))
    private void gdynworld$started(CallbackInfo ci, @Local(argsOnly = true) SoundInstance sound) {
        Acoustics.started(sound, instanceToChannel.get(sound));
    }

    @Shadow public abstract boolean isActive(SoundInstance sound);

    @Override
    public boolean active(SoundInstance s) {
        return isActive(s);
    }

    /** 脚本的声音先算好这一刻多响、谁占声道，原版再推进。 */
    @Inject(method = "tickNonPaused", at = @At("HEAD"))
    private void gdynworld$mix(CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.sound.Mixer.tick(this);
    }

    @Inject(method = "tickNonPaused", at = @At("TAIL"))
    private void gdynworld$acoustics(CallbackInfo ci) {
        Acoustics.tick(instanceToChannel, executor::execute);
    }

    /** 直接交给声音引擎的（挖方块的声音、唱片），位置在船上就换成真的。 */
    @Inject(method = "play", at = @At("HEAD"))
    private void gdynworld$aboard(SoundInstance sound, CallbackInfo ci) {
        if (sound instanceof net.minecraft.client.resources.sounds.AbstractSoundInstance s) com.gaodynasty.gdynworld.internal.client.physics.ClientPieces.move(s);
    }

    @Redirect(method = "updateSource", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getPosition()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gdynworld$listenAtFocus(Camera camera) {
        return ControlCamera.isActive() ? ControlCamera.listenerPosition() : camera.getPosition();
    }
}
