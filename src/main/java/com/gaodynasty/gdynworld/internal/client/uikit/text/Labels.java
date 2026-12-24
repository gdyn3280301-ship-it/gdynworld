package com.gaodynasty.gdynworld.internal.client.uikit.text;

import com.gaodynasty.gdynworld.api.render.InlineFont;
import com.gaodynasty.gdynworld.api.render.InlineLayout;
import com.gaodynasty.gdynworld.api.render.InlineText;
import com.gaodynasty.gdynworld.api.render.InlineView;
import com.gaodynasty.gdynworld.internal.client.uikit.layout.TextMeasure;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiCanvas;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 界面上的文字，都认内联标记（见 {@link InlineText}）：正文、按钮、标签页、菜单。
 * 输入框和代码框里正在编辑的字照原样显示，不走这里。
 */
public final class Labels {
    /** 界面库的矢量字。字体在后台读，读好以后 {@code epoch} 变，之前排的就不用了。 */
    private record Vector(int size, float gui, int epoch) implements InlineFont {
        private int size(float scale) { return Math.round(size * scale); }

        @Override public float width(String text, float scale, boolean bold) { return VectorFontEngine.get().measureWidth(text, size(scale), gui); }

        @Override public float lineHeight(float scale) { return TextLayout.lineHeight(size(scale)); }

        @Override public int icon(float scale) { return TextLayout.snapFontSize(size(scale)) + 3; }

        @Override public void draw(GuiGraphics g, String text, float x, float y, int argb, float scale, boolean bold) {
            var font = VectorFontEngine.get();
            y += (lineHeight(scale) - TextLayout.snapFontSize(size(scale))) / 2;
            font.drawString(g, text, x, y, size(scale), argb, gui);
            if (bold) font.drawString(g, text, x + 1f / gui, y, size(scale), argb, gui);
        }
    }

    private Labels() {}

    private static InlineFont font(int size) { return new Vector(TextLayout.snapFontSize(size), UiCanvas.textScale(), VectorFontEngine.get().epoch()); }

    /** 变了说明之前量的大小不算数了。 */
    public static int stamp() { return InlineText.version() * 31 + VectorFontEngine.get().epoch(); }

    public static float width(String source, int size) { return source == null || source.isEmpty() ? 0f : line(source, size, Float.MAX_VALUE).width(); }

    public static TextMeasure.Size measure(String source, int size, float maxWidth) {
        if (source == null || source.isEmpty()) return new TextMeasure.Size(0f, TextLayout.lineHeight(size));
        var l = block(source, size, maxWidth);
        return new TextMeasure.Size((float) Math.ceil(l.width() * UiCanvas.scale()) / UiCanvas.scale(), l.height());
    }

    /** 一行，放不下截断加省略号。 */
    public static InlineLayout line(String source, int size, float maxWidth) { return InlineView.layout(source, font(size), maxWidth, true); }

    /** 按宽度换行。 */
    public static InlineLayout block(String source, int size, float maxWidth) { return InlineView.layout(source, font(size), Float.isInfinite(maxWidth) ? Float.MAX_VALUE / 4 : maxWidth, false); }

    private record Rich(Component source, InlineFont font, float limit) {}

    private static final LinkedHashMap<Rich, InlineLayout> RICH = new LinkedHashMap<>(16, .75f, true);

    /** 原版带样式的文字，颜色、粗斜体、点击照原来的。 */
    public static InlineLayout rich(Component source, int size, float maxWidth) {
        var key = new Rich(source, font(size), maxWidth);
        var known = RICH.get(key);
        if (known != null) return known;
        var parts = new ArrayList<InlineText.Part>();
        source.visit((style, text) -> {
            parts.add(new InlineText.Span(new InlineText.Tag("", "", "", Map.of()), (tag, look) -> {
                if (style.getColor() != null) look = look.color(0xFF000000 | style.getColor().getValue());
                if (style.isBold()) look = look.bold(true);
                if (style.isItalic()) look = look.italic(true);
                if (style.isUnderlined()) look = look.underline(true);
                if (style.isStrikethrough()) look = look.strike(true);
                if (style.getClickEvent() != null) look = look.click(() -> {
                    var screen = Minecraft.getInstance().screen;
                    if (screen != null) screen.handleComponentClicked(style);
                });
                return look;
            }, List.of(new InlineText.Text(text))));
            return Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        var made = InlineLayout.measure(parts, key.font, maxWidth, false);
        RICH.put(key, made);
        if (RICH.size() > 128) RICH.pollFirstEntry();
        return made;
    }
}
