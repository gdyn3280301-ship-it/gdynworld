package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import net.minecraft.client.Camera;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 在控制模式下，摄像机漂浮在地面上，远远远离其上的所有东西的听力范围。就像游戏RTS一样，把听者放在正在看的位置 (导向仍然是摄像机的，因此left/right仍然与屏幕匹配).
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
    @Redirect(method = "updateSource", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getPosition()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gdynworld$listenAtFocus(Camera camera) {
        return ControlCamera.isActive() ? ControlCamera.listenerPosition() : camera.getPosition();
    }
}
