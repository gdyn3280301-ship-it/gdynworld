package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.api.physics.LivingMotion;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.injection.At;

/** Keep NeoForge attribute modifiers, vanilla move order, medium branches and collision response. */
@Mixin(LivingEntity.class)
abstract class LivingMotionMixin {
    @ModifyReturnValue(method = "getDefaultGravity", at = @At("RETURN"))
    private double lordera$gravity(double original) {
        var e = (LivingEntity) (Object) this;
        double scale = LivingMotion.of(e).gravity();
        return scale == 1 ? original : original * scale;
    }

    // Consumed once by the following moveRelative in this travel call.
    @Unique private float lordera$inputCorrection;

    @WrapOperation(method = "travel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getFriction(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)F"))
    private float lordera$surfaceGrip(BlockState state, LevelReader level, BlockPos pos, Entity walker,
                                       Operation<Float> lookup) {
        float original = lookup.call(state, level, pos, walker);
        lordera$inputCorrection = 0;
        var e = (LivingEntity) (Object) this;
        if (!e.onGround() || e instanceof Player player && player.getAbilities().flying) return original;
        var f = LivingMotion.of(e);
        if (!f.materials() && f.grip() == 1 && f.inertia() == 0 && f.wetGrip() == 1) return original;
        var surface = f.materials() ? LivingMotion.surface(e, state.getBlock()) : null;
        float adjusted = LivingMotion.friction(e, original, f, surface);
        double speed = surface == null ? 1 : surface.speed();
        if (adjusted != original) {
            // Vanilla acceleration is proportional to 1/slick^3, and velocity retention
            // is 0.91*slick. Preserve steady speed while changing the time to reach it.
            double ratio = adjusted / (double) original;
            speed *= ratio * ratio * ratio * (1 - adjusted * 0.91F) / (1 - original * 0.91F);
        }
        lordera$inputCorrection = (float) (speed - 1);
        return adjusted;
    }

    @ModifyExpressionValue(method = "handleRelativeFrictionAndCalculateMovement", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getFrictionInfluencedSpeed(F)F"))
    private float lordera$steering(float original, Vec3 input, float friction) {
        var e = (LivingEntity) (Object) this;
        float correction = lordera$inputCorrection;
        lordera$inputCorrection = 0;
        if (e.onGround()) return correction == 0 ? original : original * (1 + correction);
        var f = LivingMotion.of(e);
        if ((f.airControl() == 1 && f.airTurn() == 1) || e.isPassenger() || e.isFallFlying()
                || e.isNoGravity() || e instanceof Player player && player.getAbilities().flying
                || e.onClimbable()) return original;
        return LivingMotion.steering(e, input, original, f);
    }
}
