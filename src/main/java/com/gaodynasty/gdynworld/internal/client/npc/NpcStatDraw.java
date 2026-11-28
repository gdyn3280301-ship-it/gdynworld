package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.internal.client.ui.PixelIcon;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/** Shared pieces for drawing NPC stats, so every panel shows them the same way. */
public final class NpcStatDraw {
    public static final int COLOR_HEALTH = 0xFFFF453A;
    public static final int COLOR_HUNGER = 0xFFFF9F0A;
    public static final int COLOR_MORALE = 0xFF0A84FF;
    public static final int COLOR_MANA = 0xFFB07CFF;
    public static final int COLOR_SUBTLE = 0xFF8E8E93;
    private static final int TRACK = 0x33FFFFFF;
    private static final int ICON_SLOT = 9;

    private NpcStatDraw() {}

    /** One row: icon, rounded bar, "value/max" text. {@code width} is the whole row. */
    public static void row(GuiGraphics g, Font font, PixelIcon icon, int x, int y, int width,
                           float value, float max, int color, float alpha) {
        icon.drawShaded(g, x, y + 1, alpha);
        // Reserve room for the widest possible value ("max/max") so text never overlaps the bar.
        String widest = Mth.ceil(max) + "/" + Mth.ceil(max);
        int barX = x + ICON_SLOT + 2;
        int barW = Math.max(4, width - ICON_SLOT - 2 - font.width(widest) - 4);
        bar(g, barX, y + 3, barW, 3, value / Math.max(max, 0.001F), color, alpha);
        String text = Mth.ceil(value) + "/" + Mth.ceil(max);
        g.drawString(font, text, x + width - font.width(text), y, UiDraw.withAlpha(COLOR_SUBTLE, alpha), false);
    }

    /** Rounded progress bar with a faint track. */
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
