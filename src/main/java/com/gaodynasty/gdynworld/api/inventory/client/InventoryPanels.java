package com.gaodynasty.gdynworld.api.inventory.client;

import com.gaodynasty.gdynworld.api.script.Subscription;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.client.inventory.InventoryOverlay;
import net.minecraft.world.item.ItemStack;
import java.util.function.Function;

/** Client thread. Register with own(bind(...)) in ClientScript.init().
 * The item is a snapshot. Mutations require a validated server action.
 * slot is the parent menu's slot id; index is the player's inventory index. */
public final class InventoryPanels {
    private InventoryPanels() {}
    public record Target(int menu, int slot, int index, int revision, ItemStack item) {}

    /** First matching Part/key wins. Returning null declines the key. */
    public static Subscription bind(String part, int glfwKey, Function<Target, View> factory) {
        return InventoryOverlay.bind(part, glfwKey, factory);
    }
}
