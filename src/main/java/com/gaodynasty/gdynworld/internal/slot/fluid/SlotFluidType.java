package com.gaodynasty.gdynworld.internal.slot.fluid;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;

final class SlotFluidType extends FluidType {
    private final int slot;

    SlotFluidType(int slot, Properties properties) {
        super(properties);
        this.slot = slot;
    }

    @Override public int getLightLevel() { return FluidSlots.settings(slot).light(); }
    @Override public int getDensity() { return FluidSlots.settings(slot).density(); }
    @Override public int getViscosity() { return FluidSlots.settings(slot).viscosity(); }
    @Override public int getTemperature() { return FluidSlots.settings(slot).temperature(); }
    @Override public boolean canConvertToSource(FluidState state, LevelReader level, BlockPos pos) { return FluidSlots.settings(slot).infinite(); }
    @Override public boolean canConvertToSource(FluidStack stack) { return FluidSlots.settings(slot).infinite(); }
}
