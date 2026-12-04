package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiIcons;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;

/**
 * 契约NPC状态卡：姓名，级别，健康，饥饿，士气，背包。
 * <p>
 * 当玩家佩戴或持有 NPC 的间谍镜并查看 NPC 时，在屏幕的右边缘显示，并在偷看时显示。 外观和滑动进出。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class NpcStatusPanel {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_status");

    private static final int WIDTH = 108;
    private static final int MARGIN = 8;
    private static final int PADDING = 6;
    private static final int ROW = 10;
    private static final int HEADER = 9;
    private static final int HEIGHT = PADDING + HEADER + 4 + ROW * 4 + PADDING - 2;
    private static final int ICON_SLOT = 9;

    @Nullable
    private static GdynNpc shown;
    private static float fade;
    private static long lastMillis = Util.getMillis();

    private NpcStatusPanel() {}

    @SubscribeEvent
    static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CROSSHAIR, ID, NpcStatusPanel::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        long now = Util.getMillis();
        float k = UiDraw.easeFactor((now - lastMillis) / 1000.0, UiTheme.ANIMATION_SPEED);
        lastMillis = now;

        GdynNpc target = currentTarget(mc, delta.getGameTimeDeltaPartialTick(false));
        if (target != null) {
            shown = target;
        }
        fade += ((target != null ? 1.0F : 0.0F) - fade) * k;
        if (shown == null || shown.isRemoved() || fade < 0.02F) {
            if (fade < 0.02F) {
                shown = null;
            }
            return;
        }

        // 在右边，从路上移动，随着它消退而稍微滑动。
        int x = g.guiWidth() - WIDTH - MARGIN + Math.round((1.0F - fade) * 12.0F);
        int y = g.guiHeight() / 2 - HEIGHT / 2;
        draw(g, mc.font, shown, x, y, fade);
    }

    @Nullable
    private static GdynNpc currentTarget(Minecraft mc, float partialTick) {
        if (mc.player == null || mc.options.hideGui || mc.screen != null) {
            return null;
        }
        if (NpcPeek.isActive()) {
            return NpcPeek.target();
        }
        if (ControlCamera.isActive() || !NpcTargeting.hasSpyglass(mc.player)) {
            return null;
        }
        return NpcTargeting.lookedAt(mc.player, NpcTargeting.SPYGLASS_RANGE, partialTick);
    }

    private static void draw(GuiGraphics g, Font font, GdynNpc npc, int x, int y, float alpha) {
        UiDraw.raised(g, x, y, WIDTH, HEIGHT, UiTheme.WINDOW_BG, alpha);
        g.fill(x + 1, y + 1, x + 3, y + HEIGHT - 1, UiDraw.withAlpha(UiTheme.ACCENT, alpha));

        // 标题：名字左，水平右。
        int textColor = UiDraw.withAlpha(UiTheme.TEXT, alpha);
        int subtle = UiDraw.withAlpha(NpcStatDraw.COLOR_SUBTLE, alpha);
        String name = font.plainSubstrByWidth(npc.getDisplayName().getString(), WIDTH - PADDING * 2);
        g.drawString(font, name, x + PADDING, y + PADDING, textColor, false);

        int rowY = y + PADDING + HEADER + 4;
        int rowW = WIDTH - PADDING * 2;
        rowY += NpcStatDraw.rows(g, font, npc, x + PADDING, rowY, rowW, ROW, 3) * ROW;   // 生命值 + 注册的数值（最多 3 行）

        UiIcons.BACKPACK.drawShaded(g, x + PADDING, rowY + 1, alpha);
        Component backpack = Component.translatable("gui." + GdynWorld.MOD_ID + ".npc.backpack", npc.backpackUsed(), npc.backpackSize());
        g.drawString(font, backpack, x + PADDING + ICON_SLOT + 2, rowY, subtle, false);
    }

}
