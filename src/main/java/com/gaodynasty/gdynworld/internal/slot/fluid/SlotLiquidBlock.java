package com.gaodynasty.gdynworld.internal.slot.fluid;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;

final class SlotLiquidBlock extends LiquidBlock {
    final int slot;

    SlotLiquidBlock(int slot, FlowingFluid fluid, Properties properties) {
        super(fluid, properties);
        this.slot = slot;
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(LEVEL) == SlotFlowingFluid.FULL_FLOW_LEVEL ? fluid.getFlowing(8, false) : super.getFluidState(state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (level instanceof ServerLevel server && !old.is(this)) FluidUpdates.placed(server, pos, this);
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (level instanceof ServerLevel server) FluidUpdates.touch(server, pos, state.getFluidState(), this, entity);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        FluidUpdates.tick(level, pos, state.getFluidState(), this);
    }

    @Override public boolean hasDynamicLightEmission(BlockState state) { return true; }

    @Override
    public int getLightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        return FluidSlots.settings(slot).light();
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction face) {
        return face == Direction.UP && FluidSlots.settings(slot).flammable() ? 1 : 0;
    }
}
