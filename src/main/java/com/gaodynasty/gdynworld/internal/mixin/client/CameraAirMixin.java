package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.physics.air.AirView;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** 镜头在干的船舱里，没有水下的雾。 */
@Mixin(Camera.class)
public abstract class CameraAirMixin {
    @Shadow private Vec3 position;

    @ModifyExpressionValue(method = "getFluidInCamera", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/BlockGetter;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;"))
    private FluidState gdynworld$dry(FluidState f) {
        var level = Minecraft.getInstance().level;
        return level == null ? f : AirView.at(level, position.x, position.y, position.z, f);
    }
}
