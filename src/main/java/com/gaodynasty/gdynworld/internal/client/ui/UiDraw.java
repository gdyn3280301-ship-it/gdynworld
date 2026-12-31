package com.gaodynasty.gdynworld.internal.client.ui;

import com.gaodynasty.gdynworld.internal.client.uikit.render.PixelIcon;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;

/**
 * 画界面用的小工具：全用 1 像素的线拼，边缘清楚，不需要贴图。
 */
public final class UiDraw {
    /** 嵌套深度：已经在批量绘制里就不再开一层（GuiGraphics.drawManaged 不能嵌套）。 */
    private static int batchDepth;

    /**
     * 批量绘制：里面的 fill、文字攒在一起，结束时一次画出去。原版 GuiGraphics 在非托管模式下每个 fill 都单独提交一次，
     * 像素图标、斜面按钮这种由几十个 fill 拼成的东西一个就是几十次绘制调用。只包「一个元素」（图标、按钮、一排标记），不改元素之间的先后。
     */
    public static void batch(GuiGraphics g, Runnable draw) {
        if (batchDepth > 0) {
            draw.run();
            return;
        }
        batchDepth++;
        try {
            g.drawManaged(draw);
        } finally {
            batchDepth--;
        }
    }

    private UiDraw() {}

    /**
     * 抬起的面板：近黑的轮廓，外延四角像素(略为圆形),然后是点亮的top/left贝和荫蔽的bottom/right贝，然后是尸体。
     */
    public static void raised(GuiGraphics g, int x, int y, int w, int h, int body, float alpha) {
        bevelBox(g, x, y, w, h, body, UiTheme.BEVEL_LIGHT, UiTheme.BEVEL_DARK, alpha);
    }

    /** 凹陷井(内容区，槽):遮蔽的top/left,点亮的bottom/right,在一个无轮廓的框内。 */
    public static void sunken(GuiGraphics g, int x, int y, int w, int h, int body, float alpha) {
        g.fill(x, y, x + w, y + h, withAlpha(body, alpha));
        g.fill(x, y, x + w - 1, y + 1, withAlpha(UiTheme.WELL_DARK, alpha));
        g.fill(x, y + 1, x + 1, y + h - 1, withAlpha(UiTheme.WELL_DARK, alpha));
        g.fill(x + 1, y + h - 1, x + w, y + h, withAlpha(UiTheme.WELL_LIGHT, alpha));
        g.fill(x + w - 1, y, x + w, y + h - 1, withAlpha(UiTheme.WELL_LIGHT, alpha));
    }

    /** 沉没式槽式井 (默认暗色井). */
    public static void sunken(GuiGraphics g, int x, int y, int w, int h, float alpha) {
        sunken(g, x, y, w, h, UiTheme.SLOT, alpha);
    }

    /** 春基 3D 按钮：带有切角的轮廓。按下时会翻转贝绒。 */
    public static void button(GuiGraphics g, int x, int y, int w, int h, int body, boolean pressed) {
        if (pressed) {
            bevelBox(g, x, y, w, h, body, UiTheme.BUTTON_DARK, UiTheme.BUTTON_LIGHT, 1.0F);
        } else {
            bevelBox(g, x, y, w, h, body, UiTheme.BUTTON_LIGHT, UiTheme.BUTTON_DARK, 1.0F);
            // 右下再加一条内侧阴影线，按钮看着更厚。
            g.fill(x + 2, y + h - 3, x + w - 2, y + h - 2, withAlpha(mix(body, UiTheme.BUTTON_DARK), 1.0F));
            g.fill(x + w - 3, y + 2, x + w - 2, y + h - 3, withAlpha(mix(body, UiTheme.BUTTON_DARK), 1.0F));
        }
    }

    /**
     * {@link #button} 可见的面部中心。贝氏是不对称的(2px little top/left,3px shade bottom/right),所以面部中心不是箱形中心。按下按钮 slow 1px。
     */
    public static float faceCenter(int start, int size, boolean pressed) {
        return start + 2 + (size - 5) / 2.0F + (pressed ? 1.0F : 0.0F);
    }

    /** 绘制一个点中心的图标 (漂浮，因此 odd/even 尺寸的中心确切). */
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
        com.gaodynasty.gdynworld.internal.client.ui.UiDraw.batch(g, () -> bevelBox0(g, x, y, w, h, body, light, dark, alpha));
    }

    private static void bevelBox0(GuiGraphics g, int x, int y, int w, int h, int body, int light, int dark, float alpha) {
        if (w < 4 || h < 4) {
            g.fill(x, y, x + w, y + h, withAlpha(body, alpha));
            return;
        }
        int outline = withAlpha(UiTheme.OUTLINE, alpha);
        // 无角像素的轮廓。
        g.fill(x + 1, y, x + w - 1, y + 1, outline);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, outline);
        g.fill(x, y + 1, x + 1, y + h - 1, outline);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, outline);
        // 身体。
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, withAlpha(body, alpha));
        // 贝贝尔斯。
        g.fill(x + 1, y + 1, x + w - 2, y + 2, withAlpha(light, alpha));
        g.fill(x + 1, y + 2, x + 2, y + h - 2, withAlpha(light, alpha));
        g.fill(x + 2, y + h - 2, x + w - 1, y + h - 1, withAlpha(dark, alpha));
        g.fill(x + w - 2, y + 1, x + w - 1, y + h - 2, withAlpha(dark, alpha));
    }

    private static int mix(int a, int b) {
        return lerpColor(0.5F, a, b);
    }

    /** 填充从行填充(对于像进度栏这样的小口音)所建的圆形矩形。 */
    public static void roundedRect(GuiGraphics g, int x, int y, int w, int h, int radius, int color) {
        com.gaodynasty.gdynworld.internal.client.ui.UiDraw.batch(g, () -> roundedRect0(g, x, y, w, h, radius, color));
    }

    private static void roundedRect0(GuiGraphics g, int x, int y, int w, int h, int radius, int color) {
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

    /** 在两个 ARGB 颜色之间做线性插值。 */
    public static int lerpColor(float t, int from, int to) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        return FastColor.ARGB32.color(
                (int) Mth.lerp(t, FastColor.ARGB32.alpha(from), FastColor.ARGB32.alpha(to)),
                (int) Mth.lerp(t, FastColor.ARGB32.red(from), FastColor.ARGB32.red(to)),
                (int) Mth.lerp(t, FastColor.ARGB32.green(from), FastColor.ARGB32.green(to)),
                (int) Mth.lerp(t, FastColor.ARGB32.blue(from), FastColor.ARGB32.blue(to)));
    }

    /**
     * 将一个颜色的α乘以{@code alpha}(0.1),至少保持5/255,因此原版的字体渲染器不会将一个近零的α当作"opaque"。
     */
    public static int withAlpha(int color, float alpha) {
        int a = (int) ((color >>> 24) * Mth.clamp(alpha, 0.0F, 1.0F));
        return (Math.max(a, 5) << 24) | (color & 0x00FFFFFF);
    }

    /** 测量当前姿势，这样一个单位 =一个真实的屏幕像素 (为清晰的，规模独立的细节). */
    public static void scaleToScreenPixels(GuiGraphics g) {
        float s = (float) (1.0 / Minecraft.getInstance().getWindow().getGuiScale());
        g.pose().scale(s, s, 1.0F);
    }

    /** 根据经过的秒数计算与帧率无关的缓动系数。 */
    public static float easeFactor(double seconds, double speed) {
        return (float) (1.0 - Math.exp(-speed * seconds));
    }
}
