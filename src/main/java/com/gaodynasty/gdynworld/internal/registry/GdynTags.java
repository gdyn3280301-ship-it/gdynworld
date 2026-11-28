package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

/** Data-driven lists (data packs can change them). */
public final class GdynTags {
    /** Natural blocks NPCs may dig through to clear a path (never anything placed for a reason, like diamond blocks). */
    public static final TagKey<Block> NPC_DIGGABLE = BlockTags.create(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_diggable"));
    /** Cheap blocks NPCs may spend on bridging gaps and jumping up. */
    public static final TagKey<Item> NPC_BRIDGE_BLOCKS = ItemTags.create(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_bridge_blocks"));

    private GdynTags() {}
}
