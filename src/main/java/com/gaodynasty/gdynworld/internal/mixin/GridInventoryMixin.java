package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.inventory.BackpackGrid;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Inventory.class)
abstract class GridInventoryMixin implements BackpackGrid.Access, Container {
    @Unique private BackpackGrid gdynworld$layout;
    @Override public BackpackGrid gdynworld$grid() {
        if (gdynworld$layout == null) gdynworld$layout = new BackpackGrid();
        return gdynworld$layout;
    }

    @Override public boolean canPlaceItem(int slot, ItemStack stack) {
        return !BackpackGrid.main(slot) || !BackpackGrid.enabled()
                || BackpackGrid.of((Inventory)(Object)this).fits(slot, stack);
    }

    @Inject(method = "getFreeSlot", at = @At("HEAD"), cancellable = true)
    private void gdynworld$free(CallbackInfoReturnable<Integer> cir) {
        if (BackpackGrid.enabled()) {
            Inventory inv = (Inventory)(Object)this;
            cir.setReturnValue(BackpackGrid.of(inv).free(inv, ItemStack.EMPTY));
        }
    }

    @Unique private static final String GDYN_FREE = "Lnet/minecraft/world/entity/player/Inventory;getFreeSlot()I";

    @WrapOperation(method = "placeItemBackInInventory(Lnet/minecraft/world/item/ItemStack;Z)V",
            at = @At(value = "INVOKE", target = GDYN_FREE))
    private int gdynworld$returned(Inventory inv, Operation<Integer> original, ItemStack stack, boolean sendPacket) {
        return BackpackGrid.enabled() ? BackpackGrid.of(inv).free(inv, stack) : original.call(inv);
    }

    @WrapOperation(method = "addResource(Lnet/minecraft/world/item/ItemStack;)I",
            at = @At(value = "INVOKE", target = GDYN_FREE))
    private int gdynworld$space(Inventory inv, Operation<Integer> original, ItemStack stack) {
        return BackpackGrid.enabled() ? BackpackGrid.of(inv).free(inv, stack) : original.call(inv);
    }

    @WrapOperation(method = "add(ILnet/minecraft/world/item/ItemStack;)Z", at = @At(value = "INVOKE", target = GDYN_FREE))
    private int gdynworld$damaged(Inventory inv, Operation<Integer> original, int slot, ItemStack stack) {
        return BackpackGrid.enabled() ? BackpackGrid.of(inv).free(inv, stack) : original.call(inv);
    }

    @WrapOperation(method = "setPickedItem", at = @At(value = "INVOKE", target = GDYN_FREE))
    private int gdynworld$displaced(Inventory inv, Operation<Integer> original) {
        return BackpackGrid.enabled() ? BackpackGrid.of(inv).free(inv, inv.items.get(inv.selected)) : original.call(inv);
    }

    @Inject(method = "add(ILnet/minecraft/world/item/ItemStack;)Z", at = @At("HEAD"), cancellable = true)
    private void gdynworld$target(int slot, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (BackpackGrid.main(slot) && BackpackGrid.enabled() && getItem(slot).isEmpty()
                && !BackpackGrid.of((Inventory)(Object)this).fits(slot, stack)) cir.setReturnValue(false);
    }

    @Inject(method = "pickSlot", at = @At("HEAD"), cancellable = true)
    private void gdynworld$pick(int index, CallbackInfo ci) {
        if (!BackpackGrid.main(index) || !BackpackGrid.enabled()) return;
        Inventory inv = (Inventory)(Object)this;
        if (!BackpackGrid.of(inv).fits(index, inv.items.get(inv.getSuitableHotbarSlot()))) ci.cancel();
    }
}
