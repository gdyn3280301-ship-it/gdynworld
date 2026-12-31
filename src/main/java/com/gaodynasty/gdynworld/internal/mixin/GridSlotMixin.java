package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.inventory.BackpackGrid;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Slot.class)
abstract class GridSlotMixin {
    @Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true)
    private void gdynworld$fits(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        Slot slot = (Slot)(Object)this;
        if (slot.container instanceof Inventory inv && BackpackGrid.main(slot.getContainerSlot())
                && BackpackGrid.enabled() && !BackpackGrid.of(inv).fits(slot.getContainerSlot(), stack))
            cir.setReturnValue(false);
    }
}
