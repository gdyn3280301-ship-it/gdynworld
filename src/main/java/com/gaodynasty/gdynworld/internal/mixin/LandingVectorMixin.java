package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.physics.movement.MotionReuse;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(net.minecraft.world.level.block.Block.class)
abstract class LandingVectorMixin {
    // The first multiply resets vertical speed. Wrapping it would box three doubles
    // on the common non-zero path. Only the second, redundant multiply is eligible.
    @WrapOperation(method = "updateEntityAfterFallOn", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/world/phys/Vec3;multiply(DDD)Lnet/minecraft/world/phys/Vec3;"), require = 0)
    private Vec3 gdynworld$landing(Vec3 v, double x, double y, double z, Operation<Vec3> original,
            net.minecraft.world.level.BlockGetter level, Entity entity) {
        if (entity instanceof GdynNpc && !entity.level().isClientSide && GdynServerConfig.motionReuse()
                && v.getClass() == Vec3.class && x == 1 && z == 1 && MotionReuse.same(v.y, v.y * y)) return v;
        return original.call(v, x, y, z);
    }
}
