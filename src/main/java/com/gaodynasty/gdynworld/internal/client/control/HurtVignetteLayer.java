package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * Red screen-edge glow while the body is hurt in control or peek mode, so the commander notices the
 * body is under attack even though the camera is elsewhere. Driven by vanilla's hurtTime.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class HurtVignetteLayer {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "control_hurt_vignette");
    private static final int STEPS = 14;
    private static final float MAX_ALPHA = 0.55F;

    private HurtVignetteLayer() {}

    @SubscribeEvent
    static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CAMERA_OVERLAYS, ID, HurtVignetteLayer::render);
    }

    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        if (!ControlModeClientEvents.isRemoteView()) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || player.hurtTime <= 0 || player.hurtDuration <= 0) {
            return;
        }
        float partial = delta.getGameTimeDeltaPartialTick(false);
        float strength = Mth.clamp((player.hurtTime - partial) / player.hurtDuration, 0.0F, 1.0F);

        int w = graphics.guiWidth();
        int h = graphics.guiHeight();
        float thickness = Math.min(w, h) / 6.0F;
        for (int i = 0; i < STEPS; i++) {
            float t = (float) i / STEPS;
            float alpha = MAX_ALPHA * strength * (1.0F - t) * (1.0F - t);
            int color = ((int) (alpha * 255.0F) << 24) | 0xD01818;
            int in0 = (int) (thickness * t);
            int in1 = (int) (thickness * (i + 1) / STEPS);
            // One ring per step: top, bottom, left, right (no overlapping corners).
            graphics.fill(in0, in0, w - in0, in1, color);
            graphics.fill(in0, h - in1, w - in0, h - in0, color);
            graphics.fill(in0, in1, in1, h - in1, color);
            graphics.fill(w - in1, in1, w - in0, h - in1, color);
        }
    }
}
