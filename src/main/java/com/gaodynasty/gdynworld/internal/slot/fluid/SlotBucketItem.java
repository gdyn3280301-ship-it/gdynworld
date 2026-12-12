package com.gaodynasty.gdynworld.internal.slot.fluid;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;

final class SlotBucketItem extends BucketItem {
    private final int slot;

    SlotBucketItem(int slot, Fluid fluid, Properties properties) {
        super(fluid, properties);
        this.slot = slot;
    }

    @Override
    public Component getName(ItemStack stack) {
        String id = FluidSlots.settings(slot).id();
        if (id == null) return super.getName(stack);
        Component fluid = Component.translatableWithFallback("fluid_type.gdynworld." + FluidSlots.name(slot), id);
        return Component.translatableWithFallback(getDescriptionId(), "%s",
                Component.translatable("item.gdynworld.script_fluid_bucket", fluid));
    }
}
