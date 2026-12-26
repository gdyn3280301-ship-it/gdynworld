package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

@Mixin(CraftingMenu.class)
abstract class CraftingMenuMixin {
    @WrapOperation(method = "slotChangedCraftingGrid", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/crafting/RecipeManager;getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/crafting/RecipeHolder;)Ljava/util/Optional;"))
    private static Optional<?> gdynworld$reuse(RecipeManager manager, RecipeType<?> type, RecipeInput input,
            Level level, RecipeHolder<?> hint, Operation<Optional<?>> original,
            @Local(argsOnly = true) ResultContainer result) {
        if (hint == null && type == RecipeType.CRAFTING && GdynServerConfig.lastCraft()) {
            var last = result.getRecipeUsed();
            if (last != null && last.value().getType() == type && manager.byKey(last.id()).orElse(null) == last)
                hint = last;
        }
        return original.call(manager, type, input, level, hint);
    }
}
