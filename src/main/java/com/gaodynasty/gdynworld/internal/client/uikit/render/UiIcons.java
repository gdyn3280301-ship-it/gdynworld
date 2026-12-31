package com.gaodynasty.gdynworld.internal.client.uikit.render;

import net.minecraft.client.gui.GuiGraphics;

/** 单色图标，用平滑的线画，放多大都不起锯齿。画在 16×16 的格子里。 */
public final class UiIcons {
    private UiIcons() {}

    public static void draw(GuiGraphics g, String name, float x, float y, float size, int argb) {
        if (name == null || name.isEmpty() || (argb >>> 24) == 0) return;
        if (name.startsWith("lordera:")) {
            PixelIcon icon = PixelIcons.BY_ID.get(name);
            if (icon != null) {
                float scale = size / Math.max(icon.width(), icon.height());
                var pose = g.pose();
                pose.pushPose();
                try {
                    pose.translate(x + (size - icon.width() * scale) * .5f, y + (size - icon.height() * scale) * .5f, 0);
                    pose.scale(scale, scale, 1);
                    icon.drawTinted(g, 0, 0, argb);
                } finally {
                    pose.popPose();
                }
                return;
            }
        }
        float s = size / 16f, w = 1.4f * s;
        var p = UiStroke.begin(g);
        switch (name) {
            case "close" -> { line(p, w, argb, x, y, s, 4.5f, 4.5f, 11.5f, 11.5f); line(p, w, argb, x, y, s, 11.5f, 4.5f, 4.5f, 11.5f); }
            case "check" -> line(p, w * 1.15f, argb, x, y, s, 3.8f, 8.4f, 6.8f, 11.2f, 12.2f, 5f);
            case "chevron_down" -> line(p, w, argb, x, y, s, 4.8f, 6.5f, 8, 9.7f, 11.2f, 6.5f);
            case "chevron_up" -> line(p, w, argb, x, y, s, 4.8f, 9.5f, 8, 6.3f, 11.2f, 9.5f);
            case "chevron_right" -> line(p, w, argb, x, y, s, 6.5f, 4.8f, 9.7f, 8, 6.5f, 11.2f);
            case "chevron_left" -> line(p, w, argb, x, y, s, 9.5f, 4.8f, 6.3f, 8, 9.5f, 11.2f);
            case "plus" -> { line(p, w, argb, x, y, s, 8, 4, 8, 12); line(p, w, argb, x, y, s, 4, 8, 12, 8); }
            case "save" -> { line(p, w, argb, x, y, s, 8, 3.2f, 8, 9.6f); line(p, w, argb, x, y, s, 5.2f, 7, 8, 9.8f, 10.8f, 7); line(p, w, argb, x, y, s, 3.4f, 10, 3.4f, 12.8f, 12.6f, 12.8f, 12.6f, 10); }
            case "trash" -> { line(p, w, argb, x, y, s, 3.4f, 4.8f, 12.6f, 4.8f); line(p, w, argb, x, y, s, 6.2f, 4.6f, 6.2f, 3, 9.8f, 3, 9.8f, 4.6f); line(p, w, argb, x, y, s, 4.6f, 5, 5.2f, 13, 10.8f, 13, 11.4f, 5); }
            case "minus" -> line(p, w, argb, x, y, s, 4, 8, 12, 8);
            case "search" -> { p.ring(x + 7 * s, y + 7 * s, 3.6f * s, w, argb); line(p, w, argb, x, y, s, 9.8f, 9.8f, 12.6f, 12.6f); }
            case "info" -> { p.ring(x + 8 * s, y + 8 * s, 5.6f * s, w, argb); line(p, w, argb, x, y, s, 8, 7.6f, 8, 11); p.dot(x + 8 * s, y + 5.2f * s, 0.9f * s, argb); }
            case "warn" -> { line(p, w, argb, x, y, s, 8, 2.8f, 13.6f, 12.8f, 2.4f, 12.8f, 8, 2.8f); line(p, w, argb, x, y, s, 8, 6.4f, 8, 9); p.dot(x + 8 * s, y + 11 * s, 0.8f * s, argb); }
            case "error" -> { p.ring(x + 8 * s, y + 8 * s, 5.6f * s, w, argb); line(p, w, argb, x, y, s, 8, 5, 8, 8.6f); p.dot(x + 8 * s, y + 10.9f * s, 0.9f * s, argb); }
            case "play" -> line(p, w, argb, x, y, s, 5.6f, 4, 12, 8, 5.6f, 12, 5.6f, 4);
            case "pause" -> { line(p, w * 1.5f, argb, x, y, s, 6, 4.4f, 6, 11.6f); line(p, w * 1.5f, argb, x, y, s, 10, 4.4f, 10, 11.6f); }
            case "folder" -> line(p, w * 0.85f, argb, x, y, s, 2.6f, 12.2f, 2.6f, 4, 6.4f, 4, 7.8f, 5.8f, 13.4f, 5.8f, 13.4f, 12.2f, 2.6f, 12.2f);
            case "file" -> { line(p, w * 0.85f, argb, x, y, s, 4, 2.6f, 9, 2.6f, 12, 5.6f, 12, 13.4f, 4, 13.4f, 4, 2.6f); line(p, w * 0.85f, argb, x, y, s, 9, 2.6f, 9, 5.6f, 12, 5.6f); }
            case "expand" -> { line(p, w, argb, x, y, s, 9.4f, 3.6f, 12.4f, 3.6f, 12.4f, 6.6f); line(p, w, argb, x, y, s, 6.6f, 12.4f, 3.6f, 12.4f, 3.6f, 9.4f); }
            case "collapse" -> { line(p, w, argb, x, y, s, 12.4f, 6.6f, 9.4f, 6.6f, 9.4f, 3.6f); line(p, w, argb, x, y, s, 3.6f, 9.4f, 6.6f, 9.4f, 6.6f, 12.4f); }
            case "window" -> { line(p, w * 0.9f, argb, x, y, s, 8, 3.6f, 3.6f, 3.6f, 3.6f, 12.4f, 12.4f, 12.4f, 12.4f, 8); line(p, w * 0.9f, argb, x, y, s, 10, 3.6f, 12.4f, 3.6f, 12.4f, 6); line(p, w * 0.9f, argb, x, y, s, 7.6f, 8.4f, 12.4f, 3.6f); }
            case "lock", "unlock" -> {
                line(p, w, argb, x, y, s, 4, 7.4f, 12, 7.4f, 12, 13, 4, 13, 4, 7.4f);
                if (name.equals("lock")) line(p, w, argb, x, y, s, 5.6f, 7.4f, 5.6f, 5.2f, 6.6f, 3.6f, 8, 3, 9.4f, 3.6f, 10.4f, 5.2f, 10.4f, 7.4f);
                else line(p, w, argb, x, y, s, 5.6f, 7.4f, 5.6f, 4.4f, 6.6f, 2.8f, 8, 2.2f, 9.4f, 2.8f, 10.2f, 4f);
            }
            case "dropper" -> {
                line(p, w, argb, x, y, s, 8.6f, 5.4f, 3.6f, 10.4f, 3, 13, 5.6f, 12.4f, 10.6f, 7.4f);
                line(p, w * 1.6f, argb, x, y, s, 9.8f, 6.2f, 12, 4);
                line(p, w, argb, x, y, s, 7.6f, 4.4f, 11.6f, 8.4f);
            }
            case "eye", "eye_off" -> {
                line(p, w, argb, x, y, s, 2.4f, 8, 5, 5.2f, 8, 4.2f, 11, 5.2f, 13.6f, 8, 11, 10.8f, 8, 11.8f, 5, 10.8f, 2.4f, 8);
                p.dot(x + 8 * s, y + 8 * s, 1.7f * s, argb);
                if (name.equals("eye_off")) line(p, w, argb, x, y, s, 3.4f, 13, 12.6f, 3);
            }
            case "undo" -> line(p, w, argb, x, y, s, 6.4f, 3.4f, 3.4f, 6.2f, 6.4f, 9, 3.4f, 6.2f, 10, 6.2f, 12.4f, 8.4f, 10, 11.6f, 6.6f, 11.6f);
            case "redo" -> line(p, w, argb, x, y, s, 9.6f, 3.4f, 12.6f, 6.2f, 9.6f, 9, 12.6f, 6.2f, 6, 6.2f, 3.6f, 8.4f, 6, 11.6f, 9.4f, 11.6f);
            case "more" -> { for (int i = 0; i < 3; i++) p.dot(x + (4 + i * 4) * s, y + 8 * s, 1.1f * s, argb); }
            default -> p.dot(x + 8 * s, y + 8 * s, 2.4f * s, argb);
        }
        p.draw();
    }

    private static void line(UiStroke p, float w, int c, float x, float y, float s, float... at) {
        for (int i = 0; i < at.length; i += 2) {
            at[i] = x + at[i] * s;
            at[i + 1] = y + at[i + 1] * s;
        }
        p.line(w, c, at);
    }
}
