package com.gaodynasty.gdynworld.internal.client.uikit.style;

import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Theme;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 轻量 USS 样式表解析器（纯 Java，可离线单测）：
 * <ul>
 *   <li>支持 {@code :root { --var: val; }}、类型 / {@code .类} / {@code #id} / 伪类（{@code :hover :pressed :focus :disabled :checked}）</li>
 *   <li>支持后代（空格）、直接子级（{@code >}）、逗号分隔多选择器与 {@code @width < Npx { ... }} 断点规则；</li>
 *   <li>未知属性、非法值、未定义变量严格记录「文件名:行号」，不静默忽略。</li>
 * </ul>
 */
public final class UssParser {
    public record Diagnostic(String source, int line, String message) {
        @Override public String toString() { return source + ":" + line + ": " + message; }
    }

    public record SimpleSelector(String type, String id, List<String> classes, List<String> pseudos) {
        public int specificity() {
            int s = 0;
            if (id != null) s += 100;
            s += (classes.size() + pseudos.size()) * 10;
            if (type != null && !type.equals("*")) s += 1;
            return s;
        }
    }

    /** 组合选择器片段（从左到右；{@code directChild} 为 true 表示与前一段是 {@code >} 关系）。 */
    public record SelectorPart(SimpleSelector simple, boolean directChild) {}

    public record Selector(List<SelectorPart> parts, int specificity) {}

    public record Rule(Selector selector, Style style, float maxViewportWidth, int order, String source, int line) {}

    public record Sheet(String source, Map<String, String> vars, List<Rule> rules, List<Diagnostic> errors) {
        public boolean ok() { return errors.isEmpty(); }
    }

    private UssParser() {}

    public static Sheet parse(String sourceName, String text) {
        String src = sourceName == null ? "<inline>" : sourceName;
        Map<String, String> vars = new LinkedHashMap<>();
        List<Rule> rules = new ArrayList<>();
        List<Diagnostic> errors = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return new Sheet(src, vars, rules, errors);
        }
        String stripped = stripComments(text);
        int[] orderCounter = {0};
        parseBlock(src, stripped, 0, stripped.length(), 1, Float.POSITIVE_INFINITY, vars, rules, errors, orderCounter);
        return new Sheet(src, vars, rules, errors);
    }

    private static String stripComments(String s) {
        StringBuilder out = new StringBuilder(s.length());
        int n = s.length();
        for (int i = 0; i < n; i++) {
            if (i + 1 < n && s.charAt(i) == '/' && s.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(s.charAt(i) == '*' && s.charAt(i + 1) == '/')) {
                    if (s.charAt(i) == '\n') out.append('\n');
                    i++;
                }
                i++;
            } else {
                out.append(s.charAt(i));
            }
        }
        return out.toString();
    }

    private static int countLines(String s, int from, int to) {
        int lines = 0;
        for (int i = from; i < to && i < s.length(); i++) {
            if (s.charAt(i) == '\n') lines++;
        }
        return lines;
    }

    private static void parseBlock(String src, String s, int start, int end, int baseLine, float maxWidth,
                                   Map<String, String> vars, List<Rule> rules, List<Diagnostic> errors, int[] order) {
        int i = start;
        int line = baseLine;
        while (i < end) {
            // Skip whitespace
            while (i < end && Character.isWhitespace(s.charAt(i))) {
                if (s.charAt(i) == '\n') line++;
                i++;
            }
            if (i >= end) break;

            int headerStart = i;
            int headerLine = line;
            int brace = s.indexOf('{', i);
            if (brace < 0 || brace >= end) {
                errors.add(new Diagnostic(src, headerLine, "Expected '{' for rule"));
                break;
            }
            String header = s.substring(headerStart, brace).trim();
            line += countLines(s, headerStart, brace);

            // Find matching '}'
            int depth = 1;
            int bodyStart = brace + 1;
            int j = bodyStart;
            while (j < end && depth > 0) {
                char c = s.charAt(j);
                if (c == '{') depth++;
                else if (c == '}') depth--;
                j++;
            }
            if (depth != 0) {
                errors.add(new Diagnostic(src, headerLine, "Unclosed '{'"));
                break;
            }
            int bodyEnd = j - 1;
            int bodyLine = line;
            line += countLines(s, brace, j);
            i = j;

            if (header.startsWith("@width")) {
                float mw = parseWidthQuery(src, headerLine, header, errors);
                if (mw > 0) {
                    parseBlock(src, s, bodyStart, bodyEnd, bodyLine, Math.min(maxWidth, mw), vars, rules, errors, order);
                }
                continue;
            }

            if (header.equals(":root")) {
                parseDeclarations(src, s.substring(bodyStart, bodyEnd), bodyLine, vars, null, errors);
                continue;
            }

            Style style = new Style();
            parseDeclarations(src, s.substring(bodyStart, bodyEnd), bodyLine, vars, style, errors);
            String[] selTexts = header.split(",");
            for (String selText : selTexts) {
                Selector sel = parseSelector(src, headerLine, selText.trim(), errors);
                if (sel != null) {
                    rules.add(new Rule(sel, style, maxWidth, order[0]++, src, headerLine));
                }
            }
        }
    }

    private static float parseWidthQuery(String src, int line, String header, List<Diagnostic> errors) {
        int lt = header.indexOf('<');
        if (lt < 0) {
            errors.add(new Diagnostic(src, line, "Expected '@width < Npx', got: " + header));
            return -1f;
        }
        String num = header.substring(lt + 1).trim();
        if (num.endsWith("px")) num = num.substring(0, num.length() - 2).trim();
        try {
            return Float.parseFloat(num);
        } catch (NumberFormatException e) {
            errors.add(new Diagnostic(src, line, "Invalid @width value: " + num));
            return -1f;
        }
    }

    private static Selector parseSelector(String src, int line, String raw, List<Diagnostic> errors) {
        if (raw.isEmpty()) {
            errors.add(new Diagnostic(src, line, "Empty selector"));
            return null;
        }
        // Normalize '>' with spaces around it
        String norm = raw.replace(">", " > ").trim();
        String[] tokens = norm.split("\\s+");
        List<SelectorPart> parts = new ArrayList<>();
        boolean nextDirect = false;
        int spec = 0;
        for (String tok : tokens) {
            if (tok.equals(">")) {
                if (parts.isEmpty() || nextDirect) {
                    errors.add(new Diagnostic(src, line, "Misplaced '>' in selector: " + raw));
                    return null;
                }
                nextDirect = true;
                continue;
            }
            SimpleSelector simple = parseSimple(src, line, tok, errors);
            if (simple == null) return null;
            spec += simple.specificity();
            parts.add(new SelectorPart(simple, nextDirect));
            nextDirect = false;
        }
        if (parts.isEmpty() || nextDirect) {
            errors.add(new Diagnostic(src, line, "Incomplete selector: " + raw));
            return null;
        }
        return new Selector(parts, spec);
    }

    private static SimpleSelector parseSimple(String src, int line, String tok, List<Diagnostic> errors) {
        String type = null;
        String id = null;
        List<String> classes = new ArrayList<>();
        List<String> pseudos = new ArrayList<>();

        int i = 0;
        int n = tok.length();
        while (i < n) {
            char c = tok.charAt(i);
            if (c == '.' || c == '#' || c == ':') {
                int j = i + 1;
                while (j < n && tok.charAt(j) != '.' && tok.charAt(j) != '#' && tok.charAt(j) != ':') j++;
                String name = tok.substring(i + 1, j);
                if (name.isEmpty()) {
                    errors.add(new Diagnostic(src, line, "Empty selector token in: " + tok));
                    return null;
                }
                if (c == '.') classes.add(name);
                else if (c == '#') id = name;
                else {
                    if (!name.equals("hover") && !name.equals("pressed") && !name.equals("focus")
                            && !name.equals("disabled") && !name.equals("checked")) {
                        errors.add(new Diagnostic(src, line, "Unsupported pseudo-class ':" + name + "'"));
                        return null;
                    }
                    pseudos.add(name);
                }
                i = j;
            } else {
                int j = i;
                while (j < n && tok.charAt(j) != '.' && tok.charAt(j) != '#' && tok.charAt(j) != ':') j++;
                type = tok.substring(i, j);
                i = j;
            }
        }
        return new SimpleSelector(type, id, classes, pseudos);
    }

    private static void parseDeclarations(String src, String body, int baseLine,
                                          Map<String, String> vars, Style style, List<Diagnostic> errors) {
        int line = baseLine;
        int pos = 0;
        while (pos < body.length()) {
            int semi = body.indexOf(';', pos);
            int end = semi < 0 ? body.length() : semi;
            String decl = body.substring(pos, end).trim();
            int declLine = line + countLines(body, pos, Math.min(end, pos + Math.max(0, body.substring(pos, end).indexOf(decl.isEmpty() ? "" : decl.substring(0, 1)))));
            if (!decl.isEmpty()) {
                int colon = decl.indexOf(':');
                if (colon < 0) {
                    errors.add(new Diagnostic(src, declLine, "Missing ':' in declaration: " + decl));
                } else {
                    String prop = decl.substring(0, colon).trim();
                    String val = decl.substring(colon + 1).trim();
                    if (prop.startsWith("--")) {
                        vars.put(prop, val);
                    } else if (style != null) {
                        applyProperty(src, declLine, prop, val, style, errors);
                    }
                }
            }
            line += countLines(body, pos, semi < 0 ? body.length() : semi + 1);
            pos = semi < 0 ? body.length() : semi + 1;
        }
    }

    private static void applyProperty(String src, int line, String prop, String val, Style s, List<Diagnostic> errors) {
        switch (prop) {
            case "background" -> {
                if (isVar(val)) s.backgroundVar = extractVar(val);
                else {
                    int c = Theme.parseColor(val, Integer.MIN_VALUE);
                    if (c == Integer.MIN_VALUE) errors.add(new Diagnostic(src, line, "Invalid color for background: " + val));
                    else s.background(c);
                }
            }
            case "color" -> {
                if (isVar(val)) s.colorVar = extractVar(val);
                else {
                    int c = Theme.parseColor(val, Integer.MIN_VALUE);
                    if (c == Integer.MIN_VALUE) errors.add(new Diagnostic(src, line, "Invalid color: " + val));
                    else s.color(c);
                }
            }
            case "border-color" -> {
                if (isVar(val)) s.borderColorVar = extractVar(val);
                else {
                    int c = Theme.parseColor(val, Integer.MIN_VALUE);
                    if (c == Integer.MIN_VALUE) errors.add(new Diagnostic(src, line, "Invalid border-color: " + val));
                    else s.borderColor = c;
                }
            }
            case "border-width" -> {
                Float px = parsePx(val);
                if (px == null) errors.add(new Diagnostic(src, line, "Invalid border-width: " + val));
                else s.borderWidth = px;
            }
            case "radius", "border-radius" -> {
                if (isVar(val)) s.radiusVar = extractVar(val);
                else {
                    Float px = parsePx(val);
                    if (px == null) errors.add(new Diagnostic(src, line, "Invalid radius: " + val));
                    else s.radius(px);
                }
            }
            case "padding" -> {
                Style.Edges e = parseEdges(val);
                if (e == null) errors.add(new Diagnostic(src, line, "Invalid padding: " + val));
                else s.padding = e;
            }
            case "margin" -> {
                Style.Edges e = parseEdges(val);
                if (e == null) errors.add(new Diagnostic(src, line, "Invalid margin: " + val));
                else s.margin = e;
            }
            case "gap" -> {
                Float px = parsePx(val);
                if (px == null) errors.add(new Diagnostic(src, line, "Invalid gap: " + val));
                else s.gap(px);
            }
            case "width" -> {
                Style.Length len = parseLength(val);
                if (len == null) errors.add(new Diagnostic(src, line, "Invalid width: " + val));
                else s.width(len);
            }
            case "height" -> {
                Style.Length len = parseLength(val);
                if (len == null) errors.add(new Diagnostic(src, line, "Invalid height: " + val));
                else s.height(len);
            }
            case "min-width" -> {
                Float px = parsePx(val);
                if (px == null) errors.add(new Diagnostic(src, line, "Invalid min-width: " + val));
                else s.minWidth(px);
            }
            case "min-height" -> {
                Float px = parsePx(val);
                if (px == null) errors.add(new Diagnostic(src, line, "Invalid min-height: " + val));
                else s.minHeight(px);
            }
            case "opacity" -> {
                try { s.opacity(Float.parseFloat(val)); }
                catch (NumberFormatException e) { errors.add(new Diagnostic(src, line, "Invalid opacity: " + val)); }
            }
            case "font-size" -> {
                Float px = parsePx(val);
                if (px == null) errors.add(new Diagnostic(src, line, "Invalid font-size: " + val));
                else s.fontSize(Math.round(px));
            }
            case "glass", "lens" -> {
                try {
                    float v = Float.parseFloat(val);
                    if (prop.equals("glass")) s.glass = v; else s.lens = v;
                } catch (NumberFormatException e) { errors.add(new Diagnostic(src, line, "Invalid " + prop + ": " + val)); }
            }
            case "display" -> {
                switch (val) {
                    case "flex" -> s.display(Style.Display.FLEX);
                    case "grid" -> s.display(Style.Display.GRID);
                    case "stack" -> s.display(Style.Display.STACK);
                    case "none" -> s.display(Style.Display.NONE);
                    default -> errors.add(new Diagnostic(src, line, "Invalid display: " + val));
                }
            }
            case "transition" -> {
                // e.g. "background 120ms" or "120ms"
                String[] parts = val.split("\\s+");
                String msTok = parts[parts.length - 1];
                if (msTok.endsWith("ms")) {
                    try { s.transitionMs(Integer.parseInt(msTok.substring(0, msTok.length() - 2))); }
                    catch (NumberFormatException e) { errors.add(new Diagnostic(src, line, "Invalid transition: " + val)); }
                } else {
                    errors.add(new Diagnostic(src, line, "Invalid transition duration: " + val));
                }
            }
            default -> errors.add(new Diagnostic(src, line, "Unknown property '" + prop + "'"));
        }
    }

    private static boolean isVar(String v) {
        return v.startsWith("var(") && v.endsWith(")");
    }

    private static String extractVar(String v) {
        return v.substring(4, v.length() - 1).trim();
    }

    private static Float parsePx(String v) {
        String s = v.endsWith("px") ? v.substring(0, v.length() - 2).trim() : v.trim();
        try { return Float.parseFloat(s); }
        catch (NumberFormatException e) { return null; }
    }

    private static Style.Length parseLength(String v) {
        String s = v.trim();
        if (s.equals("auto")) return Style.Length.AUTO;
        if (s.endsWith("%")) {
            try { return Style.Length.percent(Float.parseFloat(s.substring(0, s.length() - 1).trim())); }
            catch (NumberFormatException e) { return null; }
        }
        if (s.endsWith("fr")) {
            try { return Style.Length.fr(Float.parseFloat(s.substring(0, s.length() - 2).trim())); }
            catch (NumberFormatException e) { return null; }
        }
        Float px = parsePx(s);
        return px == null ? null : Style.Length.px(px);
    }

    private static Style.Edges parseEdges(String v) {
        String[] p = v.trim().split("\\s+");
        try {
            if (p.length == 1) {
                Float a = parsePx(p[0]);
                return a == null ? null : Style.Edges.all(a);
            }
            if (p.length == 2) {
                Float y = parsePx(p[0]), x = parsePx(p[1]);
                return (x == null || y == null) ? null : Style.Edges.xy(x, y);
            }
            if (p.length == 4) {
                Float t = parsePx(p[0]), r = parsePx(p[1]), b = parsePx(p[2]), l = parsePx(p[3]);
                return (t == null || r == null || b == null || l == null) ? null : new Style.Edges(t, r, b, l);
            }
        } catch (RuntimeException ignored) {}
        return null;
    }
}
