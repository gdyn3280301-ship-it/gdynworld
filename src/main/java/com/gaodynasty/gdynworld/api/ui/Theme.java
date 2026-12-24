package com.gaodynasty.gdynworld.api.ui;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 主题变量表（语义色、圆角、基础间距）与 WCAG 对比度校验。
 */
public final class Theme {
    private final String id;
    private final Map<String, String> vars;

    public Theme(String id, Map<String, String> vars) {
        this.id = id;
        this.vars = Collections.unmodifiableMap(new LinkedHashMap<>(vars));
    }

    public String id() { return id; }

    public Map<String, String> vars() { return vars; }

    public String raw(String name) {
        return vars.get(name);
    }

    public int color(String name, int fallback) {
        String v = vars.get(name);
        return v == null ? fallback : parseColor(v, fallback);
    }

    public float number(String name, float fallback) {
        String v = vars.get(name);
        if (v == null) return fallback;
        String clean = v.endsWith("px") ? v.substring(0, v.length() - 2).trim() : v.trim();
        try {
            return Float.parseFloat(clean);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** 解析 {@code #RGB} / {@code #RRGGBB} / {@code #RRGGBBAA} 为 ARGB 整数。 */
    public static int parseColor(String hex, int fallback) {
        if (hex == null) return fallback;
        String s = hex.trim();
        if (!s.startsWith("#")) return fallback;
        String h = s.substring(1);
        try {
            if (h.length() == 3) {
                int r = Integer.parseInt(h.substring(0, 1), 16) * 17;
                int g = Integer.parseInt(h.substring(1, 2), 16) * 17;
                int b = Integer.parseInt(h.substring(2, 3), 16) * 17;
                return (0xFF << 24) | (r << 16) | (g << 8) | b;
            }
            if (h.length() == 6) {
                return 0xFF000000 | Integer.parseInt(h, 16);
            }
            if (h.length() == 8) {
                // CSS hex #RRGGBBAA -> ARGB
                int rgb = Integer.parseInt(h.substring(0, 6), 16);
                int a = Integer.parseInt(h.substring(6, 8), 16);
                return (a << 24) | rgb;
            }
        } catch (NumberFormatException ignored) {
        }
        return fallback;
    }

    /** 计算两个不透明颜色的 WCAG 2.1 相对亮度对比度（范围 1.0 .. 21.0）。 */
    public static double contrastRatio(int argb1, int argb2) {
        double l1 = relativeLuminance(argb1);
        double l2 = relativeLuminance(argb2);
        double hi = Math.max(l1, l2);
        double lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double relativeLuminance(int argb) {
        double r = linearize(((argb >> 16) & 0xFF) / 255.0);
        double g = linearize(((argb >> 8) & 0xFF) / 255.0);
        double b = linearize((argb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearize(double c) {
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
