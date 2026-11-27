package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

import java.util.Iterator;

/** NPC hooks that run on both client and server. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class NpcCommonEvents {
    private NpcCommonEvents() {}

    @SubscribeEvent
    static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(GdynEntities.NPC.get(), GdynNpc.createAttributes().build());
    }

    /** Exposes the backpack through the standard item-handler capabilities (other mods, hoppers, pipes). */
    @SubscribeEvent
    static void onCapabilities(RegisterCapabilitiesEvent event) {
        event.registerEntity(Capabilities.ItemHandler.ENTITY, GdynEntities.NPC.get(), (npc, ctx) -> npc.backpack());
        event.registerEntity(Capabilities.ItemHandler.ENTITY_AUTOMATION, GdynEntities.NPC.get(), (npc, side) -> npc.backpack());
    }

    /**
     * Loot of anything an NPC kills goes straight into its backpack (no item entities to tick).
     * Drops are still produced by vanilla loot tables first, so Looting and other mods' drop
     * changes apply. Whatever doesn't fit stays on the ground.
     */
    @SubscribeEvent
    static void onLivingDrops(LivingDropsEvent event) {
        if (!(event.getSource().getEntity() instanceof GdynNpc killer) || !killer.isAlive()) {
            return;
        }
        Iterator<ItemEntity> it = event.getDrops().iterator();
        while (it.hasNext()) {
            ItemEntity drop = it.next();
            ItemStack rest = killer.storeLoot(drop.getItem());
            if (rest.isEmpty()) {
                it.remove();
            } else {
                drop.setItem(rest);
            }
        }
    }
}
