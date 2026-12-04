package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

/** 基于数据的列表 (数据包可以更改它们). */
public final class GdynTags {
    /** 自然块 NPC 可以通过挖掘清理路径 (从来没有任何东西被放置出于某种原因，比如钻石块). */
    public static final TagKey<Block> NPC_DIGGABLE = BlockTags.create(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_diggable"));
    /** 价格低的方块，NPC可能用于弥合差距和跳跃。 */
    public static final TagKey<Item> NPC_BRIDGE_BLOCKS = ItemTags.create(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_bridge_blocks"));

    private GdynTags() {}
}
