package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.movement.Movement;
import net.minecraft.world.entity.vehicle.Boat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 原版的船放在物理甲板上：原版只看真世界的方块，会以为自己在半空。 */
@Mixin(Boat.class)
abstract class BoatDeckMixin {
    @Inject(method = "getGroundFriction", at = @At("RETURN"), cancellable = true)
    private void gdynworld$deck(CallbackInfoReturnable<Float> cir) {
        if (cir.getReturnValueF() > 0) return;
        Boat b = (Boat) (Object) this;
        if (!Movement.standing(b)) return;
        var at = b.getOnPos();
        cir.setReturnValue(b.level().getBlockState(at).getFriction(b.level(), at, b));
    }
}
