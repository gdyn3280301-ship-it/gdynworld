package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import com.gaodynasty.gdynworld.internal.concurrent.ReactiveHopper;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.*;

/** Unknown inventory implementations, replacement lists and unopened loot tables always fall back. */
@Mixin({ChestBlockEntity.class, BarrelBlockEntity.class, DispenserBlockEntity.class})
abstract class StorageSlotsMixin implements ReactiveHopper {
    @Shadow(remap = false) private NonNullList<ItemStack> items;

    @ModifyExpressionValue(method = {"<init>", "loadAdditional"}, require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/NonNullList;withSize(ILjava/lang/Object;)Lnet/minecraft/core/NonNullList;"))
    private NonNullList<ItemStack> gdynworld$observeStorage(NonNullList<ItemStack> slots) {
        if (slots.getClass() != NonNullList.class || !GdynServerConfig.reactiveOptimization()) return slots;
        Class<?> type = ((Object)this).getClass();
        return type == ChestBlockEntity.class || type == TrappedChestBlockEntity.class
                || type == BarrelBlockEntity.class || type == DispenserBlockEntity.class || type == DropperBlockEntity.class
                ? ReactiveHopper.observe(slots) : slots;
    }

    @Override public boolean gdynworld$knownEmpty() {
        return items instanceof ReactiveHopper.Inventory s && s.gdynworld$vacant()
                && ((RandomizableContainerBlockEntity)(Object)this).getLootTable() == null
                && GdynServerConfig.reactiveOptimization();
    }
}
