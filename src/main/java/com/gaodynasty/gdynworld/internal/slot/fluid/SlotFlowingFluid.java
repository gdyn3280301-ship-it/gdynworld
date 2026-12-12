package com.gaodynasty.gdynworld.internal.slot.fluid;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;

/** 仍由原版寻坡、合流、下落和更新方块。绑定只改变流动预算和规则。 */
final class SlotFlowingFluid {
    // 原版 LiquidBlock 将 8 折叠成下落态。额外保留一个水平态，让默认流体能流到第 8 格。
    static final int FULL_FLOW_LEVEL = 15;

    private SlotFlowingFluid() {}

    private static int supply(int slot) { return FluidSlots.settings(slot).horizontalSupply() + 1; }

    private static float height(FluidState state) {
        return state.isSource() || state.getValue(BaseFlowingFluid.FALLING)
                ? 8f / 9f : state.getValue(BaseFlowingFluid.LEVEL) / 9f;
    }

    static final class Source extends BaseFlowingFluid.Source {
        final int slot;

        Source(int slot, Properties properties) {
            super(properties);
            this.slot = slot;
        }

        @Override public int getAmount(FluidState state) { return supply(slot); }
        @Override public float getOwnHeight(FluidState state) { return height(state); }
        @Override public int getTickDelay(LevelReader level) { return FluidSlots.settings(slot).tickRate(); }
        @Override protected int getSlopeFindDistance(LevelReader level) { return FluidSlots.settings(slot).distance(); }
        @Override protected int getDropOff(LevelReader level) { return FluidSlots.settings(slot).dropOff(); }
        @Override public boolean canConvertToSource(FluidState state, Level level, BlockPos pos) { return FluidSlots.settings(slot).infinite(); }
    }

    static final class Flowing extends BaseFlowingFluid.Flowing {
        final int slot;

        Flowing(int slot, Properties properties) {
            super(properties);
            this.slot = slot;
        }

        @Override
        public int getAmount(FluidState state) {
            return state.getValue(FALLING) ? supply(slot)
                    : Math.min(state.getValue(LEVEL), FluidSlots.settings(slot).horizontalSupply());
        }

        @Override public float getOwnHeight(FluidState state) { return height(state); }
        @Override public int getTickDelay(LevelReader level) { return FluidSlots.settings(slot).tickRate(); }
        @Override protected int getSlopeFindDistance(LevelReader level) { return FluidSlots.settings(slot).distance(); }
        @Override protected int getDropOff(LevelReader level) { return FluidSlots.settings(slot).dropOff(); }
        @Override public boolean canConvertToSource(FluidState state, Level level, BlockPos pos) { return FluidSlots.settings(slot).infinite(); }

        @Override
        protected BlockState createLegacyBlock(FluidState state) {
            int amount = state.getValue(LEVEL);
            int level = state.getValue(FALLING) ? 8 : amount == 8 ? FULL_FLOW_LEVEL : 8 - amount;
            return super.createLegacyBlock(state).setValue(LiquidBlock.LEVEL, level);
        }
    }
}
