package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 所有问世界的射线也打得到船上的方块：准星、水桶、怪的视线、模组的指示器。 */
@Mixin(BlockGetter.class)
public interface BlockClipMixin {
    @Inject(method = "clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;", at = @At("RETURN"), cancellable = true)
    private void gdynworld$aboard(ClipContext ray, CallbackInfoReturnable<BlockHitResult> cir) {
        if (!(this instanceof Level level)) return;
        BlockHitResult old = cir.getReturnValue(), hit = FarZone.clip(level, ray, old);
        if (hit != old) cir.setReturnValue(hit);
    }
}
