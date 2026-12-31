package com.gaodynasty.lordera.creation.tweaks;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 物品物理重量公共表（单位：kg，供创造附属「原版调整」与工业附属载具/物流系统共用）。
 * <p>
 * 潜影盒等容器物品自动递归累加内部所有物品总重量，绝不凭空减重。
 */
public final class ItemWeight {
    private static final Map<Item, Double> CUSTOM = new ConcurrentHashMap<>();

    private ItemWeight() {}

    /** 注册或覆盖单个物品的单件重量（kg）。 */
    public static void register(Item item, double kgPerItem) {
        if (item != null && Double.isFinite(kgPerItem) && kgPerItem >= 0.0) {
            CUSTOM.put(item, kgPerItem);
        }
    }

    /** 计算整组物品堆栈的总重量（kg），自动递归计算潜影盒/收纳袋内部重量。 */
    public static double stackWeightKg(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return 0.0;
        double base = unitWeightKg(stack.getItem()) * stack.getCount();
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        if (container != null) {
            for (ItemStack inner : container.nonEmptyItems()) {
                base += stackWeightKg(inner);
            }
        }
        return base;
    }

    /** 计算玩家全背包（含副手、护甲、主背包）总负重（kg）。 */
    public static double playerLoadKg(Player player) {
        double total = 0.0;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty()) total += stackWeightKg(st);
        }
        return total;
    }

    /** 单件物品的默认物理重量估算（kg），优先使用显式注册表，其次按材质与注册名分类。 */
    public static double unitWeightKg(Item item) {
        Double custom = CUSTOM.get(item);
        if (custom != null) return custom;

        if (item == Items.ANVIL || item == Items.CHIPPED_ANVIL || item == Items.DAMAGED_ANVIL) return 90.0;
        if (item == Items.NETHERITE_BLOCK || item == Items.GOLD_BLOCK || item == Items.IRON_BLOCK || item == Items.COPPER_BLOCK) return 45.0;
        if (item == Items.RAW_IRON_BLOCK || item == Items.RAW_GOLD_BLOCK || item == Items.RAW_COPPER_BLOCK) return 40.0;
        if (item == Items.WATER_BUCKET || item == Items.LAVA_BUCKET || item == Items.MILK_BUCKET) return 12.0;

        String path = BuiltInRegistries.ITEM.getKey(item).getPath();
        if (path.endsWith("_ore") || path.contains("_ore_")) return 4.5;
        if (path.startsWith("raw_")) return 3.2;
        if (path.endsWith("_ingot")) return 1.8;
        if (path.endsWith("_block") && (path.contains("iron") || path.contains("steel") || path.contains("copper")
                || path.contains("brass") || path.contains("gold") || path.contains("tin") || path.contains("zinc")
                || path.contains("lead") || path.contains("nickel") || path.contains("cobalt") || path.contains("titanium"))) {
            return 36.0;
        }
        if (path.contains("bauxite") || path.contains("aluminum") || path.contains("aluminium")) return 1.4;
        if (path.contains("shulker_box")) return 6.0;
        if (path.contains("stone") || path.contains("deepslate") || path.contains("obsidian") || path.contains("concrete")) return 2.2;
        if (path.contains("log") || path.contains("wood")) return 1.4;
        if (path.contains("bucket")) return 8.0;
        if (path.contains("boiler") || path.contains("engine") || path.contains("kiln") || path.contains("transformer")
                || path.contains("dynamo") || path.contains("motor") || path.contains("furnace")) return 28.0;
        if (item instanceof BlockItem) return 0.8;
        return 0.15;
    }
}
