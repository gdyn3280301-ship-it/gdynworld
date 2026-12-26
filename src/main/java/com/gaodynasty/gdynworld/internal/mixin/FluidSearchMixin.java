package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import it.unimi.dsi.fastutil.shorts.Short2BooleanMap;
import it.unimi.dsi.fastutil.shorts.Short2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FlowingFluid.class)
public abstract class FluidSearchMixin {
    @Unique private static final String GDYNWORLD_SLOPE = "Lnet/minecraft/world/level/material/FlowingFluid;getSlopeDistance("
            + "Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;ILnet/minecraft/core/Direction;"
            + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;"
            + "Lit/unimi/dsi/fastutil/shorts/Short2ObjectMap;Lit/unimi/dsi/fastutil/shorts/Short2BooleanMap;)I";

    @Unique
    private static boolean gdynworld$prune(FlowingFluid fluid, LevelReader level) {
        return level instanceof ServerLevel && (fluid == Fluids.WATER || fluid == Fluids.FLOWING_WATER
                || fluid == Fluids.LAVA || fluid == Fluids.FLOWING_LAVA) && GdynServerConfig.fluidSearch();
    }

    // Top-level ties are observable: only skip a strictly longer route.
    @WrapOperation(method = "getSpread", at = @At(value = "INVOKE", target = GDYNWORLD_SLOPE), require = 0)
    private int gdynworld$spread(FlowingFluid fluid, LevelReader level, BlockPos pos, int depth,
            Direction back, BlockState state, BlockPos origin, Short2ObjectMap<?> states,
            Short2BooleanMap holes, Operation<Integer> original, @Local(ordinal = 0) int best) {
        if (best < depth && gdynworld$prune(fluid, level)) return 1000;
        return original.call(fluid, level, pos, depth, back, state, origin, states, holes);
    }

    // The recursive caller keeps only the minimum, so an equal lower bound is enough.
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "getSlopeDistance",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FlowingFluid;getSlopeFindDistance(Lnet/minecraft/world/level/LevelReader;)I"), require = 0)
    private int gdynworld$descend(int limit, @Local(argsOnly = true) LevelReader level,
            @Local(argsOnly = true) int depth, @Local(ordinal = 1) int best) {
        if (best <= depth + 1 && gdynworld$prune((FlowingFluid)(Object)this, level)) return depth;
        return limit;
    }
}
