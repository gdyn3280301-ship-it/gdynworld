package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import net.minecraft.client.Camera;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * In control mode the camera floats far above the ground, out of hearing range of everything
 * on it. Like RTS games, place the listener at the point being looked at instead (orientation
 * stays the camera's, so left/right still match the screen).
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
    @Redirect(method = "updateSource", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getPosition()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gdynworld$listenAtFocus(Camera camera) {
        return ControlCamera.isActive() ? ControlCamera.listenerPosition() : camera.getPosition();
    }
}
