package com.gaodynasty.gdynworld.internal.client.uikit.text;

import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.internal.client.uikit.render.UiCanvas;
import com.gaodynasty.gdynworld.internal.client.uikit.tree.UiNode;

import java.util.ArrayList;
import java.util.List;

/** 输入框、多行框、数字框、代码框共用的排字：画字、画光标和选中、点哪里光标到哪里，都从这里算。坐标从控件左上角算。 */
public final class TextEdit {
    public static final float GUTTER = 34f;

    /** 一行是原文的 [from, to)。 */
    public record Line(int from, int to) {}

    public final UiNode node;
    public final String text;
    public final int size;
    public final float left, top, width, line;
    public final List<Line> lines;
    private final float boxW, boxH, stamp;

    private TextEdit(UiNode node) {
        this.node = node;
        text = value(node);
        boxW = node.box.w;
        boxH = node.box.h;
        stamp = stamp();
        Style s = node.computedStyle != null ? node.computedStyle : node.inlineStyle;
        boolean code = node.type.equals("code-editor"), multi = code || node.type.equals("textarea");
        size = code ? 11 : s.effFontSize();
        line = TextLayout.lineHeight(size);
        var pad = s.effPadding();
        left = code ? GUTTER + 6 : pad.left();
        top = code ? 6 : multi ? Math.max(4, pad.top()) : (node.box.h - line) / 2;
        width = Math.max(8, node.box.w - left - (code ? 6 : pad.right()));
        lines = multi ? split(code ? Float.MAX_VALUE : width) : List.of(new Line(0, text.length()));
    }

    public static boolean edits(UiNode n) {
        return n.boundText != null && (n.type.equals("textfield") || n.type.equals("textarea") || n.type.equals("code-editor")) || n.type.equals("numberfield") && n.boundNumber != null;
    }

    public static TextEdit of(UiNode node) {
        var old = node.edit;
        if (old != null && old.text.equals(value(node)) && old.boxW == node.box.w && old.boxH == node.box.h && old.stamp == stamp()) return old;
        var made = new TextEdit(node);
        node.edit = made;
        made.extent();
        return made;
    }

    private static float stamp() { return UiCanvas.scale() * 1000 + VectorFontEngine.get().epoch(); }

    public static String value(UiNode n) {
        if (n.type.equals("numberfield")) return n.numberDraft != null ? n.numberDraft : n.text;
        String v = n.boundText != null ? n.boundText.peek() : n.text;
        return v == null ? "" : v;
    }

    private float width(int from, int to) { return VectorFontEngine.get().measureWidth(text.substring(from, to), size, UiCanvas.scale()); }

    private List<Line> split(float limit) {
        var out = new ArrayList<Line>();
        for (int start = 0; ; ) {
            int end = text.indexOf('\n', start), stop = end < 0 ? text.length() : end;
            while (limit < Float.MAX_VALUE && width(start, stop) > limit) {
                int lo = start + 1, hi = stop;
                while (lo < hi) {
                    int mid = (lo + hi + 1) >>> 1;
                    if (width(start, mid) <= limit) lo = mid; else hi = mid - 1;
                }
                int cut = lo;
                // 外文尽量在空格处断
                for (int i = lo; i > start && i > lo - 24; i--) if (text.charAt(i - 1) == ' ' || TextLayout.isCjk(text.charAt(i - 1))) { cut = i; break; }
                out.add(new Line(start, cut));
                start = cut;
            }
            out.add(new Line(start, stop));
            if (end < 0) return out;
            start = end + 1;
        }
    }

    public int row(int index) {
        for (int i = lines.size() - 1; i > 0; i--) if (index >= lines.get(i).from) return i;
        return 0;
    }

    /** 第 index 个字前面离这一行开头多远。 */
    public float x(int index) {
        var l = lines.get(row(index));
        return width(l.from, Math.clamp(index, l.from, l.to));
    }

    /** 这个位置最近的光标处。 */
    public int at(float x, float y) {
        int row = lines.size() == 1 ? 0 : Math.clamp((int) Math.floor((y - top + node.scrollY) / line), 0, lines.size() - 1);
        return near(row, x - left + node.scrollX);
    }

    public int near(int row, float want) {
        var l = lines.get(row);
        int at = l.from;
        while (at < l.to) {
            int next = text.offsetByCodePoints(at, 1);
            if ((width(l.from, at) + width(l.from, next)) / 2 > want) break;
            at = next;
        }
        return at;
    }

    /** 全部字占多高多宽，滚动用。 */
    private void extent() {
        float wide = 0;
        boolean code = node.type.equals("code-editor");
        if (code || lines.size() == 1) for (var l : lines) wide = Math.max(wide, width(l.from, l.to));
        node.box.contentW = Math.max(node.box.w, left + wide + 12);
        node.box.contentH = lines.size() == 1 && !code ? node.box.h : Math.max(node.box.h, top * 2 + lines.size() * line);
    }

    /** 让光标露出来。 */
    public void reveal(int caret) {
        float x = x(caret), y = row(caret) * line;
        if (x - node.scrollX < 0) node.scrollX = Math.max(0, x - 20);
        if (x - node.scrollX > width - 2) node.scrollX = x - width + 8;
        if (lines.size() > 1 || node.scrollY != 0) {
            if (y < node.scrollY) node.scrollY = y;
            if (y + line + top > node.scrollY + node.box.h) node.scrollY = y + line + top * 2 - node.box.h;
        }
        node.clampScroll();
    }
}
