package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.npc.NpcRenderer;
import com.gaodynasty.gdynworld.internal.client.ui.UiBlur;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import com.gaodynasty.gdynworld.internal.registry.GdynMenus;
import com.gaodynasty.gdynworld.internal.client.control.ControlModeScreen;
import com.gaodynasty.gdynworld.internal.npc.menu.ControlMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

/** Client-only registrations. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class GdynClientSetup {
    private GdynClientSetup() {}

    @SubscribeEvent
    static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(GdynEntities.NPC.get(), NpcRenderer::new);
    }

    /** Unit views (player inventory + NPCs) open inside control mode's own screen. */
    @SubscribeEvent
    static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(GdynMenus.CONTROL.get(), (ControlMenu menu, Inventory inventory, Component title) -> new ControlModeScreen<>(menu, inventory, title));
    }

    @SubscribeEvent
    static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        // Post-chain shaders are rebuilt on reload; drop ours so they get recreated.
        event.registerReloadListener((ResourceManagerReloadListener) resourceManager -> UiBlur.releaseAll());
    }
}
