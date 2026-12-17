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

/** NPC 运行于客户端和服务器。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class NpcCommonEvents {
    private NpcCommonEvents() {}

    @SubscribeEvent
    static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(GdynEntities.NPC.get(), GdynNpc.createAttributes().build());
        event.put(GdynEntities.SPAWN_MARKER.get(), net.minecraft.world.entity.Mob.createMobAttributes().build());
    }

    /** 通过标准物品处理能力开放背包，供其他模组、漏斗和管道访问。 */
    @SubscribeEvent
    static void onCapabilities(RegisterCapabilitiesEvent event) {
        event.registerEntity(Capabilities.ItemHandler.ENTITY, GdynEntities.NPC.get(), (npc, ctx) -> npc.backpack());
        event.registerEntity(Capabilities.ItemHandler.ENTITY_AUTOMATION, GdynEntities.NPC.get(), (npc, side) -> npc.backpack());
    }

    /**
     * 抢劫 NPC 杀死的任何东西直接进入其背包(没有物品实体存在到tick )。 抛落物仍然先由原版掠夺表产生，因此，抛落物和其他 Mods 的抛落物改变适用。 任何不适合留在地面上的东西都适用。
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
