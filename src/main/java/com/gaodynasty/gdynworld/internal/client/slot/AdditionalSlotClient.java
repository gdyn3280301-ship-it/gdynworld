package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import com.gaodynasty.gdynworld.internal.slot.attribute.AttributeSlots;
import com.gaodynasty.gdynworld.internal.slot.potion.PotionSlots;
import com.gaodynasty.gdynworld.internal.slot.stat.StatSlots;
import com.gaodynasty.gdynworld.internal.slot.tab.TabSlots;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class AdditionalSlotClient {
    private AdditionalSlotClient() {}

    public static void changed(Player player) {
        names();
        FluidSlotClient.changed();
        SlotClient.rebuildTab();
        SlotAssets.markDirty();   // 穿戴贴图从材质空位的同步定义生成
        if (player instanceof LocalPlayer local && local.connection != null) {
            var params = new CreativeModeTab.ItemDisplayParameters(local.connection.enabledFeatures(),
                    local.canUseGameMasterBlocks(), local.registryAccess());
            for (int i = 0; i < TabSlots.POOL.size(); i++) {
                TabSlots.POOL.get(i).buildContents(params);
            }
            CreativeSlotFilter.refresh(true);
        }
    }

    private static void names() {
        alias(AdditionalSlots.Kind.ATTRIBUTE, AttributeSlots.POOL, "attribute.name.gdynworld.attribute_slot_", "attribute.name.", "id");
        alias(AdditionalSlots.Kind.STAT, StatSlots.POOL, "stat.gdynworld.stat_slot_", "stat.", "id");
        alias(AdditionalSlots.Kind.TAB, TabSlots.POOL, "itemGroup.gdynworld.tab_slot_", "", "title");
        alias(AdditionalSlots.Kind.SOUND, com.gaodynasty.gdynworld.internal.slot.sound.SoundSlots.POOL,
                "subtitles.gdynworld.sound_slot_", "", "subtitle");
        for (String item : new String[]{"potion", "splash_potion", "lingering_potion", "tipped_arrow"}) {
            alias(AdditionalSlots.Kind.POTION, PotionSlots.POOL, "item.minecraft." + item + ".effect.gdynworld_potion_slot_",
                    "item.minecraft." + item + ".effect.", "id");
        }
    }

    private static void alias(AdditionalSlots.Kind kind, SlotPool<?> pool, String slot, String prefix, String field) {
        for (int i = 0; i < pool.size(); i++) {
            var row = AdditionalSlots.data(kind, i);
            if (!row.contains("id")) {
                ScriptLanguage.unalias(slot + i);
                continue;
            }
            String key = row.getString(field);
            if (field.equals("id")) {
                key = key.replace(':', '.').replace('/', '.');
            }
            ScriptLanguage.alias(slot + i, prefix + key, row.getString("id"));
        }
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        if (!Minecraft.getInstance().isLocalServer()) {
            AdditionalSlots.clientLogout();
            names();
            FluidSlotClient.changed();
            SlotAssets.markDirty();
            SlotClient.rebuildTab();
            CreativeSlotFilter.refresh(true);
        }
    }
}
