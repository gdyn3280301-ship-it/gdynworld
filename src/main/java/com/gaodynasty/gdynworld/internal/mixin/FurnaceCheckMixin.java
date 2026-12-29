package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.concurrent.FurnaceCheck;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.entity.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractFurnaceBlockEntity.class)
abstract class FurnaceCheckMixin {
    @org.spongepowered.asm.mixin.Shadow int litTime, cookingProgress;
    @org.spongepowered.asm.mixin.Shadow protected net.minecraft.core.NonNullList<net.minecraft.world.item.ItemStack> items;

    // Read the two live slots. A fuel stack can become usable in place without setChanged().
    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method = "serverTick", require = 0)
    private static void gdynworld$idle(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos,
            net.minecraft.world.level.block.state.BlockState state, AbstractFurnaceBlockEntity furnace,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> vanilla) {
        var access = (FurnaceCheckMixin)(Object)furnace;
        if (access.litTime == 0 && access.cookingProgress == 0 && GdynServerConfig.reactiveOptimization()) {
            Class<?> type = furnace.getClass();
            if ((type == FurnaceBlockEntity.class || type == BlastFurnaceBlockEntity.class || type == SmokerBlockEntity.class)
                    && (access.items.get(0).isEmpty() || access.items.get(1).isEmpty())) return;
        }
        vanilla.call(level, pos, state, furnace);
    }

    @ModifyExpressionValue(method = "<init>", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/crafting/RecipeManager;createCheck(Lnet/minecraft/world/item/crafting/RecipeType;)Lnet/minecraft/world/item/crafting/RecipeManager$CachedCheck;"))
    private RecipeManager.CachedCheck<SingleRecipeInput, AbstractCookingRecipe> gdynworld$remember(
            RecipeManager.CachedCheck<SingleRecipeInput, AbstractCookingRecipe> check) {
        Class<?> type = ((Object)this).getClass();
        return (type == FurnaceBlockEntity.class || type == BlastFurnaceBlockEntity.class || type == SmokerBlockEntity.class)
                && GdynServerConfig.reactiveOptimization() ? new FurnaceCheck(check) : check;
    }
}
