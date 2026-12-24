package com.gaodynasty.gdynworld.api.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 0..1 颜色渐变数据模型（纯 Java，供界面库渐变编辑器与特效编辑器共用）。
 */
public final class Gradient {
    public record Stop(float t, int argb) {}

    private final List<Stop> stops = new ArrayList<>();

    public Gradient(List<Stop> list) {
        if (list != null) {
            for (Stop s : list) {
                stops.add(new Stop(Math.clamp(s.t(), 0f, 1f), s.argb()));
            }
        }
        if (stops.isEmpty()) {
            stops.add(new Stop(0f, 0xFFFFFFFF));
            stops.add(new Stop(1f, 0x00FFFFFF));
        }
        stops.sort(Comparator.comparingDouble(Stop::t));
    }

    public static Gradient fire() {
        return new Gradient(List.of(
                new Stop(0f, 0xFFFFF2C0),
                new Stop(0.4f, 0xFFFF8A30),
                new Stop(1f, 0x00302010)
        ));
    }

    public static Gradient arcane() {
        return new Gradient(List.of(
                new Stop(0f, 0xFFE0F2FE),
                new Stop(0.5f, 0xFF6C9EF8),
                new Stop(1f, 0x001E1B4B)
        ));
    }

    private static Gradient of(int a, int b, int c) { return new Gradient(List.of(new Stop(0f, a), new Stop(0.45f, b), new Stop(1f, c))); }

    /** 常用的几种，名字见语言键 {@code ui.gdynworld.widget.gradient.*}。 */
    public static java.util.Map<String, Gradient> presets() {
        var m = new java.util.LinkedHashMap<String, Gradient>();
        m.put("fire", fire());
        m.put("ice", of(0xFFF4FDFF, 0xFF7FD4FF, 0x002A5AA8));
        m.put("lightning", of(0xFFFFFFFF, 0xFFB9A8FF, 0x003A1E9E));
        m.put("poison", of(0xFFF0FFB0, 0xFF6FCF4A, 0x00204A18));
        m.put("shield", of(0x40BFE4FF, 0xE06CB6F8, 0x101E3A6B));
        m.put("arcane", arcane());
        return m;
    }

    public List<Stop> stops() { return List.copyOf(stops); }
    public int size() { return stops.size(); }

    public Gradient withAdded(float t, int argb) {
        List<Stop> next = new ArrayList<>(stops);
        next.add(new Stop(Math.clamp(t, 0f, 1f), argb));
        return new Gradient(next);
    }

    public Gradient withMoved(int index, float t) {
        if (index < 0 || index >= stops.size()) return this;
        List<Stop> next = new ArrayList<>(stops);
        next.set(index, new Stop(Math.clamp(t, 0f, 1f), next.get(index).argb()));
        return new Gradient(next);
    }

    public Gradient withRemoved(int index) {
        if (stops.size() <= 2 || index < 0 || index >= stops.size()) return this;
        List<Stop> next = new ArrayList<>(stops);
        next.remove(index);
        return new Gradient(next);
    }

    public int sample(float t) {
        float tc = Math.clamp(t, 0f, 1f);
        if (tc <= stops.get(0).t()) return stops.get(0).argb();
        Stop last = stops.get(stops.size() - 1);
        if (tc >= last.t()) return last.argb();
        for (int i = 0; i < stops.size() - 1; i++) {
            Stop a = stops.get(i);
            Stop b = stops.get(i + 1);
            if (tc >= a.t() && tc <= b.t()) {
                float span = b.t() - a.t();
                if (span <= 1e-6f) return b.argb();
                float u = (tc - a.t()) / span;
                return lerpArgb(a.argb(), b.argb(), u);
            }
        }
        return last.argb();
    }

    private static int lerpArgb(int a, int b, float t) {
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        return (Math.round(aa + (ba - aa) * t) << 24)
                | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8)
                | Math.round(ab + (bb - ab) * t);
    }
}
