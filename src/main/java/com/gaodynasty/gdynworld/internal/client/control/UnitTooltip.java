package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.ResidentInfo;
import com.gaodynasty.gdynworld.internal.client.npc.NpcStatDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcons;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.faction.PlayerInfoSync;
import com.gaodynasty.gdynworld.internal.network.FailPayload;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * 鼠标在单位上停一会儿（0.5 秒），光标旁显示它的简单信息（不带头像）：名字、等级、血、饥饿、士气、法力、在干什么、最近一次失败。
 * 控制界面里的 NPC / 玩家，和建筑窗口里的住户头像都用这个。
 */
public final class UnitTooltip {
    private static final long DELAY = 500;
    private static final int W = 128;

    /** 现在指着的东西（实体 ID，或者「建筑 UUID#住户序号」）和开始指着的时间。 */
    private static String hovered = "";
    private static long since;

    private UnitTooltip() {}

    /** 上一帧数值面板画了多高。 */
    private static int lastStatsH = 18;

    /** 每帧调用：指着什么。返回是否已经停够久（该显示了）。 */
    static boolean hover(String key) {
        long now = Util.getMillis();
        if (!key.equals(hovered)) {
            hovered = key;
            since = now;
        }
        return !key.isEmpty() && now - since >= DELAY;
    }

    static void npc(GuiGraphics g, Font font, GdynNpc npc, int mouseX, int mouseY, int screenW, int screenH) {
        boolean failed = !npc.lastFailure().isEmpty();
        int statsH = lastStatsH;   // 数值行是脚本面板 lordera:unit_stats，高度用上一帧画出来的
        int h = 14 + statsH + 12 + (failed ? 10 : 0) + 4;
        int[] at = place(mouseX, mouseY, h, screenW, screenH);
        int x = at[0], y = at[1];
        begin(g, x, y, h, npc.faction());
        g.drawString(font, font.plainSubstrByWidth(npc.getName().getString(), W - 40), x + 6, y + 4, UiTheme.TEXT, false);
        int row = y + 15;
        int drawn = com.gaodynasty.gdynworld.internal.client.ui.PanelDraw.draw(g, font, "lordera:unit_stats",
                com.gaodynasty.gdynworld.api.script.ViewTarget.of(npc), x + 5, row, W - 10, mouseX, mouseY);
        lastStatsH = Math.max(0, drawn);
        Component action = CommandPanel.actionLine(npc);
        g.drawString(font, font.plainSubstrByWidth(action.getString(), W - 10), x + 5, row + statsH + 2, UiTheme.TEXT_SUBTLE, false);
        if (failed) {
            Component fail = Component.translatable("gui." + GdynWorld.MOD_ID + ".tooltip.last_fail", FailPayload.text(npc.lastFailure()));
            g.drawString(font, font.plainSubstrByWidth(fail.getString(), W - 10), x + 5, row + statsH + 12, 0xFFFF6A5F, false);
        }
        g.pose().popPose();
    }

    static void player(GuiGraphics g, Font font, Player p, int mouseX, int mouseY, int screenW, int screenH) {
        int h = 14 + 10 + 8 + 4;
        int[] at = place(mouseX, mouseY, h, screenW, screenH);
        int x = at[0], y = at[1];
        var faction = PlayerInfoSync.factionOf(p.getUUID());
        begin(g, x, y, h, faction);
        g.drawString(font, p.getName(), x + 6, y + 4, UiTheme.TEXT, false);
        if (PlayerInfoSync.isOp(p.getUUID())) {
            String op = Component.translatable("gui." + GdynWorld.MOD_ID + ".player.op").getString();
            g.drawString(font, op, x + W - 5 - font.width(op), y + 4, 0xFFFFD60A, false);
        }
        Component f = faction != null ? Factions.name(faction) : Component.translatable("gui." + GdynWorld.MOD_ID + ".player.no_faction");
        g.drawString(font, f, x + 5, y + 15, faction != null ? 0xFF000000 | Factions.rgb(faction) : UiTheme.TEXT_SUBTLE, false);
        NpcStatDraw.row(g, font, PixelIcons.HEART, x + 5, y + 26, W - 10, p.getHealth(), p.getMaxHealth(), NpcStatDraw.COLOR_HEALTH, 1.0F);
        g.pose().popPose();
    }

    /** 住在建筑里的（数据状态，不是实体）：从建筑同步来的住户信息。 */
    static void resident(GuiGraphics g, Font font, ResidentInfo r, int mouseX, int mouseY, int screenW, int screenH) {
        int h = 14 + 4 * 7 + 12 + 4;
        int[] at = place(mouseX, mouseY, h, screenW, screenH);
        int x = at[0], y = at[1];
        begin(g, x, y, h, r.faction() >= 0 ? net.minecraft.world.item.DyeColor.byId(r.faction()) : null);
        g.drawString(font, font.plainSubstrByWidth(r.name(), W - 40), x + 6, y + 4, UiTheme.TEXT, false);
        int row = y + 15;
        NpcStatDraw.row(g, font, PixelIcons.HEART, x + 5, row, W - 10, r.health(), r.maxHealth(), NpcStatDraw.COLOR_HEALTH, 1.0F);
        int shown = 1;
        for (var d : com.gaodynasty.gdynworld.internal.npc.data.NpcDataSync.shownDefs()) {
            for (int i = 0; i < r.columns().length && shown < 6; i++) {
                if (r.columns()[i] == d.index()) {
                    NpcStatDraw.row(g, font, NpcStatDraw.icon(d.icon()), x + 5, row + shown * 7, W - 10, r.values()[i], d.max(), d.color(), 1.0F);
                    shown++;
                }
            }
        }
        g.drawString(font, Component.translatable("gui." + GdynWorld.MOD_ID + ".tooltip.resident"), x + 5, row + shown * 7 + 2, UiTheme.TEXT_SUBTLE, false);
        g.pose().popPose();
    }

    private static int[] place(int mouseX, int mouseY, int h, int screenW, int screenH) {
        int x = mouseX + 14, y = mouseY + 12;
        if (x + W > screenW - 2) {
            x = mouseX - 14 - W;
        }
        if (y + h > screenH - 2) {
            y = screenH - 2 - h;
        }
        return new int[] {x, y};
    }

    private static void begin(GuiGraphics g, int x, int y, int h, @Nullable net.minecraft.world.item.DyeColor faction) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 430);
        UiDraw.raised(g, x, y, W, h, UiTheme.BODY, 0.96F);
        g.fill(x + 1, y + 1, x + 3, y + h - 1, faction != null ? 0xFF000000 | Factions.rgb(faction) : 0xFF8E8E93);
    }
}
