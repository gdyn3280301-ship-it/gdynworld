package com.gaodynasty.gdynworld.api.script;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.ItemLike;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 改配方（{@code RuleScript.recipes}）：删、加、按 JSON 加任何模组的配方类型。每次数据包加载完、脚本重载后，都从数据包原来的配方
 * 重新算一遍（删掉的脚本不会留下改动），然后发给所有玩家。
 * <pre>{@code
 * @Override public void recipes(RecipeEdits r) {
 *     r.remove("minecraft:iron_sword");                       // 按配方 ID
 *     r.removeOutput(Items.TNT);                              // 所有产出 TNT 的
 *     r.shaped("mypack:blaze_sword", new ItemStack(Items.DIAMOND_SWORD), new String[] {" B ", " B ", " S "},
 *              'B', Items.BLAZE_ROD, 'S', "#c:rods/wooden");  // 物品、物品 ID、#标签都行
 *     r.shapeless("mypack:easy_bread", new ItemStack(Items.BREAD, 2), Items.WHEAT, Items.WHEAT);
 *     r.smelting("mypack:flesh_to_leather", Items.ROTTEN_FLESH, new ItemStack(Items.LEATHER), 0.1F, 200);
 *     r.json("mypack:anything", "{\"type\":\"minecraft:stonecutting\", ...}");   // 任何配方类型（模组的也行）
 * }
 * }</pre>
 * 删在加之前算：脚本加的配方不会被别的脚本的 {@code remove} 删掉，除非 ID 相同（后加的覆盖先加的）。
 */
public final class RecipeEdits {
    private final HolderLookup.Provider registries;
    private final Collection<RecipeHolder<?>> base;
    final List<Predicate<RecipeHolder<?>>> removes = new ArrayList<>();
    final Map<ResourceLocation, RecipeHolder<?>> adds = new HashMap<>();

    /** 引擎用。 */
    public RecipeEdits(HolderLookup.Provider registries, Collection<RecipeHolder<?>> base) {
        this.registries = registries;
        this.base = base;
    }

    /** 数据包原来的配方（只读，查用）。 */
    public Collection<RecipeHolder<?>> original() {
        return base;
    }

    public void remove(String id) {
        ResourceLocation rl = ResourceLocation.parse(id);
        removes.add(h -> h.id().equals(rl));
    }

    public void removeIf(Predicate<RecipeHolder<?>> which) {
        removes.add(which);
    }

    /** 删掉所有产出这个物品的配方。 */
    public void removeOutput(ItemLike item) {
        Item it = item.asItem();
        removes.add(h -> h.value().getResultItem(registries).is(it));
    }

    /** 删掉某种类型的全部配方（比如 {@code RecipeType.SMELTING}）。 */
    public void removeType(RecipeType<?> type) {
        removes.add(h -> h.value().getType() == type);
    }

    public void add(String id, Recipe<?> recipe) {
        ResourceLocation rl = ResourceLocation.parse(id);
        adds.put(rl, new RecipeHolder<>(rl, recipe));
    }

    /** 有序合成：图案最多 3×3，后面成对写「字符, 原料」。原料：物品、物品堆、{@code "minecraft:stick"}、{@code "#c:ingots/iron"}、{@code Ingredient}。 */
    public void shaped(String id, ItemStack result, String[] pattern, Object... keys) {
        Map<Character, Ingredient> key = new HashMap<>();
        for (int i = 0; i + 1 < keys.length; i += 2) {
            key.put((Character) keys[i], ingredient(keys[i + 1]));
        }
        add(id, new ShapedRecipe("", CraftingBookCategory.MISC, ShapedRecipePattern.of(key, pattern), result));
    }

    /** 无序合成。 */
    public void shapeless(String id, ItemStack result, Object... ingredients) {
        NonNullList<Ingredient> list = NonNullList.create();
        for (Object o : ingredients) {
            list.add(ingredient(o));
        }
        add(id, new ShapelessRecipe("", CraftingBookCategory.MISC, result, list));
    }

    /** 熔炉。 */
    public void smelting(String id, Object input, ItemStack result, float experience, int ticks) {
        add(id, new SmeltingRecipe("", CookingBookCategory.MISC, ingredient(input), result, experience, ticks));
    }

    /** 按原版数据包的 JSON 加，任何配方类型都行（模组的也是）。写错抛异常，脚本日志里能看到。 */
    public void json(String id, String json) {
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        Recipe<?> recipe = Recipe.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), obj).getOrThrow(IllegalArgumentException::new);
        add(id, recipe);
    }

    /** 物品、物品堆、物品 ID、{@code #标签}、{@code TagKey<Item>}、{@code Ingredient} 转成原料。 */
    @SuppressWarnings("unchecked")
    public static Ingredient ingredient(Object o) {
        if (o instanceof Ingredient in) {
            return in;
        }
        if (o instanceof ItemLike item) {
            return Ingredient.of(item);
        }
        if (o instanceof ItemStack stack) {
            return Ingredient.of(stack);
        }
        if (o instanceof TagKey<?> tag) {
            return Ingredient.of((TagKey<Item>) tag);
        }
        if (o instanceof String s) {
            if (s.startsWith("#")) {
                return Ingredient.of(TagKey.create(Registries.ITEM, ResourceLocation.parse(s.substring(1))));
            }
            Item item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(s))
                    .orElseThrow(() -> new IllegalArgumentException("Unknown item " + s));
            return Ingredient.of(item);
        }
        throw new IllegalArgumentException("Not an ingredient: " + o);
    }

    /** 引擎用：在原来的配方上算出结果。 */
    public List<RecipeHolder<?>> result() {
        List<RecipeHolder<?>> out = new ArrayList<>();
        for (RecipeHolder<?> h : base) {
            if (adds.containsKey(h.id())) {
                continue;
            }
            boolean gone = false;
            for (Predicate<RecipeHolder<?>> p : removes) {
                if (p.test(h)) {
                    gone = true;
                    break;
                }
            }
            if (!gone) {
                out.add(h);
            }
        }
        out.addAll(adds.values());
        return out;
    }

    /** 有没有改动。 */
    public boolean isEmpty() {
        return removes.isEmpty() && adds.isEmpty();
    }
}
