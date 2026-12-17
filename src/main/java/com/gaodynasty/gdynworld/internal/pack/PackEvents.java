package com.gaodynasty.gdynworld.internal.pack;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** 开服前换上这个存档的世界包目录（脚本、着色器、素材在开服时按包读），关服撤掉。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
final class PackEvents {
    private PackEvents() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void onAboutToStart(ServerAboutToStartEvent event) {
        Packs.setWorld(event.getServer().getWorldPath(LevelResource.ROOT));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onStopped(ServerStoppedEvent event) {
        Packs.setWorld(null);
    }
}
