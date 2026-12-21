package com.gaodynasty.gdynworld.api.render;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

import static com.gaodynasty.gdynworld.api.render.InlineText.*;

/** GUI pixels. Runs are relative to the top left, including the node hover rectangles. */
public record InlineLayout(List<Run> runs, int width, int height, int lineHeight) {
    public record Run(Part part, int x, int y, int width) {}

    public InlineLayout {
        runs = List.copyOf(runs);
    }

    public Node nodeAt(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) return null;
        for (var run : runs) {
            if (run.y > y) break;
            if (run.part instanceof Node node && y < run.y + lineHeight
                    && x >= run.x && x < run.x + run.width) return node;
        }
        return null;
    }

    static InlineLayout measure(List<Part> parts, int limit, int lineHeight,
                                ToIntFunction<String> measure, ToIntFunction<Node> nodeWidth) {
        var flow = new Flow(Math.max(1, limit), lineHeight, measure);
        for (var part : parts) {
            int size = part instanceof Node node ? nodeWidth.applyAsInt(node) : 0;
            if (size <= 0) flow.text(part.source());
            else {
                if (flow.x > 0 && size > flow.limit - flow.x) flow.newline();
                flow.add(part, size);
            }
        }
        return new InlineLayout(flow.runs, flow.width, parts.isEmpty() ? 0 : flow.y + lineHeight, lineHeight);
    }

    private static final class Flow {
        final List<Run> runs = new ArrayList<>();
        final int limit, lineHeight;
        final ToIntFunction<String> measure;
        int x, y, width;

        Flow(int limit, int lineHeight, ToIntFunction<String> measure) {
            this.limit = limit;
            this.lineHeight = lineHeight;
            this.measure = measure;
        }

        void add(Part part, int size) {
            runs.add(new Run(part, x, y, size));
            x += size;
            width = Math.max(width, x);
        }

        void newline() {
            x = 0;
            y += lineHeight;
        }

        // Prefer word boundaries, but allow long words and CJK to break at code points.
        void text(String value) {
            String s = value.replace("\r\n", "\n").replace('\r', '\n');
            for (int start = 0; start < s.length();) {
                int end = start, used = 0, space = -1, beforeSpace = 0;
                while (end < s.length() && s.charAt(end) != '\n') {
                    int cp = s.codePointAt(end);
                    int next = end + Character.charCount(cp);
                    int advance = measure.applyAsInt(s.substring(end, next));
                    if (cp == ' ') {
                        space = end;
                        beforeSpace = used;
                    }
                    if (x + used + advance > limit && (x > 0 || end > start)) break;
                    used += advance;
                    end = next;
                }
                int next = end;
                if (end < s.length()) {
                    if (s.charAt(end) == '\n') next++;
                    else if (space >= start) {
                        end = space;
                        used = beforeSpace;
                        next = space + 1;
                    }
                }
                if (end > start) add(new Text(s.substring(start, end)), used);
                if (end < s.length() && (next < s.length() || s.charAt(end) == '\n')) newline();
                start = next;
            }
        }
    }
}
