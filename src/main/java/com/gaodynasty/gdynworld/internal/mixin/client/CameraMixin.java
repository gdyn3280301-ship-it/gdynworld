package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Places the render camera at the RTS camera while control mode is on.
 * The camera entity stays the player, so the server, chunk tracking and everything else
 * keep treating the body normally. Marking the camera detached makes vanilla render the
 * player's body like in third person.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot, float roll);

    @Inject(method = "setup", at = @At("TAIL"))
    private void gdynworld$applyControlCamera(BlockGetter level, Entity entity, boolean detached,
                                              boolean thirdPersonReverse, float partialTick, CallbackInfo ci) {
        if (!ControlCamera.isActive()) {
            return;
        }
        ControlCamera.updateFrame();
        this.setRotation(ControlCamera.yaw(), ControlCamera.pitch(), 0.0F);
        this.setPosition(ControlCamera.position());
        // Only draw the body once the camera is clear of it (avoids seeing inside the head while zooming out).
        this.detached = ControlCamera.shouldRenderBody();
    }
}
