package com.gaodynasty.gdynworld.internal.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;

/**
 * Drawing helpers shared by all GdynWorld UI, LDLib2 style: everything is built from 1px
 * lines, so it stays pixel-crisp and needs no textures.
 */
public final class UiDraw {
    private UiDraw() {}

    /**
     * Raised panel: near-black outline with the four corner pixels left out (slightly rounded),
     * then a lit top/left bevel and a shaded bottom/right bevel, then the body.
     */
    public static void raised(GuiGraphics g, int x, int y, int w, int h, int body, float alpha) {
        bevelBox(g, x, y, w, h, body, UiTheme.BEVEL_LIGHT, UiTheme.BEVEL_DARK, alpha);
    }

    /** Sunken well (content areas, slots): shaded top/left, lit bottom/right, inside an outline-free frame. */
    public static void sunken(GuiGraphics g, int x, int y, int w, int h, int body, float alpha) {
        g.fill(x, y, x + w, y + h, withAlpha(body, alpha));
        g.fill(x, y, x + w - 1, y + 1, withAlpha(UiTheme.WELL_DARK, alpha));
        g.fill(x, y + 1, x + 1, y + h - 1, withAlpha(UiTheme.WELL_DARK, alpha));
        g.fill(x + 1, y + h - 1, x + w, y + h, withAlpha(UiTheme.WELL_LIGHT, alpha));
        g.fill(x + w - 1, y, x + w, y + h - 1, withAlpha(UiTheme.WELL_LIGHT, alpha));
    }

    /** Sunken slot-style well (the default dark well color). */
    public static void sunken(GuiGraphics g, int x, int y, int w, int h, float alpha) {
        sunken(g, x, y, w, h, UiTheme.SLOT, alpha);
    }

    /** Chunky 3D button: outline with cut corners; bevels flip when pressed. */
    public static void button(GuiGraphics g, int x, int y, int w, int h, int body, boolean pressed) {
        if (pressed) {
            bevelBox(g, x, y, w, h, body, UiTheme.BUTTON_DARK, UiTheme.BUTTON_LIGHT, 1.0F);
        } else {
            bevelBox(g, x, y, w, h, body, UiTheme.BUTTON_LIGHT, UiTheme.BUTTON_DARK, 1.0F);
            // A second, inner shade line on the bottom/right gives the chunky depth LDLib2 buttons have.
            g.fill(x + 2, y + h - 3, x + w - 2, y + h - 2, withAlpha(mix(body, UiTheme.BUTTON_DARK), 1.0F));
            g.fill(x + w - 3, y + 2, x + w - 2, y + h - 3, withAlpha(mix(body, UiTheme.BUTTON_DARK), 1.0F));
        }
    }

    /**
     * Centre of a {@link #button}'s visible face. The bevel is asymmetric (2px lit top/left,
     * 3px shade bottom/right), so the face centre is not the box centre. Pressed buttons sink 1px.
     */
    public static float faceCenter(int start, int size, boolean pressed) {
        return start + 2 + (size - 5) / 2.0F + (pressed ? 1.0F : 0.0F);
    }

    /** Draws an icon centred on a point (float, so odd/even sizes centre exactly). */
    public static void iconCentered(GuiGraphics g, PixelIcon icon, float cx, float cy, int tint) {
        g.pose().pushPose();
        g.pose().translate(cx - icon.width() / 2.0F, cy - icon.height() / 2.0F, 0.0F);
        if (tint != 0) {
            icon.drawTinted(g, 0, 0, tint);
        } else {
            icon.draw(g, 0, 0);
        }
        g.pose().popPose();
    }

    private static void bevelBox(GuiGraphics g, int x, int y, int w, int h, int body, int light, int dark, float alpha) {
        if (w < 4 || h < 4) {
            g.fill(x, y, x + w, y + h, withAlpha(body, alpha));
            return;
        }
        int outline = withAlpha(UiTheme.OUTLINE, alpha);
        // Outline without corner pixels.
        g.fill(x + 1, y, x + w - 1, y + 1, outline);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, outline);
        g.fill(x, y + 1, x + 1, y + h - 1, outline);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, outline);
        // Body.
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, withAlpha(body, alpha));
        // Bevels.
        g.fill(x + 1, y + 1, x + w - 2, y + 2, withAlpha(light, alpha));
        g.fill(x + 1, y + 2, x + 2, y + h - 2, withAlpha(light, alpha));
        g.fill(x + 2, y + h - 2, x + w - 1, y + h - 1, withAlpha(dark, alpha));
        g.fill(x + w - 2, y + 1, x + w - 1, y + h - 2, withAlpha(dark, alpha));
    }

    private static int mix(int a, int b) {
        return lerpColor(0.5F, a, b);
    }

    /** Filled rounded rectangle built from row fills (for small accents like progress bars). */
    public static void roundedRect(GuiGraphics g, int x, int y, int w, int h, int radius, int color) {
        int r = Math.min(radius, Math.min(w, h) / 2);
        if (r <= 0) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        g.fill(x, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt(r * r - dy * dy));
            g.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
            g.fill(x + inset, y + h - i - 1, x + w - inset, y + h - i, color);
        }
    }

    /** Linear blend between two ARGB colors. */
    public static int lerpColor(float t, int from, int to) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        return FastColor.ARGB32.color(
                (int) Mth.lerp(t, FastColor.ARGB32.alpha(from), FastColor.ARGB32.alpha(to)),
                (int) Mth.lerp(t, FastColor.ARGB32.red(from), FastColor.ARGB32.red(to)),
                (int) Mth.lerp(t, FastColor.ARGB32.green(from), FastColor.ARGB32.green(to)),
                (int) Mth.lerp(t, FastColor.ARGB32.blue(from), FastColor.ARGB32.blue(to)));
    }

    /**
     * Multiplies a color's alpha by {@code alpha} (0..1). Keeps at least 5/255 so vanilla's font
     * renderer doesn't treat a near-zero alpha as "opaque".
     */
    public static int withAlpha(int color, float alpha) {
        int a = (int) ((color >>> 24) * Mth.clamp(alpha, 0.0F, 1.0F));
        return (Math.max(a, 5) << 24) | (color & 0x00FFFFFF);
    }

    /** Scales the current pose so one unit = one real screen pixel (for crisp, scale-independent details). */
    public static void scaleToScreenPixels(GuiGraphics g) {
        float s = (float) (1.0 / Minecraft.getInstance().getWindow().getGuiScale());
        g.pose().scale(s, s, 1.0F);
    }

    /** Frame-rate independent easing factor for the given elapsed seconds. */
    public static float easeFactor(double seconds, double speed) {
        return (float) (1.0 - Math.exp(-speed * seconds));
    }
}
