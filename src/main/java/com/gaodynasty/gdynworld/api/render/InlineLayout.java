package com.gaodynasty.gdynworld.api.render;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.render.InlineText.*;

/** 排好的一段内联文字，坐标从左上角算。量大小、画、点都用同一份。{@code cut}：放不下截断了。 */
public record InlineLayout(InlineFont font, List<Run> runs, List<Band> bands, float width, float height, boolean cut) {
    /** 一截字或一块东西。{@code block} 相同的是同一个按钮、链接。 */
    public record Run(String text, @Nullable Icon icon, Look look, int block, float x, float y, float width, float height, int first, int[] count) {}

    /** 一个按钮、链接在某一行里占的一条。 */
    public record Band(int block, Look look, float x, float y, float width, float height) {}

    public InlineLayout {
        runs = List.copyOf(runs);
        bands = List.copyOf(bands);
    }

    public @Nullable Run runAt(float x, float y) {
        for (var r : runs) if (x >= r.x && x < r.x + r.width && y >= r.y && y < r.y + r.height) return r;
        return null;
    }

    public @Nullable Band bandAt(float x, float y) {
        for (var b : bands) if (x >= b.x && x < b.x + b.width && y >= b.y && y < b.y + b.height) return b;
        return null;
    }

    /** 最宽 {@code limit}，放不下就换行；{@code oneLine} 时不换行，放不下截断加省略号。 */
    public static InlineLayout measure(List<Part> parts, InlineFont font, float limit, boolean oneLine) {
        var flow = new Flow(font, oneLine ? Float.MAX_VALUE : Math.max(1f, limit + 0.01f), oneLine);
        flow.parts(parts, Look.PLAIN, 0, null);
        flow.newline(Look.PLAIN);
        return flow.finish(oneLine ? limit : Float.MAX_VALUE);
    }

    private static final class Flow {
        final InlineFont font;
        final float limit;
        final boolean oneLine;
        final List<Run> runs = new ArrayList<>();
        final List<Band> bands = new ArrayList<>();
        int lineStart, blocks;
        float x, y, width;

        Flow(InlineFont font, float limit, boolean oneLine) {
            this.font = font;
            this.limit = limit;
            this.oneLine = oneLine;
        }

        void parts(List<Part> parts, Look look, int block, int @Nullable [] count) {
            for (var part : parts) {
                switch (part) {
                    case Text t -> text(t.text(), look, block, count);
                    case Icon icon -> {
                        int size = font.icon(look.scale());
                        float w;
                        try { w = icon.widget().width(size); }
                        catch (RuntimeException broken) { w = 0; }
                        if (w <= 0) text(icon.tag().source(), look, block, count);
                        else {
                            if (x > 0 && x + w > limit) newline(look);
                            add("", icon, look, block, w, size, count);
                        }
                    }
                    case Span span -> {
                        Look mine = span.look(look);
                        int inner = mine.sameBlock(look) ? block : ++blocks;
                        int[] c = mine.paint() == look.paint() ? count : new int[1];
                        float pad = mine.box() != null && mine.box() != look.box() ? mine.box().pad() : 0;
                        if (pad > 0) {
                            // 至少让第一个字跟得上，不留半截空底在行尾
                            if (x > 0 && x + pad * 2 + font.width("国", mine.scale(), false) > limit) newline(look);
                            add("", null, mine, inner, pad, 0, c);
                        }
                        parts(span.parts(), mine, inner, c);
                        if (pad > 0) add("", null, mine, inner, pad, 0, c);
                    }
                }
            }
        }

        void add(String text, @Nullable Icon icon, Look look, int block, float w, float h, int @Nullable [] count) {
            int first = count == null ? 0 : count[0];
            if (count != null) count[0] += text.codePointCount(0, text.length());
            runs.add(new Run(text, icon, look, block, x, 0, w, h > 0 ? h : font.lineHeight(look.scale()), first, count));
            x += w;
            width = Math.max(width, x);
        }

        /** 这一行写完了，才知道多高。 */
        void newline(Look look) {
            float h = runs.size() == lineStart ? font.lineHeight(look.scale()) : 0;
            for (int i = lineStart; i < runs.size(); i++) h = Math.max(h, runs.get(i).icon != null ? font.lineHeight(runs.get(i).look.scale()) : runs.get(i).height);
            for (int i = lineStart; i < runs.size(); i++) {
                var r = runs.get(i);
                // 字大小不同时下边大致对齐，图标在自己那行字的正中
                float line = font.lineHeight(r.look.scale()), top = y + (h - line) * 0.8f;
                r = new Run(r.text, r.icon, r.look, r.block, r.x, r.icon == null ? top : top + (line - r.height) / 2, r.width, r.height, r.first, r.count);
                runs.set(i, r);
                if (r.block == 0) continue;
                var last = bands.isEmpty() ? null : bands.getLast();
                if (last != null && last.block == r.block && last.y == top) bands.set(bands.size() - 1, new Band(r.block, last.look, last.x, top, r.x + r.width - last.x, Math.max(last.height, line)));
                else bands.add(new Band(r.block, r.look, r.x, top, r.width, line));
            }
            lineStart = runs.size();
            x = 0;
            y += h;
        }

        void text(String s, Look look, int block, int @Nullable [] count) {
            s = s.replace("\r", "");
            if (oneLine) s = s.replace('\n', ' ');
            for (int start = 0; start < s.length(); ) {
                int end = start, stop = -1;
                float used = 0, atStop = 0;
                boolean over = false;
                while (end < s.length() && s.charAt(end) != '\n') {
                    int cp = s.codePointAt(end), next = end + Character.charCount(cp);
                    if (end > start && canBreak(s.codePointBefore(end), cp)) {
                        stop = end;
                        atStop = used;
                    }
                    float w = font.width(s.substring(end, next), look.scale(), look.bold());
                    if (cp != ' ' && x + used + w > limit && (x > 0 || end > start)) {
                        over = true;
                        break;
                    }
                    used += w;
                    end = next;
                }
                if (over) {
                    if (stop > start) {
                        end = stop;
                        used = atStop;
                    } else if (x > 0) {      // 一个词放不下，整个挪到下一行
                        newline(look);
                        continue;
                    }
                }
                if (end > start) add(s.substring(start, end), null, look, block, used, 0, count);
                if (end >= s.length()) return;
                newline(look);
                start = s.charAt(end) == '\n' ? end + 1 : end;
                if (over) while (start < s.length() && s.charAt(start) == ' ') start++;
            }
        }

        InlineLayout finish(float room) {
            if (width <= room + 0.5f) return new InlineLayout(font, runs, bands, width, y, false);
            var kept = new ArrayList<Run>();
            float dots = font.width("…", 1f, false), end = 0;
            Look look = Look.PLAIN;
            for (var r : runs) {
                look = r.look;
                if (r.x + r.width <= room - dots) {
                    kept.add(r);
                    end = r.x + r.width;
                    continue;
                }
                float used = 0;
                int keep = 0;
                while (keep < r.text.length()) {
                    int next = r.text.offsetByCodePoints(keep, 1);
                    float w = font.width(r.text.substring(keep, next), r.look.scale(), r.look.bold());
                    if (r.x + used + w > room - dots) break;
                    used += w;
                    keep = next;
                }
                end = r.x + used;
                if (keep > 0) kept.add(new Run(r.text.substring(0, keep), null, r.look, r.block, r.x, r.y, used, r.height, r.first, r.count));
                break;
            }
            kept.add(new Run("…", null, look.paint(null).scale(1 / look.scale()).bold(false), 0, end, 0, dots, font.lineHeight(1f), 0, null));
            float w = end + dots;
            var shown = new ArrayList<Band>();
            for (var b : bands) if (b.x < w) shown.add(new Band(b.block, b.look, b.x, b.y, Math.min(b.width, w - b.x), b.height));
            return new InlineLayout(font, kept, shown, w, y, true);
        }
    }

    private static final String NOT_FIRST = "，。、；：！？）】》」』”’.,;:!?)]}%…—", NOT_LAST = "（【《「『“‘([{";

    private static boolean wide(int c) { return c >= 0x2E80 && c <= 0x9FFF || c >= 0xAC00 && c <= 0xD7AF || c >= 0xF900 && c <= 0xFAFF || c >= 0xFF00 && c <= 0xFFEF || c >= 0x1F000; }

    /** 中文字之间都能换行，外文只在空格处；标点不放到行首。 */
    private static boolean canBreak(int before, int after) {
        if (NOT_FIRST.indexOf(after) >= 0 || NOT_LAST.indexOf(before) >= 0 || after == ' ') return false;
        return before == ' ' || wide(before) || wide(after);
    }
}
