package com.gaodynasty.gdynworld.api.inventory;

import com.gaodynasty.gdynworld.api.script.Part;
import com.gaodynasty.gdynworld.api.script.ScriptPart;

/**
 * Attach one non-static field to an ItemScript. Dimensions in player backpack cells,
 * fixed at script load. A whole stack shares one footprint. Hotbar and equipment
 * remain compact. Only the top-left cell stores an ItemStack.
 */
@Part("lordera:grid_footprint")
public final class GridFootprint extends ScriptPart {
    public final int width, height, foldedWidth, foldedHeight;

    /** The two-argument form has no fold action. */
    public GridFootprint(int width, int height) { this(width, height, width, height); }

    public static boolean folded(net.minecraft.world.item.ItemStack stack) {
        return stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.EMPTY).contains("lordera:grid_folded");
    }

    /** Server thread only. Expects a menu slot, not an inventory index. */
    public static boolean tryFold(net.minecraft.server.level.ServerPlayer player, int menuId, int slotId,
                                  int revision, boolean folded) {
        return com.gaodynasty.gdynworld.internal.inventory.BackpackGrid.tryFold(player, menuId, slotId, revision, folded);
    }

    public GridFootprint(int width, int height, int foldedWidth, int foldedHeight) {
        if (width < 1 || width > 9 || height < 1 || height > 3)
            throw new IllegalArgumentException("GridFootprint must fit 9x3");
        if (foldedWidth < 1 || foldedHeight < 1 || foldedWidth > width || foldedHeight > height)
            throw new IllegalArgumentException("Folded footprint must fit inside the open footprint");
        this.foldedWidth = foldedWidth;
        this.foldedHeight = foldedHeight;
        this.width = width;
        this.height = height;
    }
}
