package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Peek mode: see through an NPC's eyes. Uses vanilla's camera-entity mechanism (the same one
 * spectators use), so nothing is sent to the server and the player's body simply stands still
 * (it can still be hurt). Shift, the NPC dying/unloading, or entering control mode ends it.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class NpcPeek {
    @Nullable
    private static GdynNpc target;

    private NpcPeek() {}

    public static boolean isActive() {
        return target != null;
    }

    @Nullable
    public static GdynNpc target() {
        return target;
    }

    /** Called from the spyglass on right-click. Returns true if peeking started. */
    public static boolean tryStartFromCrosshair() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || isActive()) {
            return false;
        }
        GdynNpc npc = NpcTargeting.lookedAt(mc.player, NpcTargeting.SPYGLASS_RANGE, 1.0F);
        if (npc == null) {
            return false;
        }
        target = npc;
        mc.setCameraEntity(npc);
        mc.gui.setOverlayMessage(Component.translatable("gui." + GdynWorld.MOD_ID + ".peek.hint"), false);
        return true;
    }

    public static void stop() {
        if (target == null) {
            return;
        }
        target = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.setCameraEntity(mc.player);
        }
    }

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        if (target == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean gone = mc.player == null || mc.level == null || target.isRemoved() || !target.isAlive()
                || target.level() != mc.level;
        if (gone || mc.options.keyShift.isDown() || ControlCamera.isActive() || mc.getCameraEntity() != target) {
            stop();
        }
    }

    /** While peeking, attack/use/pick-block must not act on the world from the NPC's view. */
    @SubscribeEvent
    static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (isActive()) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }
}
