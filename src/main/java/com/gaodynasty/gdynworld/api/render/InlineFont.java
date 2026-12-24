package com.gaodynasty.gdynworld.api.render;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Matrix4f;

/** 内联文字用什么字排、怎么画。放进缓存的键里，所以要有正确的 equals（写成 record 就行）。 */
public interface InlineFont {
    /** 不算换行，逐字加起来要等于整句。 */
    float width(String text, float scale, boolean bold);

    float lineHeight(float scale);

    /** 图标的边长。 */
    int icon(float scale);

    /** {@code y} 是这一行的上边。 */
    void draw(GuiGraphics gui, String text, float x, float y, int argb, float scale, boolean bold);

    /** 原版字体，{@code line} 是一行多高。 */
    record Vanilla(Font font, int line) implements InlineFont {
        @Override public float width(String text, float scale, boolean bold) { return (font.width(text) + (bold ? text.codePointCount(0, text.length()) : 0)) * scale; }

        @Override public float lineHeight(float scale) { return Math.max(line, font.lineHeight * scale); }

        @Override public int icon(float scale) { return Math.round(line * scale); }

        @Override public void draw(GuiGraphics gui, String text, float x, float y, int argb, float scale, boolean bold) {
            gui.pose().pushPose();
            gui.pose().translate(x, y + (lineHeight(scale) - font.lineHeight * scale) / 2, 0);
            gui.pose().scale(scale, scale, 1);
            gui.drawString(font, bold ? net.minecraft.network.chat.Component.literal(text).withStyle(s -> s.withBold(true)) : net.minecraft.network.chat.Component.literal(text), 0, 0, argb);
            gui.pose().popPose();
        }
    }

    /** 往右斜，斜体用。 */
    static void slant(GuiGraphics gui, float x, float bottom) {
        gui.pose().translate(x, bottom, 0);
        gui.pose().mulPose(new Matrix4f().m10(-0.2f));
        gui.pose().translate(-x, -bottom, 0);
    }
}
