package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.world.BlastCache;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** 爆炸的射线走 {@link BlastCache}，逻辑还是原版的。 */
@Mixin(Explosion.class)
public abstract class BlastMixin {
    @Shadow @Final private Level level;
    @Shadow @Final private double x;
    @Shadow @Final private double y;
    @Shadow @Final private double z;
    @Shadow @Final private float radius;

    @WrapMethod(method = "explode")
    private void gdynworld$cached(Operation<Void> original) {
        BlastCache.begin(level, x, y, z, radius);
        try {
            original.call();
        } finally {
            BlastCache.end(level);
        }
    }

    @WrapOperation(method = "explode", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState gdynworld$state(Level level, BlockPos pos, Operation<BlockState> original) {
        BlockState s = BlastCache.state(level, pos);
        return s != null ? s : original.call(level, pos);
    }

    @WrapOperation(method = "explode", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;"))
    private FluidState gdynworld$fluid(Level level, BlockPos pos, Operation<FluidState> original) {
        BlockState s = BlastCache.state(level, pos);
        return s != null ? s.getFluidState() : original.call(level, pos);
    }

    @WrapMethod(method = "getSeenPercent")
    private static float gdynworld$once(Vec3 from, Entity entity, Operation<Float> original) {
        float was = BlastCache.remembered(entity, from);
        if (was >= 0) return was;
        float seen = original.call(from, entity);
        BlastCache.remember(entity, from, seen);
        return seen;
    }

    @WrapOperation(method = "getSeenPercent", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private static BlockHitResult gdynworld$ray(Level level, ClipContext ray, Operation<BlockHitResult> original) {
        int r = BlastCache.blocked(level, ray);
        if (r < 0) return original.call(level, ray);
        Vec3 to = ray.getTo();
        var at = BlockPos.containing(to);
        return r == 0 ? BlockHitResult.miss(to, net.minecraft.core.Direction.UP, at) : new BlockHitResult(to, net.minecraft.core.Direction.UP, at, false);
    }
}
