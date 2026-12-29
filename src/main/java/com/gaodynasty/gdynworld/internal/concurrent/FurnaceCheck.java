package com.gaodynasty.gdynworld.internal.concurrent;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.state.Burning;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import java.util.Optional;

/** Reuse only a positive, item-only vanilla match. Keep the furnace's own recipe priority and timing. */
public final class FurnaceCheck implements RecipeManager.CachedCheck<SingleRecipeInput, AbstractCookingRecipe> {
    private final RecipeManager.CachedCheck<SingleRecipeInput, AbstractCookingRecipe> vanilla;
    private Optional<RecipeHolder<AbstractCookingRecipe>> hit;
    private Item item;
    private int generation;

    public FurnaceCheck(RecipeManager.CachedCheck<SingleRecipeInput, AbstractCookingRecipe> vanilla) {
        this.vanilla = vanilla;
    }

    @Override public Optional<RecipeHolder<AbstractCookingRecipe>> getRecipeFor(SingleRecipeInput input, Level level) {
        if (level.isClientSide || !GdynServerConfig.reactiveOptimization() || input.item().isEmpty()) {
            hit = null;
            return vanilla.getRecipeFor(input, level);
        }
        Item current = input.item().getItem();
        if (hit != null && item == current && generation == Burning.age()
                && level.getRecipeManager().byKey(hit.get().id()).orElse(null) == hit.get()) return hit;
        hit = null;
        var found = vanilla.getRecipeFor(input, level);
        if (found.isPresent()) {
            var recipe = found.get().value();
            Class<?> type = recipe.getClass();
            if ((type == SmeltingRecipe.class || type == BlastingRecipe.class || type == SmokingRecipe.class)
                    && !recipe.getIngredients().getFirst().isCustom()) {
                generation = Burning.age();
                item = current;
                hit = found;
            }
        }
        return found;
    }
}
