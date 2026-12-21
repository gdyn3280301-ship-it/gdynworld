package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.potion.PotionSlots;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.CreativeModeTabSearchRegistry;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

import java.util.List;
import java.util.Set;

public final class CreativeSlotFilter {
    private CreativeSlotFilter() {}
    static Set<String> boundEnchantments = Set.of();

    public static void filter(BuildCreativeModeTabContentsEvent event) {
        var hidden = java.util.stream.Stream.concat(event.getParentEntries().stream(), event.getSearchEntries().stream())
                .filter(CreativeSlotFilter::hidden).toList();
        for (var stack : hidden) event.remove(stack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }

    private static boolean hidden(ItemStack stack) {
        var potion = stack.get(DataComponents.POTION_CONTENTS);
        if (potion != null && potion.potion().isPresent()
                && PotionSlots.unbound(potion.potion().get().value())) return true;
        if (!stack.is(Items.ENCHANTED_BOOK)) return false;
        var stored = stack.get(DataComponents.STORED_ENCHANTMENTS);
        if (stored == null || stored.size() != 1) return false;
        var key = stored.keySet().iterator().next().unwrapKey().orElse(null);
        if (key == null || !key.location().getNamespace().equals(GdynWorld.MOD_ID)) return false;
        String path = key.location().getPath();
        return path.matches("enchant_slot_[0-9]+") && !boundEnchantments.contains(path);
    }

    static void refresh(boolean potions) {
        var player = Minecraft.getInstance().player;
        if (player == null || player.connection == null) return;
        var params = new CreativeModeTab.ItemDisplayParameters(player.connection.enabledFeatures(),
                player.canUseGameMasterBlocks(), player.registryAccess());
        if (potions) {
            BuiltInRegistries.CREATIVE_MODE_TAB.getOrThrow(CreativeModeTabs.FOOD_AND_DRINKS).buildContents(params);
            BuiltInRegistries.CREATIVE_MODE_TAB.getOrThrow(CreativeModeTabs.COMBAT).buildContents(params);
        } else {
            BuiltInRegistries.CREATIVE_MODE_TAB.getOrThrow(CreativeModeTabs.INGREDIENTS).buildContents(params);
        }
        refreshSearch(player, params);
    }

    static void refreshSearch(net.minecraft.client.player.LocalPlayer player, CreativeModeTab.ItemDisplayParameters params) {
        var search = CreativeModeTabs.searchTab();
        search.buildContents(params);
        var trees = player.connection.searchTrees();
        var items = List.copyOf(search.getDisplayItems());
        trees.updateCreativeTooltips(player.registryAccess(), items, CreativeModeTabSearchRegistry.getNameSearchKey(search));
        trees.updateCreativeTags(items, CreativeModeTabSearchRegistry.getTagSearchKey(search));
    }
}
