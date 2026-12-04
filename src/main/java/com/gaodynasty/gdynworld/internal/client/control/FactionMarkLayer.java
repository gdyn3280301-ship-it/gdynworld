package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * 不在控制模式时（普通第一 / 第三人称），有阵营的 NPC 头顶也画阵营色菱形，大小随距离变，太远缩成圆点。
 * 和原版名牌一样隔墙也看得见。控制模式里由控制界面自己画（{@link UnitTags}），这里不重复。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class FactionMarkLayer {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_faction_marks");
    private static final double RANGE = 64.0;

    private FactionMarkLayer() {}

    @SubscribeEvent
    static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, ID, FactionMarkLayer::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.options.hideGui || ControlCamera.isActive() || mc.screen instanceof ControlLayer) {
            return;
        }
        float partial = delta.getGameTimeDeltaPartialTick(false);
        com.gaodynasty.gdynworld.internal.client.ui.UiDraw.batch(g, () -> draw(g, mc, partial));
    }

    private static void draw(GuiGraphics g, Minecraft mc, float partial) {
        Vec3 cam = ViewProjector.cameraPosition();
        int w = g.guiWidth(), h = g.guiHeight();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof GdynNpc npc) || npc.faction() == null || npc.isInvisible()) {
                continue;
            }
            Vec3 anchor = e.getPosition(partial).add(0, e.getBbHeight() + 0.55, 0);
            double distance = anchor.distanceTo(cam);
            if (distance > RANGE) {
                continue;
            }
            double[] screen = ViewProjector.toScreen(anchor, w, h);
            if (screen == null || screen[0] < -8 || screen[0] > w + 8 || screen[1] < -8 || screen[1] > h + 8) {
                continue;
            }
            float scale = UnitTags.scale(distance, 10.0);
            if (scale <= 0) {
                UnitTags.farMark(g, (float) screen[0], (float) screen[1], 0xFF000000 | com.gaodynasty.gdynworld.internal.faction.Factions.rgb(npc.faction()));
                continue;
            }
            g.pose().pushPose();
            g.pose().translate((float) screen[0], (float) screen[1], 0.0F);
            g.pose().scale(Math.min(scale, 1.5F), Math.min(scale, 1.5F), 1.0F);
            UnitTags.npcMark(g, npc.faction());
            g.pose().popPose();
        }
    }
}
