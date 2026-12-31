package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcon;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/** 用于绘图 NPC 统计的共享块，所以每个面板都以同样的方式显示它们。 */
public final class NpcStatDraw {
    public static final int COLOR_HEALTH = 0xFFFF453A;
    public static final int COLOR_HUNGER = 0xFFFF9F0A;
    public static final int COLOR_MORALE = 0xFF0A84FF;
    public static final int COLOR_MANA = 0xFFB07CFF;
    public static final int COLOR_SUBTLE = 0xFF8E8E93;
    private static final int TRACK = 0x33FFFFFF;
    private static final int ICON_SLOT = 9;

    private NpcStatDraw() {}

    /** 图标名 → 图标（数据列的显示说明里写的名字）。 */
    public static PixelIcon icon(String name) {
        return switch (name) {
            case "heart" -> com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcons.HEART;
            case "food" -> com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcons.FOOD;
            case "morale" -> com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcons.MORALE;
            default -> com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcons.MANA;
        };
    }

    /**
     * NPC 的所有数值条：生命值，加上规则脚本注册并声明了显示的列（饱食度、士气、法力……都来自附属）。
     * 每行间隔 {@code step}，最多 {@code maxRows} 行。返回画了几行。
     */
    public static int rows(GuiGraphics g, Font font, GdynNpc npc, int x, int y, int width, int step, int maxRows) {
        row(g, font, com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcons.HEART, x, y, width, npc.getHealth(), npc.getMaxHealth(), COLOR_HEALTH, 1.0F);
        int n = 1;
        for (var d : com.gaodynasty.gdynworld.internal.npc.data.NpcDataSync.shownDefs()) {
            if (n >= maxRows) {
                break;
            }
            float v = com.gaodynasty.gdynworld.internal.npc.data.NpcDataSync.value(npc.getId(), d.index());
            row(g, font, icon(d.icon()), x, y + n * step, width, v, d.max(), d.color(), 1.0F);
            n++;
        }
        return n;
    }

    /** 一行：图标，圆条，文本"value/max".{@code width}是整个行。 */
    public static void row(GuiGraphics g, Font font, PixelIcon icon, int x, int y, int width,
                           float value, float max, int color, float alpha) {
        com.gaodynasty.gdynworld.internal.client.ui.UiDraw.batch(g, () -> row0(g, font, icon, x, y, width, value, max, color, alpha));
    }

    private static void row0(GuiGraphics g, Font font, PixelIcon icon, int x, int y, int width,
                           float value, float max, int color, float alpha) {
        icon.drawShaded(g, x, y + 1, alpha);
        // 储备最大值 ("max/max") 的空间，使文本永远不会重叠条。
        String widest = Mth.ceil(max) + "/" + Mth.ceil(max);
        int barX = x + ICON_SLOT + 2;
        int barW = Math.max(4, width - ICON_SLOT - 2 - font.width(widest) - 4);
        bar(g, barX, y + 3, barW, 3, value / Math.max(max, 0.001F), color, alpha);
        String text = Mth.ceil(value) + "/" + Mth.ceil(max);
        g.drawString(font, text, x + width - font.width(text), y, UiDraw.withAlpha(COLOR_SUBTLE, alpha), false);
    }

    /** 同上，右边的数字固定留 {@code reserve} 像素（几行的条对齐，不随各自的最大值变宽变窄）。 */
    public static void rowAligned(GuiGraphics g, Font font, PixelIcon icon, int x, int y, int width,
                                  float value, float max, int color, int reserve) {
        com.gaodynasty.gdynworld.internal.client.ui.UiDraw.batch(g, () -> {
            icon.drawShaded(g, x, y + 1, 1.0F);
            int barX = x + ICON_SLOT + 2;
            int barW = Math.max(4, width - ICON_SLOT - 2 - reserve - 4);
            bar(g, barX, y + 3, barW, 3, value / Math.max(max, 0.001F), color, 1.0F);
            String text = Mth.ceil(value) + "/" + Mth.ceil(max);
            g.drawString(font, text, x + width - font.width(text), y, COLOR_SUBTLE, false);
        });
    }

    /** 圆形进度栏，带微弱的轨道。 */
    public static void bar(GuiGraphics g, int x, int y, int w, int h, float ratio, int color, float alpha) {
        UiDraw.roundedRect(g, x, y, w, h, 1, UiDraw.withAlpha(TRACK, alpha));
        int fill = Math.round(w * Mth.clamp(ratio, 0.0F, 1.0F));
        if (fill > 0) {
            UiDraw.roundedRect(g, x, y, fill, h, 1, UiDraw.withAlpha(color, alpha));
        }
    }

    public static float healthRatio(GdynNpc npc) {
        return npc.getHealth() / Math.max(npc.getMaxHealth(), 0.001F);
    }
}
