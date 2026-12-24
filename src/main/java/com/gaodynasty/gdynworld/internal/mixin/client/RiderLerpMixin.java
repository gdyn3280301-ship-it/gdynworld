package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.physics.ClientRiders;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 跟着船走的掉落物、TNT：位置按「船上哪一点」算，服务端发来的世界坐标不要，那是几刻以前的船。 */
@Mixin(Entity.class)
public abstract class RiderLerpMixin {
    @Inject(method = "lerpTo", at = @At("HEAD"), cancellable = true)
    private void gdynworld$aboard(double x, double y, double z, float yaw, float pitch, int steps, CallbackInfo ci) {
        var e = (Entity) (Object) this;
        if (e.level().isClientSide && ClientRiders.riding(e) >= 0) ci.cancel();
    }
}
