package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.Berth;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 在船上的床里睡觉（{@link Berth}）。 */
@Mixin(LivingEntity.class)
public abstract class BerthSleepMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void gdynworld$followBed(CallbackInfo ci) {
        LivingEntity e = (LivingEntity) (Object) this;
        BlockPos bed = e.getSleepingPos().orElse(null);
        if (bed != null) Berth.lie(e, bed);
    }

    @Inject(method = "setPosToBed", at = @At("HEAD"), cancellable = true)
    private void gdynworld$lie(BlockPos pos, CallbackInfo ci) {
        if (Berth.lie((LivingEntity) (Object) this, pos)) ci.cancel();
    }

    @Inject(method = "stopSleeping", at = @At("HEAD"), cancellable = true)
    private void gdynworld$rise(CallbackInfo ci) {
        LivingEntity e = (LivingEntity) (Object) this;
        BlockPos bed = e.getSleepingPos().orElse(null);
        if (bed != null && Berth.rise(e, bed)) ci.cancel();
    }

    /** 人躺的方向只有东南西北四个，船斜着时取最近的。 */
    @Inject(method = "getBedOrientation", at = @At("RETURN"), cancellable = true)
    private void gdynworld$heading(CallbackInfoReturnable<Direction> cir) {
        LivingEntity e = (LivingEntity) (Object) this;
        BlockPos bed = e.getSleepingPos().orElse(null);
        Direction d = cir.getReturnValue();
        if (bed == null || d == null || d.getAxis().isVertical() || !FarZone.far(bed.getX() >> 4, bed.getZ() >> 4)) return;
        cir.setReturnValue(FarZone.heading(e.level(), bed, d));
    }
}
