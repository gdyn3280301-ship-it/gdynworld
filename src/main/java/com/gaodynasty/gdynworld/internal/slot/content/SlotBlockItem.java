package com.gaodynasty.gdynworld.internal.slot.content;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

/** 方块空位的方块物品：名字跟方块。 */
public final class SlotBlockItem extends BlockItem {
    SlotBlockItem(SlotBlock block) {
        super(block, new Properties());
    }

    public SlotBlock slot() {
        return (SlotBlock) getBlock();
    }

    @Override
    public Component getName(ItemStack stack) {
        return SlotItem.name(slot().boundId, "block");
    }

    @Override
    public Component getDescription() {
        return SlotItem.name(slot().boundId, "block");
    }
}
