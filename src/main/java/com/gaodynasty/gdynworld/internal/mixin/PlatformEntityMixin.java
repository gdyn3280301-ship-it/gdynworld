package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.movement.Movement;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class PlatformEntityMixin {
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method="move",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/Entity;getMovementEmission()Lnet/minecraft/world/entity/Entity$MovementEmission;"))
    private Entity.MovementEmission gdynworld$passiveCarry(Entity.MovementEmission emission) {
        return Movement.carrying((Entity)(Object)this) ? Entity.MovementEmission.NONE : emission;
    }

    // Sable redirects the invocation in move. Leave it intact and compose at the callee.
    @Inject(method="collide",at=@At("RETURN"),cancellable=true)
    private void gdynworld$collide(Vec3 request, CallbackInfoReturnable<Vec3> result) {
        Vec3 vanilla=result.getReturnValue();
        Vec3 resolved=Movement.resolve((Entity)(Object)this,request,vanilla);
        if(resolved!=vanilla) result.setReturnValue(resolved);
    }

    @ModifyVariable(method="setOnGroundWithMovement",at=@At("HEAD"),argsOnly=true,ordinal=0)
    private boolean gdynworld$ground(boolean ground) {
        var e=(Entity)(Object)this;
        return ground || (e.getDeltaMovement().y<=.01 && Movement.standing(e));
    }
}
