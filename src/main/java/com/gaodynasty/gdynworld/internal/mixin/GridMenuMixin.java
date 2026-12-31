package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.inventory.BackpackGrid;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(AbstractContainerMenu.class)
abstract class GridMenuMixin {
    // Resolve on both sides. Never trust a client-supplied owner or redirect drag distribution.
    @ModifyVariable(method = "doClick", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int gdynworld$anchor(int id, int slotId, int button, ClickType click, Player player) {
        AbstractContainerMenu menu = (AbstractContainerMenu)(Object)this;
        if (id < 0 || id >= menu.slots.size() || click == ClickType.QUICK_CRAFT
                || !menu.getCarried().isEmpty() || !BackpackGrid.enabled()) return id;
        Slot slot = menu.slots.get(id);
        if (!(slot.container instanceof Inventory inv) || inv != player.getInventory()
                || !BackpackGrid.main(slot.getContainerSlot()) || !slot.isActive()) return id;
        int anchor = BackpackGrid.of(inv).anchor(slot.getContainerSlot());
        if (anchor < 0 || anchor == slot.getContainerSlot()) return id;
        for (Slot candidate : menu.slots)
            if (candidate.container == inv && candidate.getContainerSlot() == anchor && candidate.isActive())
                return candidate.index;
        return id;
    }
}
