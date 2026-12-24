package com.gaodynasty.gdynworld.internal.client.uikit.render;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 轻量过渡动画管理器（纯 Java，可离线单测）。
 * <ul>
 *   <li>三档标准时长：{@code 120ms}（悬停/按压）、{@code 180ms}（开关/展开）、{@code 240ms}（窗口/弹窗）；</li>
 *   <li>支持「减少动画」模式：开启时所有过渡立即完成；</li>
 *   <li>支持浮点值与 ARGB 颜色的缓出插值（ease-out cubic）。</li>
 * </ul>
 */
public final class UiAnimator {
    public static final int DURATION_HOVER  = 120;
    public static final int DURATION_EXPAND = 180;
    public static final int DURATION_WINDOW = 240;

    private static volatile boolean reducedMotion = false;

    public static boolean isReducedMotion() { return reducedMotion; }
    public static void setReducedMotion(boolean v) { reducedMotion = v; }

    private static final class FloatTrack {
        float from, to, current;
        long startMs;
        int durationMs;
        boolean active;
    }

    private static final class ColorTrack {
        int from, to, current;
        long startMs;
        int durationMs;
        boolean active;
    }

    private final Map<String, FloatTrack> floats = new HashMap<>();
    private final Map<String, ColorTrack> colors = new HashMap<>();

    /** 将浮点轨道平滑过渡到目标值，返回当前帧的值。 */
    public float animateFloat(String key, float target, int durationMs, long nowMs) {
        FloatTrack t = floats.get(key);
        if (t == null) {
            t = new FloatTrack();
            t.from = t.to = t.current = target;
            t.active = false;
            floats.put(key, t);
            return target;
        }
        if (reducedMotion || durationMs <= 0) {
            t.from = t.to = t.current = target;
            t.active = false;
            return target;
        }
        if (Math.abs(t.to - target) > 1e-4f) {
            t.from = t.current;
            t.to = target;
            t.startMs = nowMs;
            t.durationMs = durationMs;
            t.active = true;
        }
        if (!t.active) return t.current;
        float raw = Math.max(0f, Math.min(1f, (nowMs - t.startMs) / (float) t.durationMs));
        float eased = easeOutCubic(raw);
        t.current = t.from + (t.to - t.from) * eased;
        if (raw >= 1f) {
            t.current = t.to;
            t.active = false;
        }
        return t.current;
    }

    /** 将 ARGB 颜色轨道平滑过渡到目标色，返回当前帧的颜色。 */
    public int animateColor(String key, int targetArgb, int durationMs, long nowMs) {
        ColorTrack t = colors.get(key);
        if (t == null) {
            t = new ColorTrack();
            t.from = t.to = t.current = targetArgb;
            t.active = false;
            colors.put(key, t);
            return targetArgb;
        }
        if (reducedMotion || durationMs <= 0) {
            t.from = t.to = t.current = targetArgb;
            t.active = false;
            return targetArgb;
        }
        if (t.to != targetArgb) {
            t.from = t.current;
            t.to = targetArgb;
            t.startMs = nowMs;
            t.durationMs = durationMs;
            t.active = true;
        }
        if (!t.active) return t.current;
        float raw = Math.max(0f, Math.min(1f, (nowMs - t.startMs) / (float) t.durationMs));
        float eased = easeOutCubic(raw);
        t.current = lerpArgb(t.from, t.to, eased);
        if (raw >= 1f) {
            t.current = t.to;
            t.active = false;
        }
        return t.current;
    }

    public boolean hasActive() {
        for (FloatTrack t : floats.values()) if (t.active) return true;
        for (ColorTrack t : colors.values()) if (t.active) return true;
        return false;
    }

    public int size() { return floats.size() + colors.size(); }

    public void clear() {
        floats.clear();
        colors.clear();
    }

    public void prunePrefix(String prefix) {
        Iterator<String> fi = floats.keySet().iterator();
        while (fi.hasNext()) if (fi.next().startsWith(prefix)) fi.remove();
        Iterator<String> ci = colors.keySet().iterator();
        while (ci.hasNext()) if (ci.next().startsWith(prefix)) ci.remove();
    }

    public static float easeOutCubic(float t) {
        float inv = 1f - Math.max(0f, Math.min(1f, t));
        return 1f - inv * inv * inv;
    }

    public static int lerpArgb(int a, int b, float t) {
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        int oa = Math.round(aa + (ba - aa) * t);
        int or = Math.round(ar + (br - ar) * t);
        int og = Math.round(ag + (bg - ag) * t);
        int ob = Math.round(ab + (bb - ab) * t);
        return (oa << 24) | (or << 16) | (og << 8) | ob;
    }
}
