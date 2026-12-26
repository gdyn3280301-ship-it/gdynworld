package creation.industry;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 耐火合金炉公共配方表（热重载，任何外部脚本可直接调 {@link #register} 追加自定义合金）。
 */
public final class AlloyRecipes {
    public record Recipe(String id, ResourceLocation a, ResourceLocation b,
                         ResourceLocation output, int count, double minCelsius) {
        public boolean matches(Item item1, Item item2) {
            ResourceLocation k1 = BuiltInRegistries.ITEM.getKey(item1);
            ResourceLocation k2 = BuiltInRegistries.ITEM.getKey(item2);
            return (k1.equals(a) && k2.equals(b)) || (k1.equals(b) && k2.equals(a));
        }

        public ItemStack createResult() {
            Item out = BuiltInRegistries.ITEM.get(output);
            return out == Items.AIR ? ItemStack.EMPTY : new ItemStack(out, count);
        }
    }

    private static final Map<String, Recipe> RECIPES = new LinkedHashMap<>();

    static {
        resetDefaults();
    }

    public static void resetDefaults() {
        RECIPES.clear();
        // 时代 I：铜 + 锌 (>=450°C) -> 2 黄铜锭；铜 + 锡 (>=450°C) -> 2 青铜锭
        register("lordera_creation:brass", "minecraft:copper_ingot", "lordera_creation:zinc_ingot",
                "lordera_creation:brass_ingot", 2, 450.0);
        register("lordera_creation:bronze", "minecraft:copper_ingot", "lordera_creation:tin_ingot",
                "lordera_creation:bronze_ingot", 2, 450.0);
        // 时代 II：铁 + 煤炭/木炭 (>=800°C) -> 工业钢锭
        register("lordera_creation:steel_coal", "minecraft:iron_ingot", "minecraft:coal",
                "lordera_creation:steel_ingot", 1, 800.0);
        register("lordera_creation:steel_charcoal", "minecraft:iron_ingot", "minecraft:charcoal",
                "lordera_creation:steel_ingot", 1, 800.0);
    }

    public static void register(String id, String itemA, String itemB, String output, int count, double minCelsius) {
        RECIPES.put(id, new Recipe(id, ResourceLocation.parse(itemA), ResourceLocation.parse(itemB),
                ResourceLocation.parse(output), Math.max(1, count), minCelsius));
    }

    public static Recipe find(Item item1, Item item2) {
        for (Recipe r : RECIPES.values()) {
            if (r.matches(item1, item2)) return r;
        }
        return null;
    }

    public static Collection<Recipe> all() {
        return RECIPES.values();
    }

    private AlloyRecipes() {}
}
