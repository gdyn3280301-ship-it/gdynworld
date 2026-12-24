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

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method="move",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/Entity;isHorizontalCollisionMinor(Lnet/minecraft/world/phys/Vec3;)Z"))
    private boolean gdynworld$scrape(boolean minor) {
        return Movement.minor((Entity)(Object)this,minor);
    }

    /** 站在船上：脚下是船上那一格。脚步声、打滑、踩上去的效果都照原版。 */
    @Inject(method="getOnPos(F)Lnet/minecraft/core/BlockPos;",at=@At("RETURN"),cancellable=true)
    private void gdynworld$deck(float down,CallbackInfoReturnable<net.minecraft.core.BlockPos> result) {
        var e=(Entity)(Object)this;
        if(!e.onGround() || com.gaodynasty.gdynworld.internal.physics.space.FarZone.bodies(e.level()).isEmpty()
                || !e.level().getBlockState(result.getReturnValue()).isAir()) return;
        var deck=com.gaodynasty.gdynworld.internal.physics.space.FarZone.below(e,down);
        if(deck!=null) result.setReturnValue(deck);
    }

    @Inject(method="checkInsideBlocks",at=@At("TAIL"))
    private void gdynworld$touchDeck(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.physics.space.FarZone.touch((Entity)(Object)this);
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
