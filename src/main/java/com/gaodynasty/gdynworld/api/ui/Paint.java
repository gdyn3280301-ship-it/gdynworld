package com.gaodynasty.gdynworld.api.ui;

import com.gaodynasty.gdynworld.api.render.InlineText;
import com.gaodynasty.gdynworld.api.render.InlineView;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiBoxShader;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiCanvas;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiIcons;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiStroke;
import com.gaodynasty.gdynworld.internal.client.uikit.text.Labels;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.IntUnaryOperator;

/**
 * 自己画控件用的画笔，见 {@link Build#canvas}。坐标从控件左上角算起，单位是界面像素，颜色是 ARGB。
 * 线、圆、弧连着画会攒成一批一起提交。
 */
public final class Paint {
    /** 控件多大。 */
    public final float w, h;
    /** 鼠标在哪，不在控件上是 NaN。 */
    public final float mx, my;
    /** 一直往前走的秒数，做动画用。 */
    public final float seconds;
    public final boolean pressed, focused;
    public final Theme theme;
    private final GuiGraphics g;
    private final float opacity;
    private @Nullable UiStroke lines;
    private String tip = "";

    /** 引擎建的。 */
    public Paint(GuiGraphics g, Theme theme, float w, float h, float mx, float my, float seconds, float opacity, boolean pressed, boolean focused) {
        this.g = g;
        this.theme = theme;
        this.w = w;
        this.h = h;
        this.mx = mx;
        this.my = my;
        this.seconds = seconds;
        this.opacity = opacity;
        this.pressed = pressed;
        this.focused = focused;
    }

    /** 主题里的颜色，例如 {@code "--accent"}。 */
    public int color(String name) { return theme.color(name, 0xFFFFFFFF); }
    public int text() { return color("--text"); }
    public int muted() { return color("--text-muted"); }
    public int accent() { return color("--accent"); }

    public static int fade(int argb, float times) { return Math.round((argb >>> 24) * Math.clamp(times, 0f, 1f)) << 24 | argb & 0xFFFFFF; }

    public static int mix(int a, int b, float t) {
        int out = 0;
        for (int s = 0; s < 32; s += 8) out |= Math.round((a >>> s & 255) + ((b >>> s & 255) - (a >>> s & 255)) * Math.clamp(t, 0f, 1f)) << s;
        return out;
    }

    public boolean over(float x, float y, float w, float h) { return mx >= x && mx < x + w && my >= y && my < y + h; }

    private int c(int argb) { return fade(argb, opacity); }

    private UiStroke lines() { return lines == null ? lines = UiStroke.begin(g) : lines; }

    /** 攒着的线先画掉，后面画的才盖在上面。 */
    public void flush() {
        if (lines != null) lines.draw();
        lines = null;
    }

    public Paint box(float x, float y, float w, float h, float radius, int fill) { return box(x, y, w, h, new Style().background(fill).radius(radius)); }

    public Paint frame(float x, float y, float w, float h, float radius, float width, int line) { return box(x, y, w, h, new Style().border(width, line).radius(radius)); }

    public Paint box(float x, float y, float w, float h, Style style) {
        flush();
        if (w > 0 && h > 0) UiBoxShader.drawBox(g, x, y, w, h, style, opacity);
        return this;
    }

    /** 折线，{@code xy} 是 x0 y0 x1 y1…。 */
    public Paint line(float width, int argb, float... xy) {
        lines().line(width, c(argb), xy);
        return this;
    }

    public Paint dot(float x, float y, float radius, int argb) {
        lines().dot(x, y, radius, c(argb));
        return this;
    }

    public Paint ring(float x, float y, float radius, float width, int argb) { return arc(x, y, radius, width, 0, 360, i -> argb); }

    /** 角度从正上方起，顺时针。 */
    public Paint arc(float x, float y, float radius, float width, float from, float to, int argb) { return arc(x, y, radius, width, from, to, i -> argb); }

    /** {@code argb} 按角度给颜色。 */
    public Paint arc(float x, float y, float radius, float width, float from, float to, IntUnaryOperator argb) {
        lines().arc(x, y, radius, width, from, to, a -> c(argb.applyAsInt(a)));
        return this;
    }

    /** 实心多边形，要是凸的。 */
    public Paint shape(int argb, float... xy) {
        for (int i = 2; i + 3 < xy.length; i += 2) triangle(xy[0], xy[1], argb, xy[i], xy[i + 1], argb, xy[i + 2], xy[i + 3], argb);
        return this;
    }

    public Paint triangle(float ax, float ay, int a, float bx, float by, int b, float cx, float cy, int c) {
        lines().tri(ax, ay, c(a), bx, by, c(b), cx, cy, c(c));
        return this;
    }

    /** 四个角各一种颜色的矩形：左上、右上、左下、右下。 */
    public Paint shade(float x, float y, float w, float h, int lt, int rt, int lb, int rb) {
        return triangle(x, y, lt, x, y + h, lb, x + w, y + h, rb).triangle(x, y, lt, x + w, y + h, rb, x + w, y, rt);
    }

    /** 透明颜色底下的灰白格子。 */
    public Paint checker(float x, float y, float w, float h, float cell) {
        shape(0xFF9A9EA8, x, y, x, y + h, x + w, y + h, x + w, y);
        for (int i = 0; i * cell < w; i++) for (int j = i & 1; j * cell < h; j += 2) {
            float x0 = x + i * cell, y0 = y + j * cell, x1 = Math.min(x + w, x0 + cell), y1 = Math.min(y + h, y0 + cell);
            shape(0xFFDADCE2, x0, y0, x0, y1, x1, y1, x1, y0);
        }
        return this;
    }

    /** 一行字，放不下用省略号。里面的内联标记照样解析，不要就用 {@link #plain}。返回画了多宽。 */
    public float text(String s, float x, float y, float room, int size, int argb) {
        flush();
        var l = Labels.line(s, size, Math.max(1, room));
        InlineView.draw(l, g, x, y, c(argb));
        return l.width();
    }

    /** 以 {@code x} 为中心。 */
    public void centered(String s, float x, float y, float room, int size, int argb) {
        float width = Math.min(room, Labels.width(s, size));
        text(s, x - width / 2, y, room, size, argb);
    }

    public static float width(String s, int size) { return Labels.width(s, size); }
    public static String plain(String s) { return InlineText.escape(s); }

    public Paint icon(String name, float x, float y, float size, int argb) {
        flush();
        UiIcons.draw(g, name, x, y, size, c(argb));
        return this;
    }

    /** 贴图的一块，{@code u0..v1} 从 0 到 1。 */
    public Paint image(ResourceLocation id, float x, float y, float w, float h, float u0, float v0, float u1, float v1) {
        flush();
        g.flush();
        var m = g.pose().last().pose();
        RenderSystem.setShaderTexture(0, id);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(1f, 1f, 1f, opacity);
        RenderSystem.enableBlend();
        var b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        b.addVertex(m, x, y, 0).setUv(u0, v0);
        b.addVertex(m, x, y + h, 0).setUv(u0, v1);
        b.addVertex(m, x + w, y + h, 0).setUv(u1, v1);
        b.addVertex(m, x + w, y, 0).setUv(u1, v0);
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        return this;
    }

    /** 只在这一块里画。 */
    public void clip(float x, float y, float w, float h, Runnable inside) {
        flush();
        g.flush();
        UiCanvas.clip(g, x, y, x + w, y + h);
        inside.run();
        flush();
        g.flush();
        UiCanvas.unclip(g);
    }

    /** 这一帧鼠标停着时显示的提示。 */
    public void tip(String text) { tip = text; }
    public String tip() { return tip; }

    /** 要用原版画法时拿它。 */
    public GuiGraphics gui() {
        flush();
        g.flush();
        return g;
    }
}
