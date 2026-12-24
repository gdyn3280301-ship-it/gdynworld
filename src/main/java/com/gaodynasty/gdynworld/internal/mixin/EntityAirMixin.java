package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.air.AirView;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 站在船舱里的不算泡在水里，虽然水方块还在原来的地方。 */
@Mixin(Entity.class)
public abstract class EntityAirMixin {
    private static final String FLUID = "Lnet/minecraft/world/level/Level;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;";

    @ModifyExpressionValue(method = "updateFluidHeightAndDoFluidPushing()V", at = @At(value = "INVOKE", target = FLUID))
    private FluidState gdynworld$dry(FluidState f, @Local BlockPos.MutableBlockPos at) {
        return AirView.around((Entity) (Object) this, at, f);
    }

    @ModifyExpressionValue(method = "updateFluidOnEyes", at = @At(value = "INVOKE", target = FLUID))
    private FluidState gdynworld$eyes(FluidState f) {
        var e = (Entity) (Object) this;
        return AirView.at(e.level(), e.getX(), e.getEyeY(), e.getZ(), f);
    }
}
