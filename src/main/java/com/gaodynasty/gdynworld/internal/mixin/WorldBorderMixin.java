package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 船上方块的坐标很远，世界边界设小了也不能算在边界外。 */
@Mixin(WorldBorder.class)
public abstract class WorldBorderMixin {
    @Inject(method = "isWithinBounds(DDD)Z", at = @At("HEAD"), cancellable = true)
    private void gdynworld$aboard(double x, double z, double more, CallbackInfoReturnable<Boolean> cir) {
        if (FarZone.far(x, z)) cir.setReturnValue(true);
    }
}
