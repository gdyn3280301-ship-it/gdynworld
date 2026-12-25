package com.gaodynasty.gdynworld.internal.client.fx.terrain;

import com.gaodynasty.gdynworld.GdynWorld;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.TextureAtlasStitchedEvent;

@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
final class TerrainEvents {
    private TerrainEvents() {}

    @SubscribeEvent
    static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) StillBlocks.draw(event);
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) { Unseen.tick(); }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) { StillBlocks.reset(); }

    @EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    static final class Setup {
        /** 图集重拼了，存着的贴图坐标都不对了。 */
        @SubscribeEvent
        static void onStitched(TextureAtlasStitchedEvent event) { StillBlocks.reset(); }
    }
}
