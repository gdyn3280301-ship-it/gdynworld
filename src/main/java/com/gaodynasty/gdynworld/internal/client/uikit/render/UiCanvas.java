package com.gaodynasty.gdynworld.internal.client.uikit.render;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 现在往哪画：游戏画面，还是单独弹出去的系统窗口。缩放和裁剪都从这里取，
 * 原版 {@link GuiGraphics#enableScissor} 只认游戏窗口的大小，画到别的窗口会裁错地方。
 */
public final class UiCanvas {
    private record Target(float scale, int width, int height, boolean detached) {}

    private record Clip(float x0, float y0, float x1, float y1) {}

    private static @Nullable Target target;
    private static final Deque<Clip> CLIPS = new ArrayDeque<>();

    private UiCanvas() {}

    /** 接下来画到一块这么大（真实像素）的画布上，画完调 {@link #end}。 */
    public static void begin(float scale, int width, int height) {
        target = new Target(scale, width, height, true);
        CLIPS.clear();
    }

    public static void end() {
        target = null;
        CLIPS.clear();
        RenderSystem.disableScissor();
    }

    /** 正在画到单独的窗口里。 */
    public static boolean detached() {
        return target != null && target.detached;
    }

    /**
     * 自有界面用几倍缩放。原版自动缩放会放到 4 倍，窗口里装不下东西，
     * 所以按「宽至少 760、高至少 420」取最大的一档，不超过玩家设的那个。
     */
    public static float screenScale() {
        var w = Minecraft.getInstance().getWindow();
        float fit = Math.min(w.getWidth() / 760f, w.getHeight() / 420f);
        return (float) Math.min(w.getGuiScale(), Math.max(1f, (float) Math.floor(fit * 2) / 2));
    }

    /** 还是画在游戏画面上，但用自己的缩放。 */
    public static <T> T onScreen(float scale, java.util.function.Supplier<T> body) {
        var was = target;
        var w = Minecraft.getInstance().getWindow();
        target = new Target(scale, w.getWidth(), w.getHeight(), false);
        try {
            return body.get();
        } finally {
            target = was;
        }
    }

    public static float scale() {
        if (target != null) return target.scale;
        var mc = Minecraft.getInstance();
        return mc == null ? 1f : (float) mc.getWindow().getGuiScale();
    }

    private static float zoom = 1f;

    /** 画布里放大缩小的内容（节点图）用：字按放大后的大小重新画，不糊。画完改回 1。 */
    public static void zoom(float times) {
        zoom = times <= 0.6f ? 0.5f : times <= 0.85f ? 0.75f : times <= 1.2f ? 1f : times <= 1.7f ? 1.5f : times <= 2.2f ? 2f : 2.5f;
    }

    /** 字按几倍画。 */
    public static float textScale() { return scale() * zoom; }

    public static int height() {
        return target != null ? target.height : Minecraft.getInstance().getWindow().getHeight();
    }

    public static int width() {
        return target != null ? target.width : Minecraft.getInstance().getWindow().getWidth();
    }

    /** 之后只画这一块里面的，和外层的裁剪取交集。界面坐标。 */
    public static void clip(GuiGraphics g, float x0, float y0, float x1, float y1) {
        var at = g.pose().last().pose().transformPosition(new org.joml.Vector3f(x0, y0, 0f));
        var to = g.pose().last().pose().transformPosition(new org.joml.Vector3f(x1, y1, 0f));
        Clip c = new Clip(at.x, at.y, to.x, to.y), outer = CLIPS.peek();
        if (outer != null) c = new Clip(Math.max(c.x0, outer.x0), Math.max(c.y0, outer.y0), Math.min(c.x1, outer.x1), Math.min(c.y1, outer.y1));
        CLIPS.push(c);
        g.flush();
        apply(c);
    }

    public static void unclip(GuiGraphics g) {
        g.flush();
        CLIPS.poll();
        Clip c = CLIPS.peek();
        if (c == null) RenderSystem.disableScissor();
        else apply(c);
    }

    /** 这一块是不是整个在裁剪范围外，在外面就不用画。 */
    public static boolean hidden(GuiGraphics g, float x, float y, float w, float h) {
        Clip c = CLIPS.peek();
        if (c == null) return false;
        var m = g.pose().last().pose();
        float s = m.m00(), sy = m.m11(), px = x * s + m.m30(), py = y * sy + m.m31();
        return px > c.x1 || py > c.y1 || px + w * s < c.x0 || py + h * sy < c.y0;
    }

    private static void apply(Clip c) {
        float s = scale();
        int x0 = Math.round(c.x0 * s), y0 = Math.round(c.y0 * s), x1 = Math.round(c.x1 * s), y1 = Math.round(c.y1 * s);
        RenderSystem.enableScissor(Math.max(0, x0), Math.max(0, height() - y1), Math.max(0, x1 - Math.max(0, x0)), Math.max(0, y1 - y0));
    }
}
