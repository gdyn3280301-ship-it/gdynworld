package com.gaodynasty.gdynworld.internal.concurrent;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;

/** Only canonical EMPTY slots prove emptiness. Mutable stacks with count zero can become nonempty in-place. */
public interface ReactiveHopper {
    boolean gdynworld$knownEmpty();

    interface Inventory {
        void gdynworld$countSlots(int occupied);
        boolean gdynworld$vacant();
    }

    static NonNullList<ItemStack> observe(NonNullList<ItemStack> original) {
        if (original instanceof Inventory inventory) {
            int occupied = 0;
            for (int i=0; i<original.size(); i++) if (original.get(i) != ItemStack.EMPTY) occupied++;
            inventory.gdynworld$countSlots(occupied);
        }
        return original;
    }
}
