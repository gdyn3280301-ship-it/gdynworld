package com.gaodynasty.gdynworld.api.script.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 头顶 HUD 的画法工具（在 {@code renderHud} 里用）：世界坐标投到屏幕、按距离淡出缩放、圆角底、条、居中文字。
 * <pre>{@code
 * HudDraw.Anchor a = HudDraw.above(npc, partial, 0.6, 32);   // 头顶上方 0.6 格，32 格外不画
 * if (a != null) {
 *     HudDraw.bar(g, a.x() - 15, a.y(), 30, 2, frac, 0xFF34C759, a.alpha());
 *     HudDraw.text(g, Component.literal("hi"), a.x(), a.y() - 10, 0xFFFFFF, a.alpha(), a.scale());
 * }
 * }</pre>
 */
public final class HudDraw {
    private HudDraw() {}

    /** 屏幕上的一个锚点：位置（GUI 坐标）、离镜头多远、按距离算好的透明度（0～1）和缩放。 */
    public record Anchor(float x, float y, double distance, float alpha, float scale) {}

    /** 世界坐标投到屏幕；在镜头后面或超过 {@code range} 格返回 null。离得越近越大（0.6～1.2），最后 25% 的距离淡出。 */
    @Nullable
    public static Anchor at(Vec3 world, double range) {
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double d = world.distanceTo(cam);
        if (d > range) {
            return null;
        }
        double[] s = ClientView.toScreen(world);
        if (s == null) {
            return null;
        }
        float alpha = (float) Math.min(1, (range - d) / (range * 0.25));
        float scale = (float) Math.clamp(8 / Math.max(1, d), 0.6, 1.2);
        return new Anchor((float) s[0], (float) s[1], d, alpha, scale);
    }

    /** 实体头顶上方 {@code above} 格（按这一帧插值的位置）。 */
    @Nullable
    public static Anchor above(Entity e, float partial, double above, double range) {
        return at(e.getPosition(partial).add(0, e.getBbHeight() + above, 0), range);
    }

    /** ARGB 颜色乘上透明度。 */
    public static int fade(int argb, float alpha) {
        int a = (argb >>> 24) == 0 ? 255 : argb >>> 24;
        return ((int) (a * Math.clamp(alpha, 0, 1)) << 24) | (argb & 0xFFFFFF);
    }

    /** 居中的文字（带阴影），{@code y} 是文字顶边。 */
    public static void text(GuiGraphics g, Component text, float x, float y, int rgb, float alpha, float scale) {
        if (alpha <= 0.02F) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, text, -font.width(text) / 2, 0, fade(rgb, alpha), true);
        g.pose().popPose();
    }

    /** 半透明圆角底（像素小圆角）。 */
    public static void box(GuiGraphics g, int x0, int y0, int x1, int y1, int argb) {
        g.fill(x0 + 1, y0, x1 - 1, y1, argb);
        g.fill(x0, y0 + 1, x0 + 1, y1 - 1, argb);
        g.fill(x1 - 1, y0 + 1, x1, y1 - 1, argb);
    }

    /**
     * 一条进度条：底色深灰，{@code frac}（0～1）部分是 {@code argb}。位置按小数平移（GUI 缩放 3、4 倍时不会一格一格地跳），
     * 宽高取整，同一个 {@code x}、{@code y} 的 {@link #segment} 和它严格对齐。
     */
    public static void bar(GuiGraphics g, float x, float y, float w, float h, float frac, int argb, float alpha) {
        int ix = Mth.floor(x), iy = Mth.floor(y);
        int iw = Math.round(w), ih = Math.round(h);
        g.pose().pushPose();
        g.pose().translate(x - ix, y - iy, 0);
        g.fill(ix - 1, iy - 1, ix + iw + 1, iy + ih + 1, fade(0xFF000000, alpha * 0.7F));
        g.fill(ix, iy, ix + iw, iy + ih, fade(0xFF3A3A3C, alpha * 0.8F));
        int fill = ix + Math.round(iw * Math.clamp(frac, 0, 1));
        if (fill > ix) {
            g.fill(ix, iy, fill, iy + ih, fade(argb, alpha));
        }
        g.pose().popPose();
    }

    /** 一段区间（{@code from}～{@code to}，0～1）填色：白色扣血延迟条这种。和同样参数的 {@link #bar} 对齐。 */
    public static void segment(GuiGraphics g, float x, float y, float w, float h, float from, float to, int argb, float alpha) {
        int ix = Mth.floor(x), iy = Mth.floor(y);
        int iw = Math.round(w), ih = Math.round(h);
        int a = ix + Math.round(iw * Math.clamp(Math.min(from, to), 0, 1)), b = ix + Math.round(iw * Math.clamp(Math.max(from, to), 0, 1));
        if (b > a) {
            g.pose().pushPose();
            g.pose().translate(x - ix, y - iy, 0);
            g.fill(a, iy, b, iy + ih, fade(argb, alpha));
            g.pose().popPose();
        }
    }
}
