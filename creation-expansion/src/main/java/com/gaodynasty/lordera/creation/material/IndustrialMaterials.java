package com.gaodynasty.lordera.creation.material;

import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.util.valueproviders.UniformInt;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 第一阶段：标准工业矿石、基础金属、经典合金与通用半成品（全部 NeoForge 正牌注册，零动态槽占用）。
 * <ul>
 *   <li>7 种经典矿石（含深板岩矿、粗矿、锭、金属块）：锌、锡、铅、锂、铝、钴、钛；</li>
 *   <li>3 种经典合金（锭、金属块）：黄铜、青铜、工业钢；</li>
 *   <li>克制通用半成品：7 种板、4 种齿轮、3 种金属线。</li>
 * </ul>
 */
public final class IndustrialMaterials {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CreationExpansion.MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CreationExpansion.MOD_ID);

    private static final List<DeferredItem<? extends Item>> TAB_ITEMS = new ArrayList<>();

    public record OreSet(
            String name,
            DeferredBlock<Block> ore,
            DeferredBlock<Block> deepslateOre,
            DeferredBlock<Block> storageBlock,
            DeferredItem<BlockItem> oreItem,
            DeferredItem<BlockItem> deepslateOreItem,
            DeferredItem<BlockItem> storageBlockItem,
            DeferredItem<Item> raw,
            DeferredItem<Item> ingot
    ) {}

    public record AlloySet(
            String name,
            DeferredBlock<Block> storageBlock,
            DeferredItem<BlockItem> storageBlockItem,
            DeferredItem<Item> ingot
    ) {}

    // ---- 7 种经典工业矿 ----
    public static final OreSet ZINC      = oreSet("zinc",      2.5F, 3.5F, 0, 2);
    public static final OreSet TIN       = oreSet("tin",       2.5F, 3.5F, 0, 2);
    public static final OreSet LEAD      = oreSet("lead",      3.0F, 4.5F, 1, 3);
    public static final OreSet LITHIUM   = oreSet("lithium",   3.0F, 4.5F, 2, 4);
    public static final OreSet ALUMINUM  = oreSet("aluminum",  3.0F, 4.5F, 1, 3);
    public static final OreSet COBALT    = oreSet("cobalt",    4.0F, 5.5F, 2, 5);
    public static final OreSet TITANIUM  = oreSet("titanium",  4.5F, 6.0F, 3, 6);

    // ---- 3 种经典工业合金 ----
    public static final AlloySet BRASS   = alloySet("brass",   4.0F);
    public static final AlloySet BRONZE  = alloySet("bronze",  4.0F);
    public static final AlloySet STEEL   = alloySet("steel",   5.0F);

    // ---- 通用金属板 (7) ----
    public static final DeferredItem<Item> IRON_PLATE     = simpleItem("iron_plate");
    public static final DeferredItem<Item> COPPER_PLATE   = simpleItem("copper_plate");
    public static final DeferredItem<Item> BRASS_PLATE    = simpleItem("brass_plate");
    public static final DeferredItem<Item> BRONZE_PLATE   = simpleItem("bronze_plate");
    public static final DeferredItem<Item> STEEL_PLATE    = simpleItem("steel_plate");
    public static final DeferredItem<Item> ALUMINUM_PLATE = simpleItem("aluminum_plate");
    public static final DeferredItem<Item> TITANIUM_PLATE = simpleItem("titanium_plate");

    // ---- 通用齿轮 (4) ----
    public static final DeferredItem<Item> IRON_GEAR      = simpleItem("iron_gear");
    public static final DeferredItem<Item> BRASS_GEAR     = simpleItem("brass_gear");
    public static final DeferredItem<Item> BRONZE_GEAR    = simpleItem("bronze_gear");
    public static final DeferredItem<Item> STEEL_GEAR     = simpleItem("steel_gear");

    // ---- 通用金属线 (3) ----
    public static final DeferredItem<Item> COPPER_WIRE    = simpleItem("copper_wire");
    public static final DeferredItem<Item> ALUMINUM_WIRE  = simpleItem("aluminum_wire");
    public static final DeferredItem<Item> GOLD_WIRE      = simpleItem("gold_wire");

    public static List<DeferredItem<? extends Item>> tabItems() {
        return Collections.unmodifiableList(TAB_ITEMS);
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
    }

    private static OreSet oreSet(String name, float stoneHardness, float deepHardness, int xpMin, int xpMax) {
        DeferredBlock<Block> ore = BLOCKS.register(name + "_ore", () ->
                new DropExperienceBlock(UniformInt.of(xpMin, xpMax),
                        BlockBehaviour.Properties.of()
                                .strength(stoneHardness, 3.0F)
                                .requiresCorrectToolForDrops()
                                .sound(SoundType.STONE)));
        DeferredBlock<Block> deep = BLOCKS.register("deepslate_" + name + "_ore", () ->
                new DropExperienceBlock(UniformInt.of(xpMin, xpMax),
                        BlockBehaviour.Properties.of()
                                .strength(deepHardness, 3.0F)
                                .requiresCorrectToolForDrops()
                                .sound(SoundType.DEEPSLATE)));
        DeferredBlock<Block> storage = BLOCKS.register(name + "_block", () ->
                new Block(BlockBehaviour.Properties.of()
                        .strength(stoneHardness + 1.5F, 6.0F)
                        .requiresCorrectToolForDrops()
                        .sound(SoundType.METAL)));

        DeferredItem<BlockItem> oreItem = registerTab(ITEMS.registerSimpleBlockItem(name + "_ore", ore, new Item.Properties()));
        DeferredItem<BlockItem> deepItem = registerTab(ITEMS.registerSimpleBlockItem("deepslate_" + name + "_ore", deep, new Item.Properties()));
        DeferredItem<BlockItem> storageItem = registerTab(ITEMS.registerSimpleBlockItem(name + "_block", storage, new Item.Properties()));
        DeferredItem<Item> raw = registerTab(ITEMS.registerSimpleItem("raw_" + name, new Item.Properties()));
        DeferredItem<Item> ingot = registerTab(ITEMS.registerSimpleItem(name + "_ingot", new Item.Properties()));

        return new OreSet(name, ore, deep, storage, oreItem, deepItem, storageItem, raw, ingot);
    }

    private static AlloySet alloySet(String name, float hardness) {
        DeferredBlock<Block> storage = BLOCKS.register(name + "_block", () ->
                new Block(BlockBehaviour.Properties.of()
                        .strength(hardness, 6.0F)
                        .requiresCorrectToolForDrops()
                        .sound(SoundType.METAL)));
        DeferredItem<BlockItem> storageItem = registerTab(ITEMS.registerSimpleBlockItem(name + "_block", storage, new Item.Properties()));
        DeferredItem<Item> ingot = registerTab(ITEMS.registerSimpleItem(name + "_ingot", new Item.Properties()));
        return new AlloySet(name, storage, storageItem, ingot);
    }

    private static DeferredItem<Item> simpleItem(String name) {
        return registerTab(ITEMS.registerSimpleItem(name, new Item.Properties()));
    }

    private static <T extends Item> DeferredItem<T> registerTab(DeferredItem<T> item) {
        TAB_ITEMS.add(item);
        return item;
    }

    private IndustrialMaterials() {}
}
