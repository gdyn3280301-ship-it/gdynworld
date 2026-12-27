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

/** 只有客户注册。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class GdynClientSetup {
    private GdynClientSetup() {}

    @SubscribeEvent
    static void addPlayerLayers(EntityRenderersEvent.AddLayers event) {
        var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (var type : event.getEntityTypes()) {
            var renderer = event.getRenderer(type);
            if (renderer instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?, ?> living
                    && !(living instanceof NpcRenderer)
                    && !(living instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer)
                    && seen.add(living)) HumanoidAttachments.install(living);
        }
        for (var skin : event.getSkins()) {
            if (event.getSkin(skin) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer renderer)
                renderer.addLayer(new PlayerBodyLayer(renderer));
        }
    }

    @SubscribeEvent
    static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        com.gaodynasty.gdynworld.internal.slot.EntitySlots.each(type->event.registerEntityRenderer(type,SlotMobRenderer::new));
        event.registerEntityRenderer(GdynEntities.NPC.get(), NpcRenderer::new);
        event.registerEntityRenderer(GdynEntities.SEAT.get(), net.minecraft.client.renderer.entity.NoopRenderer::new);
        event.registerEntityRenderer(GdynEntities.SPAWN_MARKER.get(), net.minecraft.client.renderer.entity.NoopRenderer::new);
        event.registerEntityRenderer(GdynEntities.SCRIPT_PROJECTILE.get(), ScriptProjectileRenderer::new);
        event.registerEntityRenderer(GdynEntities.SCRIPT_ARROW.get(), ctx -> new net.minecraft.client.renderer.entity.ArrowRenderer<com.gaodynasty.gdynworld.internal.projectile.ScriptArrow>(ctx) {
            @Override
            public net.minecraft.resources.ResourceLocation getTextureLocation(com.gaodynasty.gdynworld.internal.projectile.ScriptArrow e) {
                return net.minecraft.client.renderer.entity.TippableArrowRenderer.NORMAL_ARROW_LOCATION;
            }
        });
    }

    /** 在控制模式的屏幕内打开单元视图 (玩家物品栏+NPC). */
    @SubscribeEvent
    static void onRegisterMenuScreens(RegisterMenuScreensEvent event) {
        event.register(GdynMenus.CONTROL.get(), (ControlMenu menu, Inventory inventory, Component title) -> new ControlModeScreen<>(menu, inventory, title));
    }

    @SubscribeEvent
    static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        // 在重新加载时重建后链接遮光器。放掉我们的，以便重新创建。
        event.registerReloadListener((ResourceManagerReloadListener) resourceManager -> UiBlur.releaseAll());
    }
}
