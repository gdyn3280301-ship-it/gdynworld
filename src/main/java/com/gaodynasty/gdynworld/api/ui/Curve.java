package com.gaodynasty.gdynworld.api.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 0..1 一维曲线数据模型（纯 Java，供界面库曲线编辑器与特效编辑器共用）。
 * 支持按时间排序的关键点增删改、线性/平滑插值与常用预设。
 */
public final class Curve {
    public record Point(float t, float v) {}

    private final List<Point> points = new ArrayList<>();

    private final boolean smooth;

    public Curve(List<Point> pts) { this(pts, false); }

    /** {@code smooth} 是各点之间走圆滑的弯，不会冲过点的高度；否则走直线。 */
    public Curve(List<Point> pts, boolean smooth) {
        this.smooth = smooth;
        if (pts != null) {
            for (Point p : pts) {
                points.add(new Point(Math.clamp(p.t(), 0f, 1f), p.v()));
            }
        }
        if (points.isEmpty()) {
            points.add(new Point(0f, 0f));
            points.add(new Point(1f, 1f));
        }
        sort();
    }

    public static Curve linear() { return new Curve(List.of(new Point(0f, 0f), new Point(1f, 1f))); }
    public static Curve easeOut() { return new Curve(List.of(new Point(0f, 0f), new Point(0.35f, 0.78f), new Point(1f, 1f))); }
    public static Curve bell() { return new Curve(List.of(new Point(0f, 0f), new Point(0.3f, 1f), new Point(1f, 0f))); }
    public static Curve fadeOut() { return new Curve(List.of(new Point(0f, 1f), new Point(0.7f, 0.85f), new Point(1f, 0f))); }

    /** 常用的几种，名字见语言键 {@code ui.gdynworld.widget.curve.*}。 */
    public static java.util.Map<String, Curve> presets() {
        var m = new java.util.LinkedHashMap<String, Curve>();
        m.put("linear", linear());
        m.put("ease", new Curve(List.of(new Point(0f, 0f), new Point(0.25f, 0.09f), new Point(0.75f, 0.91f), new Point(1f, 1f)), true));
        m.put("out", new Curve(easeOut().points, true));
        m.put("bell", new Curve(List.of(new Point(0f, 0f), new Point(0.5f, 1f), new Point(1f, 0f)), true));
        m.put("fade", new Curve(fadeOut().points, true));
        m.put("bounce", new Curve(List.of(new Point(0f, 0f), new Point(0.36f, 1f), new Point(0.54f, 0.75f), new Point(0.73f, 1f), new Point(0.82f, 0.94f), new Point(1f, 1f)), false));
        return m;
    }

    public boolean smooth() { return smooth; }
    public Curve smooth(boolean on) { return new Curve(points, on); }

    /** 这个点的斜率：两边方向相反就放平，否则取偏平的平均。 */
    private float slope(int i) {
        if (i <= 0 || i >= points.size() - 1) return rise(Math.clamp(i, 0, points.size() - 2));
        float a = rise(i - 1), b = rise(i);
        return a * b <= 0 ? 0 : 2 * a * b / (a + b);
    }

    private float rise(int i) { return (points.get(i + 1).v() - points.get(i).v()) / Math.max(1e-5f, points.get(i + 1).t() - points.get(i).t()); }

    public List<Point> points() { return List.copyOf(points); }
    public int size() { return points.size(); }

    public Curve withAdded(float t, float v) {
        List<Point> next = new ArrayList<>(points);
        next.add(new Point(Math.clamp(t, 0f, 1f), v));
        return new Curve(next, smooth);
    }

    public Curve withMoved(int index, float t, float v) {
        if (index < 0 || index >= points.size()) return this;
        List<Point> next = new ArrayList<>(points);
        next.set(index, new Point(Math.clamp(t, 0f, 1f), v));
        return new Curve(next, smooth);
    }

    public Curve withRemoved(int index) {
        if (points.size() <= 2 || index < 0 || index >= points.size()) return this;
        List<Point> next = new ArrayList<>(points);
        next.remove(index);
        return new Curve(next, smooth);
    }

    public float evaluate(float t) {
        float tc = Math.clamp(t, 0f, 1f);
        if (points.isEmpty()) return 0f;
        if (tc <= points.get(0).t()) return points.get(0).v();
        Point last = points.get(points.size() - 1);
        if (tc >= last.t()) return last.v();
        for (int i = 0; i < points.size() - 1; i++) {
            Point a = points.get(i);
            Point b = points.get(i + 1);
            if (tc >= a.t() && tc <= b.t()) {
                float span = b.t() - a.t();
                if (span <= 1e-6f) return b.v();
                float u = (tc - a.t()) / span;
                if (smooth) {
                    float u2 = u * u, u3 = u2 * u;
                    return (2 * u3 - 3 * u2 + 1) * a.v() + (u3 - 2 * u2 + u) * span * slope(i) + (3 * u2 - 2 * u3) * b.v() + (u3 - u2) * span * slope(i + 1);
                }
                return a.v() + (b.v() - a.v()) * u;
            }
        }
        return last.v();
    }

    private void sort() {
        points.sort(Comparator.comparingDouble(Point::t));
    }
}
