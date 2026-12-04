package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.item.NpcSpyglassItem;
import com.gaodynasty.gdynworld.internal.item.NpcWandItem;
import com.gaodynasty.gdynworld.internal.item.BuildingWandItem;
import com.gaodynasty.gdynworld.internal.item.ScriptWandItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class GdynItems {
    public static final DeferredRegister.Items REGISTER = DeferredRegister.createItems(GdynWorld.MOD_ID);

    public static final DeferredItem<NpcWandItem> NPC_WAND = REGISTER.register("npc_wand",
            () -> new NpcWandItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<NpcSpyglassItem> NPC_SPYGLASS = REGISTER.register("npc_spyglass",
            () -> new NpcSpyglassItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<BuildingWandItem> BUILDING_WAND = REGISTER.register("building_wand",
            () -> new BuildingWandItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<ScriptWandItem> SCRIPT_WAND = REGISTER.register("script_wand",
            () -> new ScriptWandItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<com.gaodynasty.gdynworld.internal.item.NpcCopyWandItem> NPC_COPY_WAND = REGISTER.register("npc_copy_wand",
            () -> new com.gaodynasty.gdynworld.internal.item.NpcCopyWandItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<net.minecraft.world.item.BlockItem> STORAGE_CRATE = REGISTER.registerSimpleBlockItem(GdynBlocks.STORAGE_CRATE);

    private GdynItems() {}
}
