package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.movement.Movement;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class PlatformSneakMixin {
    // Sable redirects Level.noCollision here. Keep its result and only supplement empty space.
    @Inject(method="canFallAtLeast",at=@At("RETURN"),cancellable=true)
    private void gdynworld$footprint(double x,double z,float distance,CallbackInfoReturnable<Boolean> result) {
        if(result.getReturnValueZ() && Movement.foothold((Player)(Object)this,x,z,distance))
            result.setReturnValue(false);
    }

    @Inject(method="maybeBackOffFromEdge",at=@At("HEAD"),cancellable=true)
    private void gdynworld$passiveCarry(Vec3 motion,MoverType type,CallbackInfoReturnable<Vec3> result) {
        if(Movement.carrying((Player)(Object)this)) result.setReturnValue(motion);
    }
}
