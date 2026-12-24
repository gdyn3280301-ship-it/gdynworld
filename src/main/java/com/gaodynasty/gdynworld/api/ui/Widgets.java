package com.gaodynasty.gdynworld.api.ui;

import com.gaodynasty.gdynworld.internal.client.uikit.render.Batch5Painter;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * 现成的组合控件。全部只用 {@link Build} 公开的 {@code canvas}、{@code onPointer} 和普通控件拼出来，
 * 想要别的样子照着抄一份改就行。返回的都能接着写大小、提示。
 */
public final class Widgets {
    private static final int[] TINTS = {0xFF6C9EF8, 0xFF5FBF8A, 0xFFE0B050, 0xFFE5686A, 0xFFB48CF2, 0xFF5CC8D6, 0xFFF08FC0, 0xFF9AA6B8};

    private Widgets() {}

    /** 第几个用什么颜色，挨着的看得出区别。 */
    public static int tint(int i) { return TINTS[Math.floorMod(i, TINTS.length)]; }

    public static String number(double v) {
        String s = String.format(Locale.ROOT, Math.abs(v) >= 100 ? "%.0f" : Math.abs(v) >= 10 ? "%.1f" : "%.2f", v);
        return s.contains(".") ? s.replaceAll("\\.?0+$", "") : s;
    }

    private static String tr(String key, Object... args) { return Minecraft.getInstance() == null ? key : Component.translatable("ui.gdynworld.widget." + key, args).getString(); }

    private static double snap(double v, double min, double max, double step) {
        if (step > 0) v = min + Math.round((v - min) / step) * step;
        return Math.clamp(v, min, max);
    }

    private static void knob(Paint p, float x, float y, float r, int fill) {
        p.dot(x, y, r + 1.4f, 0x70000000).dot(x, y, r, 0xFFFFFFFF).dot(x, y, r - 1.6f, fill);
    }

    // ---- 颜色 ----

    private static final Map<UiState<Integer>, float[]> HUES = new WeakHashMap<>();

    /** 灰色、黑色算不出色相，记住上次选的。 */
    private static float[] hsv(UiState<Integer> color) {
        int argb = color.peek();
        float[] now = Batch5Painter.argbToHsv(argb), kept = HUES.computeIfAbsent(color, c -> now);
        if ((Batch5Painter.hsvToArgb(kept[0], kept[1], kept[2], 255) & 0xFFFFFF) == (argb & 0xFFFFFF)) return kept;
        HUES.put(color, now);
        return now;
    }

    private static void hsv(UiState<Integer> color, float h, float s, float v) {
        HUES.put(color, new float[]{h, s, v});
        color.set(Batch5Painter.hsvToArgb(h, s, v, color.peek() >>> 24));
    }

    /** 色相环 + 中间调深浅的方块 + 透明度 + 屏幕吸管。{@code saved} 是收藏的颜色，不要就传 null。 */
    public static Build.NodeBuilder colorWheel(Build ui, UiState<Integer> color, @Nullable UiState<List<Integer>> saved) {
        color.get();
        var all = ui.column().gap(6).width(150).style(s -> s.shrink(0));
        int[] part = {0};
        all.build(() -> {
            color.get();
            ui.canvas(p -> {
                float c = p.w / 2, r = c - 8;
                float[] k = hsv(color);
                p.arc(c, c, r, 13, 0, 360, a -> Batch5Painter.hsvToArgb(a / 360f, 1, 1, 255));
                float half = (r - 11) * 0.7f, x = c - half, y = c - half, side = half * 2;
                p.shade(x, y, side, side, 0xFFFFFFFF, Batch5Painter.hsvToArgb(k[0], 1, 1, 255), 0xFFFFFFFF, Batch5Painter.hsvToArgb(k[0], 1, 1, 255));
                p.shade(x, y, side, side, 0, 0, 0xFF000000, 0xFF000000);
                double a = k[0] * Math.PI * 2;
                knob(p, c + (float) Math.sin(a) * r, c - (float) Math.cos(a) * r, 6, Batch5Painter.hsvToArgb(k[0], 1, 1, 255));
                knob(p, x + k[1] * side, y + (1 - k[2]) * side, 5, color.peek() | 0xFF000000);
            }).width(150).height(150).cursor(Cursor.CROSS).onPointer(e -> {
                if (!e.held()) return false;
                float c = e.w() / 2, r = c - 8, half = (r - 11) * 0.7f, dx = e.x() - c, dy = e.y() - c;
                if (e.phase() == Pointer.Phase.DOWN) part[0] = Math.hypot(dx, dy) > r - 9 ? 1 : Math.abs(dx) <= half + 5 && Math.abs(dy) <= half + 5 ? 2 : 0;
                float[] k = hsv(color);
                if (part[0] == 1) hsv(color, (float) (Math.atan2(dx, -dy) / Math.PI / 2 + 1) % 1, k[1], k[2]);
                if (part[0] == 2) hsv(color, k[0], Math.clamp((dx + half) / half / 2, 0f, 1f), 1 - Math.clamp((dy + half) / half / 2, 0f, 1f));
                return true;
            });
            ui.canvas(p -> {
                int solid = color.peek() | 0xFF000000;
                p.checker(0, 3, p.w, p.h - 6, 4).shade(0, 3, p.w, p.h - 6, solid & 0xFFFFFF, solid, solid & 0xFFFFFF, solid);
                knob(p, 6 + (color.peek() >>> 24) / 255f * (p.w - 12), p.h / 2, 5.5f, solid);
            }).height(16).widthPercent(100).onPointer(e -> {
                if (!e.held()) return false;
                color.set(Math.round(Math.clamp((e.x() - 6) / (e.w() - 12), 0f, 1f) * 255) << 24 | color.peek() & 0xFFFFFF);
                return true;
            });
            String hex = String.format(Locale.ROOT, color.peek() >>> 24 == 255 ? "#%06X" : "#%06X%02X", color.peek() & 0xFFFFFF, color.peek() >>> 24);
            ui.row().gap(4).center().build(() -> {
                ui.text(hex).grow().onClick(() -> Minecraft.getInstance().keyboardHandler.setClipboard(hex)).tooltip(tr("copy"));
                ui.iconButton("dropper", () -> Ui.pickColor(c -> color.set(color.peek() & 0xFF000000 | c & 0xFFFFFF))).cls("quiet").tooltip(tr("dropper"));
                if (saved != null) ui.iconButton("plus", () -> saved.update(l -> {
                    var next = new ArrayList<>(l == null ? List.<Integer>of() : l);
                    next.remove(color.peek());
                    next.addFirst(color.peek());
                    return List.copyOf(next.subList(0, Math.min(16, next.size())));
                })).cls("quiet").tooltip(tr("save_color"));
            });
            if (saved != null && saved.get() != null && !saved.get().isEmpty()) ui.row().wrap().gap(3).build(() -> {
                for (int c : saved.get()) swatch(ui, c, c == color.peek(), () -> color.set(c));
            });
        });
        return all;
    }

    /** 一个小色块。 */
    public static Build.NodeBuilder swatch(Build ui, int argb, boolean picked, Runnable onClick) {
        return ui.canvas(p -> {
            if (argb >>> 24 < 255) p.checker(2, 2, p.w - 4, p.h - 4, 3);
            p.box(1, 1, p.w - 2, p.h - 2, 4, argb).frame(1, 1, p.w - 2, p.h - 2, 4, 1, picked ? p.accent() : p.color("--line"));
        }).width(16).height(16).cursor(Cursor.HAND).onClick(onClick);
    }

    /** 一排现成渐变，点了就换上。 */
    public static Build.NodeBuilder gradientPresets(Build ui, UiState<Gradient> gradient) {
        var row = ui.row().gap(4);
        row.build(() -> Gradient.presets().forEach((name, g) -> ui.canvas(p -> {
            p.checker(1, 1, p.w - 2, p.h - 2, 3);
            for (int i = 0; i < 16; i++) p.shade(1 + (p.w - 2) * i / 16, 1, (p.w - 2) / 16, p.h - 2, g.sample(i / 16f), g.sample((i + 1) / 16f), g.sample(i / 16f), g.sample((i + 1) / 16f));
            p.frame(0, 0, p.w, p.h, 4, 1, p.color(p.over(0, 0, p.w, p.h) ? "--accent" : "--line"));
        }).height(16).grow().cursor(Cursor.HAND).tooltip(tr("gradient." + name)).onClick(() -> gradient.set(g))));
        return row;
    }

    /** 一排现成曲线。 */
    public static Build.NodeBuilder curvePresets(Build ui, UiState<Curve> curve) {
        var row = ui.row().gap(4);
        row.build(() -> Curve.presets().forEach((name, c) -> ui.canvas(p -> {
            p.box(0, 0, p.w, p.h, 4, p.color("--surface-raised"));
            float[] xy = new float[34];
            for (int i = 0; i <= 16; i++) {
                xy[i * 2] = 4 + (p.w - 8) * i / 16;
                xy[i * 2 + 1] = p.h - 4 - (p.h - 8) * Math.clamp(c.evaluate(i / 16f), 0f, 1f);
            }
            p.line(1.3f, p.over(0, 0, p.w, p.h) ? p.accent() : p.muted(), xy);
        }).height(20).grow().cursor(Cursor.HAND).tooltip(tr("curve." + name)).onClick(() -> curve.set(c))));
        return row;
    }

    // ---- 数值 ----

    /** 一条轨道两个滑块。按在两个中间是整段一起挪。 */
    public static Build.NodeBuilder rangeSlider(Build ui, UiState<Range> range, double min, double max, double step) {
        range.get();
        Object[] grab = {0, 0.0, null};
        return ui.canvas(p -> {
            var r = range.peek();
            float wide = p.w - 12, a = 6 + (float) ((r.low() - min) / (max - min)) * wide, b = 6 + (float) ((r.high() - min) / (max - min)) * wide, y = p.h / 2;
            p.box(0, y - 2, p.w, 4, 2, p.color("--surface-hover")).box(a, y - 2, b - a, 4, 2, p.accent());
            for (float x : new float[]{a, b}) p.box(x - 6, y - 6, 12, 12, new Style().background(0xFFFFFFFF).radius(6).shadow(0, 1, 4, 0x60000000));
            if (!Float.isNaN(p.mx)) p.tip(number(r.low()) + " – " + number(r.high()));
        }).height(20).minWidth(80).cursor(Cursor.HAND).onPointer(e -> {
            if (!e.held()) return false;
            var r = range.peek();
            double v = min + Math.clamp((e.x() - 6) / Math.max(1, e.w() - 12), 0f, 1f) * (max - min), slack = 8.0 / e.w() * (max - min);
            if (e.phase() == Pointer.Phase.DOWN) {
                boolean low = Math.abs(v - r.low()) < Math.abs(v - r.high()) || r.low() == r.high() && v < r.low();
                grab[0] = v > r.low() + slack && v < r.high() - slack ? 2 : low ? 0 : 1;
                grab[1] = v;
                grab[2] = r;
            }
            switch ((int) grab[0]) {
                case 0 -> range.set(new Range(Math.min(snap(v, min, max, step), r.high()), r.high()));
                case 1 -> range.set(new Range(r.low(), Math.max(snap(v, min, max, step), r.low())));
                default -> {
                    var from = (Range) grab[2];
                    double move = Math.clamp(v - (double) grab[1], min - from.low(), max - from.high()), low = snap(from.low() + move, min, max, step);
                    range.set(new Range(low, low + from.high() - from.low()));
                }
            }
            return true;
        });
    }

    /** 减、数字、加。按住 Shift 一次十步。 */
    public static Build.NodeBuilder stepper(Build ui, UiState<Double> value, double min, double max, double step) {
        var row = ui.row().gap(2).center();
        row.build(() -> {
            double v = value.get();
            ui.iconButton("minus", () -> value.set(snap(value.peek() - step * times(), min, max, 0))).width(24).height(24).enabled(v > min);
            ui.numberField(value, min, max, step).width(64);
            ui.iconButton("plus", () -> value.set(snap(value.peek() + step * times(), min, max, 0))).width(24).height(24).enabled(v < max);
        });
        return row;
    }

    private static int times() { return net.minecraft.client.gui.screens.Screen.hasShiftDown() ? 10 : 1; }

    /** 红绿蓝三个数，横着拖标签改值。{@code locked} 打开时三个一起按比例变，不要锁就传 null。 */
    public static Build.NodeBuilder vec3(Build ui, UiState<Double> x, UiState<Double> y, UiState<Double> z, double min, double max, double step, @Nullable UiState<Boolean> locked) {
        var row = ui.row().gap(4).center();
        List<UiState<Double>> all = List.of(x, y, z);
        row.build(() -> {
            boolean lock = locked != null && Boolean.TRUE.equals(locked.get());
            for (int i = 0; i < 3; i++) {
                var me = all.get(i);
                int color = new int[]{0xFFE5686A, 0xFF5FBF8A, 0xFF6C9EF8}[i];
                String name = "XYZ".substring(i, i + 1);
                double[] from = new double[4];
                Consumer<Double> put = to -> {
                    double base = from[all.indexOf(me)];
                    for (int k = 0; k < 3; k++) {
                        if (all.get(k) == me) me.set(snap(to, min, max, step));
                        else if (lock) all.get(k).set(snap(base == 0 ? to : from[k] * to / base, min, max, step));
                    }
                };
                Runnable note = () -> { for (int k = 0; k < 3; k++) from[k] = all.get(k).peek(); };
                note.run();
                ui.row().gap(0).center().grow().style(s -> s.basis(Style.Length.px(0))).build(() -> {
                    ui.canvas(p -> {
                        p.box(0, 0, p.w, p.h, new Style().background(Paint.fade(color, p.pressed || p.over(0, 0, p.w, p.h) ? 1f : 0.85f)).radius(4, 0, 0, 4));
                        p.centered(name, p.w / 2, p.h / 2 - 7, p.w, 11, 0xFF101216);
                    }).width(14).height(24).cursor(Cursor.RESIZE_X).onPointer(e -> {
                        if (e.phase() == Pointer.Phase.DOWN) {
                            note.run();
                            from[3] = e.x();
                        } else if (e.phase() == Pointer.Phase.MOVE) put.accept(from[all.indexOf(me)] + (e.x() - from[3]) * (step > 0 ? step : (max - min) / 400) * (e.shift() ? 5 : 0.5));
                        return e.phase() != Pointer.Phase.WHEEL;
                    });
                    ui.numberField(me, min, max, step).grow().minWidth(34).style(s -> s.radius(0, 4, 4, 0).padding(5, 4)).onEvent(e -> {
                        if (e.kind == UiEvent.Kind.CHANGE && lock) put.accept(me.peek());
                    });
                });
            }
            if (locked != null) ui.iconButton(lock ? "lock" : "unlock", () -> locked.set(!lock)).cls("quiet").width(20).height(20).tooltip(tr("lock"));
        });
        return row;
    }

    /** 方框里拖一个点，同时改两个数。右边、上边是大的。 */
    public static Build.NodeBuilder xyPad(Build ui, UiState<Double> x, UiState<Double> y, double minX, double maxX, double minY, double maxY) {
        x.get();
        y.get();
        return ui.canvas(p -> {
            p.box(0, 0, p.w, p.h, 6, p.color("--bg")).frame(0, 0, p.w, p.h, 6, 1, p.color("--line"));
            for (int i = 1; i < 4; i++) p.line(0.6f, p.color("--line"), p.w * i / 4, 3, p.w * i / 4, p.h - 3).line(0.6f, p.color("--line"), 3, p.h * i / 4, p.w - 3, p.h * i / 4);
            float px = 6 + (float) ((x.peek() - minX) / (maxX - minX)) * (p.w - 12), py = p.h - 6 - (float) ((y.peek() - minY) / (maxY - minY)) * (p.h - 12);
            p.line(0.8f, Paint.fade(p.accent(), 0.5f), px, 2, px, p.h - 2).line(0.8f, Paint.fade(p.accent(), 0.5f), 2, py, p.w - 2, py);
            knob(p, px, py, 5.5f, p.accent());
            if (!Float.isNaN(p.mx)) p.tip(number(x.peek()) + ", " + number(y.peek()));
        }).width(96).height(96).cursor(Cursor.CROSS).onPointer(e -> {
            if (!e.held()) return false;
            x.set(minX + Math.clamp((e.x() - 6) / (e.w() - 12), 0f, 1f) * (maxX - minX));
            y.set(maxY - Math.clamp((e.y() - 6) / (e.h() - 12), 0f, 1f) * (maxY - minY));
            return true;
        });
    }

    /** 方向盘，度数从正上方起顺时针，0 到 360。按住 Shift 每 15 度一格。 */
    public static Build.NodeBuilder dial(Build ui, UiState<Double> degrees) {
        degrees.get();
        return ui.canvas(p -> {
            float c = p.w / 2, r = c - 4;
            p.box(0, 0, p.w, p.w, c, p.color("--bg")).frame(0, 0, p.w, p.w, c, 1, p.color("--line"));
            for (int i = 0; i < 24; i++) {
                double a = Math.toRadians(i * 15);
                float in = r - (i % 6 == 0 ? 6 : 3);
                p.line(0.9f, i % 6 == 0 ? p.muted() : p.color("--line"), c + (float) Math.sin(a) * in, c - (float) Math.cos(a) * in, c + (float) Math.sin(a) * r, c - (float) Math.cos(a) * r);
            }
            double a = Math.toRadians(degrees.peek());
            float ex = c + (float) Math.sin(a) * (r - 9), ey = c - (float) Math.cos(a) * (r - 9);
            p.line(2, p.accent(), c, c, ex, ey);
            knob(p, ex, ey, 4.5f, p.accent());
            p.dot(c, c, 2.5f, p.text());
            if (!Float.isNaN(p.mx)) p.tip(number(degrees.peek()) + "°");
        }).width(72).height(72).cursor(Cursor.CROSS).onPointer(e -> {
            if (!e.held()) return false;
            double d = (Math.toDegrees(Math.atan2(e.x() - e.w() / 2, e.w() / 2 - e.y())) + 360) % 360;
            degrees.set(e.shift() ? Math.round(d / 15) * 15 % 360.0 : d);
            return true;
        });
    }

    // ---- 看数据 ----

    /** 圆形仪表。{@code warn} 以上变黄、{@code bad} 以上变红，不要就写很大的数。 */
    public static Build.NodeBuilder gauge(Build ui, String title, String unit, double value, double min, double max, double warn, double bad) {
        return ui.canvas(p -> {
            float c = p.w / 2, r = c - 6;
            float part = (float) Math.clamp((value - min) / (max - min), 0, 1);
            int color = value >= bad ? p.color("--bad") : value >= warn ? p.color("--warn") : p.accent();
            p.arc(c, c, r, 6, -130, 130, p.color("--surface-hover")).arc(c, c, r, 6, -130, -130 + 260 * part, color);
            for (float d : new float[]{-130, -130 + 260 * part}) p.dot(c + (float) Math.sin(Math.toRadians(d)) * r, c - (float) Math.cos(Math.toRadians(d)) * r, 3, part > 0 ? color : p.color("--surface-hover"));
            p.dot(c + (float) Math.sin(Math.toRadians(130)) * r, c - (float) Math.cos(Math.toRadians(130)) * r, 3, part >= 1 ? color : p.color("--surface-hover"));
            p.centered(number(value), c, c - 13, r * 1.6f, 20, p.text());
            p.centered(unit, c, c + 9, r * 1.4f, 11, p.muted());
            p.centered(title, c, p.w - 15, p.w, 11, p.muted());
        }).width(88).height(88);
    }

    public record Series(String name, float[] values, int argb) {}

    /** 折线图，鼠标指着哪就读哪的数。各条线点数可以不一样，都拉满整个宽度。 */
    public static Build.NodeBuilder plot(Build ui, String title, float min, float max, Series... series) {
        float span = Math.max(1e-4f, max - min);
        return ui.canvas(p -> {
            p.box(0, 0, p.w, p.h, 6, p.color("--bg")).frame(0, 0, p.w, p.h, 6, 1, p.color("--line"));
            float left = 8, top = 21, wide = p.w - 16, high = p.h - 28;
            if (title != null && !title.isEmpty()) p.text(title, left, 3, p.w - 60, 11, p.muted());
            for (int i = 0; i <= 2; i++) p.line(0.5f, p.color("--line"), left, top + high * i / 2, left + wide, top + high * i / 2);
            boolean read = p.over(left, top, wide, high);
            var said = new StringBuilder();
            float right = p.w - 8;
            for (var s : series) {
                int n = s.values.length;
                if (n < 2) continue;
                float[] xy = new float[n * 2];
                for (int i = 0; i < n; i++) {
                    xy[i * 2] = left + wide * i / (n - 1);
                    xy[i * 2 + 1] = top + (1 - Math.clamp((s.values[i] - min) / span, 0f, 1f)) * high;
                }
                int soft = Paint.fade(s.argb, series.length > 1 ? 0.12f : 0.28f), none = s.argb & 0xFFFFFF;
                for (int i = 0; i + 3 < xy.length; i += 2) p.triangle(xy[i], xy[i + 1], soft, xy[i], top + high, none, xy[i + 2], top + high, none).triangle(xy[i], xy[i + 1], soft, xy[i + 2], top + high, none, xy[i + 2], xy[i + 3], soft);
                p.line(1.5f, s.argb, xy);
                int at = read ? Math.round((p.mx - left) / wide * (n - 1)) : n - 1;
                if (read) {
                    p.dot(xy[at * 2], xy[at * 2 + 1], 3, s.argb);
                    said.append(said.isEmpty() ? "" : "\n").append(s.name).append("  ").append(number(s.values[at]));
                }
                String v = number(s.values[at]);
                right -= Paint.width(v, 11);
                p.text(v, right, 3, 60, 11, series.length > 1 ? s.argb : p.text());
                right -= 8;
            }
            if (read) {
                p.line(0.8f, p.muted(), p.mx, top, p.mx, top + high);
                p.tip(said.toString());
            }
        }).minWidth(160).minHeight(64);
    }

    /** 雷达图。每组的值从 0 到 1，个数和 {@code axes} 一样。 */
    public static Build.NodeBuilder radar(Build ui, List<String> axes, Series... series) {
        int n = axes.size();
        return ui.canvas(p -> {
            float cx = p.w / 2, cy = p.h / 2 + 2, r = Math.min(p.w / 2 - 26, p.h / 2 - 15);
            float[] sx = new float[n + 1], sy = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                sx[i] = (float) Math.sin(Math.PI * 2 * i / n);
                sy[i] = -(float) Math.cos(Math.PI * 2 * i / n);
            }
            for (int ring = 1; ring <= 4; ring++) {
                float[] xy = new float[n * 2 + 2];
                for (int i = 0; i <= n; i++) {
                    xy[i * 2] = cx + sx[i] * r * ring / 4;
                    xy[i * 2 + 1] = cy + sy[i] * r * ring / 4;
                }
                p.line(0.7f, p.color("--line"), xy);
            }
            for (int i = 0; i < n; i++) p.line(0.7f, p.color("--line"), cx, cy, cx + sx[i] * r, cy + sy[i] * r);
            for (var s : series) {
                float[] xy = new float[n * 2 + 2];
                for (int i = 0; i <= n; i++) {
                    float v = Math.clamp(s.values[i % n], 0f, 1f) * r;
                    xy[i * 2] = cx + sx[i] * v;
                    xy[i * 2 + 1] = cy + sy[i] * v;
                }
                int fill = Paint.fade(s.argb, 0.25f);
                for (int i = 0; i < n; i++) p.triangle(cx, cy, fill, xy[i * 2], xy[i * 2 + 1], fill, xy[i * 2 + 2], xy[i * 2 + 3], fill);
                p.line(1.5f, s.argb, xy);
            }
            for (int i = 0; i < n; i++) p.centered(axes.get(i), cx + sx[i] * (r + 15), cy + sy[i] * (r + 9) - 7, 60, 11, p.muted());
        }).width(160).height(140);
    }

    public record Part(String name, double value, int argb) {}

    /** 一条横的，按占比分段，下面带图例。 */
    public static Build.NodeBuilder stackedBar(Build ui, Part... parts) {
        double sum = 0;
        for (var q : parts) sum += Math.max(0, q.value);
        double total = Math.max(1e-9, sum);
        var all = ui.column().gap(4);
        all.build(() -> {
            ui.canvas(p -> {
                float x = 0;
                for (var q : parts) {
                    float wide = (float) (Math.max(0, q.value) / total) * p.w;
                    p.box(x, 0, Math.max(0, wide - 1.5f), p.h, 3, q.argb);
                    if (p.over(x, 0, wide, p.h)) p.tip(q.name + "  " + number(q.value) + "  (" + number(q.value / total * 100) + "%)");
                    x += wide;
                }
            }).height(12).widthPercent(100);
            ui.row().wrap().gap(8).build(() -> {
                for (var q : parts) ui.row().gap(4).center().build(() -> {
                    ui.canvas(p -> p.dot(4, 4, 3.5f, q.argb)).width(8).height(8);
                    ui.text(q.name).muted().fontSize(11);
                });
            });
        });
        return all;
    }

    /** 热力图，{@code values} 按行排，从 0 到 1。{@code name} 给出某一格的提示。 */
    public static Build.NodeBuilder heatmap(Build ui, int columns, float[] values, int cold, int hot, java.util.function.IntFunction<String> name) {
        int rows = (values.length + columns - 1) / columns;
        return ui.canvas(p -> {
            float cw = p.w / columns, ch = p.h / rows;
            for (int i = 0; i < values.length; i++) {
                float x = i % columns * cw, y = i / columns * ch;
                int c = Paint.mix(cold, hot, values[i]);
                p.shape(c, x, y, x, y + ch - 0.6f, x + cw - 0.6f, y + ch - 0.6f, x + cw - 0.6f, y);
            }
            if (Float.isNaN(p.mx) || p.mx < 0 || p.my < 0) return;
            int i = (int) (p.mx / cw) + (int) (p.my / ch) * columns;
            if (p.mx >= p.w || i >= values.length) return;
            p.frame(i % columns * cw - 0.5f, i / columns * ch - 0.5f, cw + 0.5f, ch + 0.5f, 1, 1, p.text());
            p.tip(name.apply(i));
        }).minHeight(rows * 8).minWidth(columns * 8);
    }

    /** 火焰图的一条，{@code children} 的和不超过自己。 */
    public record Frame(String name, double value, List<Frame> children) {}

    /** 火焰图：越宽越耗时，点一条放大它，点最上面那条回去。{@code zoom} 里放正在看的那条，null 是全部。 */
    public static Build.NodeBuilder flame(Build ui, Frame all, UiState<Frame> zoom, String unit) {
        var top = zoom.get() == null ? all : zoom.get();
        return ui.canvas(p -> flame(p, top, all, unit, 0, 0, p.w)).minHeight(depth(top) * 17f).widthPercent(100).cursor(Cursor.HAND).onPointer(e -> {
            if (e.phase() != Pointer.Phase.DOWN) return e.phase() != Pointer.Phase.WHEEL;
            var hit = flameAt(top, e.x(), (int) (e.y() / 17), 0, e.w());
            zoom.set(hit == null || hit == top ? null : hit);
            return true;
        });
    }

    private static int depth(Frame f) {
        int d = 0;
        for (var c : f.children) d = Math.max(d, depth(c));
        return d + 1;
    }

    private static void flame(Paint p, Frame f, Frame all, String unit, int row, float x, float w) {
        if (w < 0.8f) return;
        boolean over = p.over(x, row * 17, w, 16);
        int c = Paint.mix(0xFFE0B050, 0xFFE5686A, (f.name.hashCode() & 255) / 255f);
        p.box(x, row * 17, Math.max(0.8f, w - 1), 16, 2.5f, over ? Paint.mix(c, 0xFFFFFFFF, 0.3f) : c);
        if (w > 22) p.text(f.name, x + 4, row * 17 + 1, w - 8, 11, 0xFF1A1210);
        if (over) p.tip(f.name + "  " + number(f.value) + unit + "  (" + number(f.value / Math.max(1e-9, all.value) * 100) + "%)");
        for (var k : f.children) {
            float wide = (float) (k.value / Math.max(1e-9, f.value)) * w;
            flame(p, k, all, unit, row + 1, x, wide);
            x += wide;
        }
    }

    private static @Nullable Frame flameAt(Frame f, float px, int row, float x, float w) {
        if (px < x || px >= x + w) return null;
        if (row == 0) return f;
        for (var k : f.children) {
            float wide = (float) (k.value / Math.max(1e-9, f.value)) * w;
            var hit = flameAt(k, px, row - 1, x, wide);
            if (hit != null) return hit;
            x += wide;
        }
        return null;
    }

    // ---- 动画、空间 ----

    /** 序列帧：把贴图切成 {@code columns × rows} 格，按 {@code fps} 播。 */
    public static Build.NodeBuilder flipbook(Build ui, ResourceLocation texture, int columns, int rows, int frames, double fps) {
        return ui.canvas(p -> {
            p.checker(0, 0, p.w, p.h, 6);
            int f = (int) (p.seconds * fps) % Math.max(1, frames);
            float u = f % columns / (float) columns, v = f / columns / (float) rows;
            p.image(texture, 0, 0, p.w, p.h, u, v, u + 1f / columns, v + 1f / rows);
            p.frame(0, 0, p.w, p.h, 4, 1, p.color("--line"));
            p.tip(f + 1 + " / " + frames);
        }).width(72).height(72);
    }

    /** 三根轴的视角球：拖着转，点一头直接正对那个方向。角度和游戏里的朝向一样。 */
    public static Build.NodeBuilder gizmo(Build ui, UiState<Float> yaw, UiState<Float> pitch) {
        yaw.get();
        pitch.get();
        float[] from = new float[5];
        return ui.canvas(p -> {
            float c = p.w / 2, r = c - 9;
            if (!Float.isNaN(p.mx)) p.dot(c, c, c - 1, Paint.fade(p.text(), 0.08f));
            var ends = axes(yaw.peek(), pitch.peek());
            for (float[] a : ends) {
                float x = c + a[0] * r, y = c - a[1] * r;
                int color = Paint.mix(new int[]{0xFFE5686A, 0xFF5FBF8A, 0xFF6C9EF8}[(int) a[3] / 2], p.color("--surface"), a[2] < 0 ? 0.45f : 0f);
                boolean plus = (int) a[3] % 2 == 0, over = Math.hypot(p.mx - x, p.my - y) < 7;
                if (plus) p.line(1.8f, color, c, c, x, y);
                p.dot(x, y, over ? 7 : 6, plus ? color : Paint.fade(color, 0.35f));
                if (!plus) p.ring(x, y, 5.5f, 1, color);
                if (plus || over) p.centered((plus ? "" : "-") + "XYZ".charAt((int) a[3] / 2), x, y - 7, 14, 11, 0xFF101216);
            }
        }).width(72).height(72).cursor(Cursor.HAND).onPointer(e -> {
            float c = e.w() / 2, r = c - 9;
            switch (e.phase()) {
                case DOWN -> {
                    from[0] = e.x();
                    from[1] = e.y();
                    from[2] = yaw.peek();
                    from[3] = pitch.peek();
                    from[4] = 0;
                }
                case MOVE -> {
                    if (from[4] == 0 && Math.hypot(e.x() - from[0], e.y() - from[1]) < 3) return true;
                    from[4] = 1;
                    yaw.set(Math.round((from[2] + (e.x() - from[0]) * 1.5f) * 10) / 10f);
                    pitch.set(Math.clamp(from[3] + (e.y() - from[1]) * 1.5f, -90f, 90f));
                }
                case UP -> {
                    if (from[4] == 0) for (float[] a : axes(yaw.peek(), pitch.peek()).reversed()) if (Math.hypot(e.x() - c - a[0] * r, e.y() - c + a[1] * r) < 8) {
                        int k = (int) a[3];   // 站到那根轴上往回看
                        yaw.set(switch (k) { case 0 -> 90f; case 1 -> -90f; case 4 -> 180f; case 5 -> 0f; default -> yaw.peek(); });
                        pitch.set(k == 2 ? 90f : k == 3 ? -90f : 0f);
                        break;
                    }
                }
                default -> { return false; }
            }
            return true;
        });
    }

    /** 六个轴头在屏幕上的位置：右、上、朝向自己多少、第几个（+X -X +Y -Y +Z -Z），远的在前。 */
    private static List<float[]> axes(float yaw, float pitch) {
        double y = Math.toRadians(yaw), q = Math.toRadians(pitch);
        double fx = -Math.sin(y) * Math.cos(q), fy = -Math.sin(q), fz = Math.cos(y) * Math.cos(q);   // 看的方向
        double rx = -Math.cos(y), rz = -Math.sin(y);                                                   // 右手边
        double ux = -Math.sin(y) * Math.sin(q), uy = Math.cos(q), uz = Math.cos(y) * Math.sin(q);
        var out = new ArrayList<float[]>();
        double[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int i = 0; i < 6; i++) {
            double[] d = dirs[i];
            out.add(new float[]{(float) (d[0] * rx + d[2] * rz), (float) (d[0] * ux + d[1] * uy + d[2] * uz), -(float) (d[0] * fx + d[1] * fy + d[2] * fz), i});
        }
        out.sort((a, b) -> Float.compare(a[2], b[2]));
        return out;
    }

    // ---- 录入 ----

    /** 标签：打字回车加一个，空着按退格删最后一个，点叉删掉。{@code known} 是可以补全的。 */
    public static Build.NodeBuilder tags(Build ui, UiState<List<String>> tags, UiState<String> draft, List<String> known) {
        Consumer<String> add = t -> {
            String s = t.strip();
            if (!s.isEmpty() && !tags.peek().contains(s)) tags.update(l -> {
                var next = new ArrayList<>(l);
                next.add(s);
                return List.copyOf(next);
            });
            draft.set("");
        };
        Consumer<String> drop = t -> tags.update(l -> l.stream().filter(s -> !s.equals(t)).toList());
        var all = ui.column().gap(4);
        all.build(() -> {
            ui.row().wrap().gap(4).center().build(() -> {
                for (String t : tags.get()) ui.row().key(t).cls("chip").gap(2).center().build(() -> {
                    ui.text(t).plain().fontSize(11);
                    ui.iconButton("close", () -> drop.accept(t)).cls("quiet").width(14).height(14).style(s -> s.minHeight(14).padding(0));
                });
                ui.textField(draft).key("").minWidth(70).grow().placeholder(Component.translatable("ui.gdynworld.widget.add_tag")).onEvent(e -> {
                    if (e.kind != UiEvent.Kind.KEY_DOWN) return;
                    if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                        add.accept(draft.peek());
                        e.preventDefault();
                    } else if (e.keyCode == GLFW.GLFW_KEY_BACKSPACE && draft.peek().isEmpty() && !tags.peek().isEmpty()) {
                        drop.accept(tags.peek().getLast());
                        e.preventDefault();
                    }
                });
            });
            String typed = draft.get();
            if (typed.isBlank()) return;
            var fit = known.stream().filter(k -> !tags.peek().contains(k) && UiCommand.fuzzyScore(typed, k) > 0).limit(6).toList();
            if (!fit.isEmpty()) ui.row().wrap().gap(4).build(() -> {
                for (String k : fit) ui.button(k, () -> add.accept(k)).key(k).cls("quiet").height(18).style(s -> s.minHeight(18).padding(6, 1)).fontSize(11);
            });
        });
        return all;
    }

    /** 录一个快捷键：点一下再按键。Esc 不改，退格清掉。和游戏里别的键撞了会说。 */
    public static Build.NodeBuilder keybind(Build ui, UiState<KeyChord> chord, UiState<Boolean> listening) {
        var all = ui.column().gap(2);
        all.build(() -> {
            boolean on = listening.get();
            var now = chord.get();
            var b = ui.button(on ? tr("press_key") : now.key() < 0 ? tr("no_key") : now.label(), () -> listening.set(!on)).minWidth(96);
            if (on) b.cls("grab-keys").cls("primary");
            b.onEvent(e -> {
                if (!listening.peek()) return;
                if (e.kind == UiEvent.Kind.FOCUS_OUT) listening.set(false);
                if (e.kind != UiEvent.Kind.KEY_DOWN) return;
                e.preventDefault();
                if (e.keyCode >= GLFW.GLFW_KEY_LEFT_SHIFT && e.keyCode <= GLFW.GLFW_KEY_RIGHT_SUPER) return;   // 只按着修饰键，等真正的键
                if (e.keyCode == GLFW.GLFW_KEY_BACKSPACE) chord.set(KeyChord.NONE);
                else if (e.keyCode != GLFW.GLFW_KEY_ESCAPE) chord.set(new KeyChord(e.keyCode, e.modifiers & 7));
                listening.set(false);
            });
            String clash = now.clash();
            if (clash != null) ui.text(tr("key_clash", clash)).fontSize(11).style(s -> s.colorVar = "--warn");
        });
        return all;
    }

    // ---- 摆放 ----

    /** 面包屑，点哪层回哪层。 */
    public static Build.NodeBuilder breadcrumb(Build ui, List<String> parts, IntConsumer onPick) {
        var row = ui.row().gap(1).center();
        row.build(() -> {
            for (int i = 0; i < parts.size(); i++) {
                int at = i;
                if (i > 0) ui.icon("chevron_right").muted().width(12).height(12);
                if (i == parts.size() - 1) ui.text(parts.get(i)).plain().ellipsis();
                else ui.button(parts.get(i), () -> onPick.accept(at)).plain().cls("quiet").height(20).style(s -> s.minHeight(20).padding(5, 2));
            }
        });
        return row;
    }

    /** 从右边滑出来的一栏，放在窗口最外层里最后写。Esc 或叉关掉。 */
    public static void drawer(Build ui, UiState<Boolean> open, String title, float width, Runnable content) {
        if (!Boolean.TRUE.equals(open.get())) return;
        ui.column().key("drawer").cls("drawer").cls("layer").width(width).heightPercent(100).padding(12).gap(8).enter(width, 0).style(s -> {
            s.position(Style.Position.ABSOLUTE).top(0).overflow(Style.Overflow.HIDDEN);
            s.right = Style.Length.px(0);
            s.radius(0, 8, 8, 0);
        }).onEvent(e -> {
            if (e.kind != UiEvent.Kind.KEY_DOWN || e.keyCode != GLFW.GLFW_KEY_ESCAPE) return;
            open.set(false);
            e.preventDefault();
        }).build(() -> {
            ui.row().center().build(() -> {
                ui.text(title).fontSize(16).grow().ellipsis();
                ui.iconButton("close", () -> open.set(false)).cls("quiet");
            });
            ui.scroll().widthPercent(100).grow().gap(8).build(content);
        });
    }

    /** 中间一条竖线左右拖，左边画 {@code before}、右边画 {@code after}。 */
    public static Build.NodeBuilder compare(Build ui, UiState<Float> split, Consumer<Paint> before, Consumer<Paint> after) {
        split.get();
        return ui.canvas(p -> {
            float x = split.peek() * p.w;
            p.clip(0, 0, x, p.h, () -> before.accept(p));
            p.clip(x, 0, p.w - x, p.h, () -> after.accept(p));
            p.line(1.5f, 0xFFFFFFFF, x, 0, x, p.h).dot(x, p.h / 2, 8, 0xFFFFFFFF);
            p.icon("chevron_left", x - 9, p.h / 2 - 5, 10, 0xFF17181C).icon("chevron_right", x - 1, p.h / 2 - 5, 10, 0xFF17181C);
        }).minHeight(60).cursor(Cursor.RESIZE_X).onPointer(e -> {
            if (e.held()) split.set(Math.clamp(e.x() / e.w(), 0f, 1f));
            return e.phase() != Pointer.Phase.WHEEL;
        });
    }

    /** 分步条。做过的打勾，可以点回去。 */
    public static Build.NodeBuilder steps(Build ui, List<String> names, int current, IntConsumer onPick) {
        int n = names.size();
        return ui.canvas(p -> {
            float each = p.w / n;
            for (int i = 0; i < n; i++) {
                float x = each * (i + 0.5f);
                if (i > 0) p.line(1.5f, i <= current ? p.accent() : p.color("--line"), x - each + 13, 10, x - 13, 10);
                if (i <= current) p.dot(x, 10, 9, p.accent()); else p.ring(x, 10, 8.5f, 1.2f, p.color("--line"));
                if (i < current) p.icon("check", x - 6, 4, 12, p.color("--on-accent"));
                else p.centered(String.valueOf(i + 1), x, 3, 20, 11, i == current ? p.color("--on-accent") : p.muted());
                p.centered(names.get(i), x, 21, each - 4, 11, i == current ? p.text() : p.muted());
            }
        }).height(36).widthPercent(100).onPointer(e -> {
            int i = (int) (e.x() / e.w() * n);
            if (e.phase() == Pointer.Phase.DOWN && i < current && i >= 0) onPick.accept(i);
            return e.phase() != Pointer.Phase.WHEEL;
        });
    }
}
