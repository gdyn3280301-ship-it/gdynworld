package com.gaodynasty.gdynworld.internal.api;

import net.neoforged.neoforge.items.IItemHandlerModifiable;

/**
 * Anything with an inventory in the building ↔ NPC contract: an NPC's backpack and a building's
 * storage are the same kind of thing, so hauling, building and (later) jobs move items between
 * them without knowing which is which. Standard NeoForge item handler underneath.
 */
public interface InventoryHolder {
    IItemHandlerModifiable inventory();
}
