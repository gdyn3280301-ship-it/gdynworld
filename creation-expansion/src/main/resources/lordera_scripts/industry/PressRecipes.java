package creation.industry;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 机械压板机公共配方表（热重载，支持普通压板 + 潜行压齿轮/拉线，外部脚本可直接扩展）。
 */
public final class PressRecipes {
    private static final Map<ResourceLocation, ResourceLocation> PLATES = new LinkedHashMap<>();
    private static final Map<ResourceLocation, ResourceLocation> ALT_FORMS = new LinkedHashMap<>();

    static {
        resetDefaults();
    }

    public static void resetDefaults() {
        PLATES.clear();
        ALT_FORMS.clear();
        // 普通右键：锭 -> 金属板
        registerPlate("minecraft:iron_ingot", "lordera_creation:iron_plate");
        registerPlate("minecraft:copper_ingot", "lordera_creation:copper_plate");
        registerPlate("lordera_creation:brass_ingot", "lordera_creation:brass_plate");
        registerPlate("lordera_creation:bronze_ingot", "lordera_creation:bronze_plate");
        registerPlate("lordera_creation:steel_ingot", "lordera_creation:steel_plate");
        registerPlate("lordera_creation:aluminum_ingot", "lordera_creation:aluminum_plate");
        registerPlate("lordera_creation:titanium_ingot", "lordera_creation:titanium_plate");

        // 潜行右键：锭/板 -> 齿轮或金属线
        registerAlt("minecraft:iron_ingot", "lordera_creation:iron_gear");
        registerAlt("lordera_creation:brass_ingot", "lordera_creation:brass_gear");
        registerAlt("lordera_creation:bronze_ingot", "lordera_creation:bronze_gear");
        registerAlt("lordera_creation:steel_ingot", "lordera_creation:steel_gear");
        registerAlt("minecraft:copper_ingot", "lordera_creation:copper_wire");
        registerAlt("lordera_creation:aluminum_ingot", "lordera_creation:aluminum_wire");
        registerAlt("minecraft:gold_ingot", "lordera_creation:gold_wire");
    }

    public static void registerPlate(String inputId, String outputId) {
        PLATES.put(ResourceLocation.parse(inputId), ResourceLocation.parse(outputId));
    }

    public static void registerAlt(String inputId, String outputId) {
        ALT_FORMS.put(ResourceLocation.parse(inputId), ResourceLocation.parse(outputId));
    }

    public static ItemStack match(Item input, boolean altMode) {
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(input);
        ResourceLocation outId = (altMode ? ALT_FORMS : PLATES).get(key);
        if (outId == null) return ItemStack.EMPTY;
        Item out = BuiltInRegistries.ITEM.get(outId);
        return out == Items.AIR ? ItemStack.EMPTY : new ItemStack(out, 1);
    }

    private PressRecipes() {}
}
