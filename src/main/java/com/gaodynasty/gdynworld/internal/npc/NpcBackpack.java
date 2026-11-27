package com.gaodynasty.gdynworld.internal.npc;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * NPC backpack. A plain NeoForge {@code IItemHandler}, which is the unified inventory interface
 * shared with buildings later; hoppers, pipes and other mods can use it through the entity
 * item-handler capability. Stacks keep all their data (durability, enchantments, components).
 * <p>
 * Unlike {@link ItemStackHandler#setSize}, {@link #resize} keeps the items.
 */
public class NpcBackpack extends ItemStackHandler {
    private final Runnable onChange;

    public NpcBackpack(int size, Runnable onChange) {
        super(size);
        this.onChange = onChange;
    }

    /**
     * Changes the number of slots, keeping items. Items from removed slots move into free
     * slots where possible.
     *
     * @return stacks that no longer fit (the caller decides what to do with them)
     */
    public List<ItemStack> resize(int newSize) {
        NonNullList<ItemStack> old = stacks;
        if (newSize == old.size()) {
            return List.of();
        }
        stacks = NonNullList.withSize(newSize, ItemStack.EMPTY);
        for (int i = 0; i < Math.min(old.size(), newSize); i++) {
            stacks.set(i, old.get(i));
        }
        List<ItemStack> overflow = new ArrayList<>();
        for (int i = newSize; i < old.size(); i++) {
            ItemStack rest = ItemHandlerHelper.insertItemStacked(this, old.get(i), false);
            if (!rest.isEmpty()) {
                overflow.add(rest);
            }
        }
        onChange.run();
        return overflow;
    }

    /** Inserts as much as possible, stacking onto existing stacks first. Returns what didn't fit. */
    public ItemStack insert(ItemStack stack) {
        return ItemHandlerHelper.insertItemStacked(this, stack, false);
    }

    public int usedSlots() {
        int used = 0;
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) {
                used++;
            }
        }
        return used;
    }

    /** Removes and returns all contents. */
    public List<ItemStack> takeAll() {
        List<ItemStack> all = new ArrayList<>();
        for (int i = 0; i < stacks.size(); i++) {
            if (!stacks.get(i).isEmpty()) {
                all.add(stacks.get(i));
                stacks.set(i, ItemStack.EMPTY);
            }
        }
        onChange.run();
        return all;
    }

    @Override
    protected void onContentsChanged(int slot) {
        onChange.run();
    }

    @Override
    protected void onLoad() {
        onChange.run();
    }
}
