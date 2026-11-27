package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.npc.NpcPeek;
import net.minecraft.client.Minecraft;
import com.gaodynasty.gdynworld.internal.network.ControlListenerPayload;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import java.util.Set;

/** Game-bus hooks for control mode: toggling, and hiding first-person-only visuals. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ControlModeClientEvents {
    /** Set when an NPC detail screen goes away; see {@link #onClientTick}. */
    static boolean returnToMapPending;

    private ControlModeClientEvents() {}

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (ControlModeKeys.TOGGLE.consumeClick()) {
            if (mc.screen == null && mc.player != null && mc.level != null) {
                NpcPeek.stop();
                mc.setScreen(ControlModeScreen.map(mc.player));
            }
        }
        // The server closed an NPC detail container: back to the map instead of leaving control mode.
        if (returnToMapPending) {
            returnToMapPending = false;
            if (ControlCamera.isActive() && mc.screen == null && mc.player != null && mc.player.isAlive()) {
                mc.setScreen(ControlModeScreen.map(mc.player));
            }
        }
        // Safety net: control mode lives only while one of its screens is open (death screen, disconnect...).
        // Switching between control-mode screens (e.g. to the inventory) keeps it alive.
        if (ControlCamera.isActive() && (!(mc.screen instanceof ControlLayer) || mc.player == null)) {
            exitControlMode();
        }
        syncListener(mc);
    }

    /** Last focus sent to the server (null = told it we're not in control mode). */
    @Nullable
    private static Vec3 sentFocus;

    /** Tells the server where we listen in control mode, so it sends us the sounds there. */
    private static void syncListener(Minecraft mc) {
        if (mc.getConnection() == null) {
            sentFocus = null;
            return;
        }
        if (ControlCamera.isActive()) {
            Vec3 focus = ControlCamera.listenerPosition();
            if (sentFocus == null || (mc.player.tickCount % 4 == 0 && sentFocus.distanceToSqr(focus) > 1.0)) {
                PacketDistributor.sendToServer(new ControlListenerPayload(true, focus));
                sentFocus = focus;
            }
        } else if (sentFocus != null) {
            PacketDistributor.sendToServer(new ControlListenerPayload(false, Vec3.ZERO));
            sentFocus = null;
        }
    }

    /** Narrow RTS field of view while in control mode (world view only, not the hand). */
    @SubscribeEvent
    static void onComputeFov(ViewportEvent.ComputeFov event) {
        if (ControlCamera.isActive() && event.usedConfiguredFov()) {
            event.setFOV(ControlCamera.fov());
        }
    }

    @SubscribeEvent
    static void onRenderLevelStage(RenderLevelStageEvent event) {
        // Always captured (cheap): control mode and the building wand both project world points.
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            ViewProjector.capture(event.getProjectionMatrix(), event.getCamera());
        }
    }

    /** Survival HUD that means nothing to a commander. Chat, effects, boss bars, titles etc. stay. */
    private static final Set<ResourceLocation> HIDDEN_LAYERS = Set.of(
            VanillaGuiLayers.CROSSHAIR,
            VanillaGuiLayers.HOTBAR,
            VanillaGuiLayers.SELECTED_ITEM_NAME,
            VanillaGuiLayers.PLAYER_HEALTH,
            VanillaGuiLayers.ARMOR_LEVEL,
            VanillaGuiLayers.FOOD_LEVEL,
            VanillaGuiLayers.AIR_LEVEL,
            VanillaGuiLayers.VEHICLE_HEALTH,
            VanillaGuiLayers.JUMP_METER,
            VanillaGuiLayers.EXPERIENCE_BAR,
            VanillaGuiLayers.EXPERIENCE_LEVEL,
            VanillaGuiLayers.SPECTATOR_TOOLTIP);

    /** Leaves control mode completely (camera, selection, hover). */
    static void exitControlMode() {
        ControlCamera.exit();
        ControlSelection.clear();
        ControlHover.clear();
    }

    /** True while the view is not the player's own eyes (control mode or peeking at an NPC). */
    public static boolean isRemoteView() {
        return ControlCamera.isActive() || NpcPeek.isActive();
    }

    @SubscribeEvent
    static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (isRemoteView() && HIDDEN_LAYERS.contains(event.getName())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void onRenderHand(RenderHandEvent event) {
        if (isRemoteView()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void onRenderBlockHighlight(RenderHighlightEvent.Block event) {
        // The vanilla highlight follows the body's crosshair, which means nothing in control mode.
        if (ControlCamera.isActive()) {
            event.setCanceled(true);
        }
    }
}
