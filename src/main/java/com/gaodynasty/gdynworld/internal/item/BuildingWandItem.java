package com.gaodynasty.gdynworld.internal.item;

import com.gaodynasty.gdynworld.internal.building.BuildingWand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Building wand (operators). All of its input (left/right/middle click, side button, scroll with
 * Shift/Ctrl) is handled on the client by {@code BuildingWandInput}, which sends actions to
 * {@link BuildingWand} on the server; the item itself does nothing on use.
 */
public class BuildingWandItem extends Item {
    public BuildingWandItem(Properties properties) {
        super(properties);
    }

    /** Glints while a building is picked for placing. */
    @Override
    public boolean isFoil(ItemStack stack) {
        return BuildingWand.state(stack).building().isPresent();
    }
}
