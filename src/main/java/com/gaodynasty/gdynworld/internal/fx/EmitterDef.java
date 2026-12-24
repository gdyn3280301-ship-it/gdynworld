package com.gaodynasty.gdynworld.internal.fx;

import com.gaodynasty.gdynworld.api.ui.Curve;
import com.gaodynasty.gdynworld.api.ui.Gradient;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

/** 组合特效里 {@code emitter} 那一层：读 JSON、查错，放的时候把算式算成 {@link EmitterSpec}。写错时说是哪一项。 */
public final class EmitterDef {
    private record Range(ToDoubleFunction<VfxExpr.Vars> a, ToDoubleFunction<VfxExpr.Vars> b) {
        float min(VfxExpr.Vars v) { return (float) a.applyAsDouble(v); }
        float max(VfxExpr.Vars v) { return (float) b.applyAsDouble(v); }
    }

    private record Stop(float t, ToDoubleFunction<VfxExpr.Vars> rgb, float alpha) {}

    private static final Set<String> FIELDS = Set.of("rate", "burst", "life", "max", "shape", "speed", "gravity", "drag", "turbulence", "collide", "bounce",
            "size", "color", "spin", "render", "texture", "frames", "blend", "soft", "light", "trail", "local", "direction");

    private final Range rate, burst, life, max, speed, gravity, drag, turbulence, bounce, scale, spin, light;
    private final Range angle, radius, trailSeconds, trailWidth;
    private final Range[] box = new Range[3];
    private final EmitterSpec.Shape shape;
    private final EmitterSpec.Collide collide;
    private final EmitterSpec.Render render;
    private final EmitterSpec.Blend blend;
    private final boolean shell, soft, local;
    private final List<Curve.Point> size;
    private final List<Stop> color;
    private final String texture;
    private final int columns, rows;
    /** 往哪边喷：{@code up down forward target}，空的是按 {@link #vector}。 */
    public final String direction;
    public final float[] vector;

    private EmitterDef(JsonObject json) {
        JsonObject o = json.deepCopy();
        o.entrySet().removeIf(e -> e.getValue().isJsonNull());   // 写 null 等于没写
        known(o, FIELDS, "emitter");
        rate = range(o, "rate", 0, 0, 20000);
        burst = range(o, "burst", 0, 0, EmitterSpec.MAX);
        if (!o.has("rate") && !o.has("burst")) throw new IllegalArgumentException("needs rate or burst");
        life = range(o, "life", 1, 0.02, 60);
        max = range(o, "max", 300, 1, EmitterSpec.MAX);
        speed = range(o, "speed", 0, -200, 200);
        gravity = range(o, "gravity", 0, -200, 200);
        drag = range(o, "drag", 0, 0, 50);
        turbulence = range(o, "turbulence", 0, 0, 50);
        bounce = range(o, "bounce", 0.5, 0, 1);
        light = range(o, "light", 0, 0, 1);
        spin = range(o, "spin", 0, -3600, 3600);
        collide = choice(o, "collide", EmitterSpec.Collide.NONE);
        render = choice(o, "render", EmitterSpec.Render.BILLBOARD);
        blend = choice(o, "blend", EmitterSpec.Blend.ALPHA);
        soft = flag(o, "soft");
        local = flag(o, "local");
        texture = field("texture", () -> o.has("texture") ? o.get("texture").getAsString() : "");

        JsonObject s = o.has("shape") && !o.get("shape").isJsonObject() ? new JsonObject() : o.has("shape") ? o.getAsJsonObject("shape") : new JsonObject();
        if (o.has("shape") && !o.get("shape").isJsonObject()) s.add("type", o.get("shape"));
        known(s, Set.of("type", "angle", "radius", "size", "shell"), "shape");
        shape = field("shape", () -> choice(s, "type", EmitterSpec.Shape.POINT));
        angle = field("shape", () -> range(s, "angle", 25, 0, 180));
        radius = field("shape", () -> range(s, "radius", shape == EmitterSpec.Shape.CONE ? 0 : 0.5, 0, 128));
        shell = field("shape", () -> flag(s, "shell"));
        for (int i = 0; i < 3; i++) {
            int at = i;
            box[i] = field("shape.size", () -> {
                JsonElement e = s.has("size") ? s.get("size") : new JsonPrimitive(1);
                return one(e.isJsonArray() ? e.getAsJsonArray().get(at) : e, 0, 128);
            });
        }

        JsonObject curved = o.has("size") && o.get("size").isJsonObject() ? o.getAsJsonObject("size") : null;
        size = field("size", () -> curved == null ? List.of(new Curve.Point(0, 1), new Curve.Point(1, 1)) : curve(curved));
        scale = curved != null ? field("size", () -> range(curved, "scale", 1, 0, 64)) : range(o, "size", 0.2, 0, 64);
        color = field("color", () -> {
            if (!o.has("color")) return List.of(new Stop(0, v -> 0xFFFFFF, 1), new Stop(1, v -> 0xFFFFFF, 0));
            JsonElement e = o.get("color");
            if (!e.isJsonObject()) return List.of(stop(0, e, 1));
            List<Stop> out = new ArrayList<>();
            for (JsonElement k : keys(e.getAsJsonObject().get("gradient"))) {
                JsonArray a = k.getAsJsonArray();
                out.add(stop(time(a), a.get(1), a.size() > 2 ? a.get(2).getAsFloat() : 1));
            }
            out.sort(java.util.Comparator.comparingDouble(Stop::t));
            return List.copyOf(out);
        });
        int[] sheet = field("frames", () -> {
            JsonElement e = o.has("frames") ? o.get("frames") : new JsonPrimitive(1);
            int[] n = e.isJsonArray() ? new int[]{e.getAsJsonArray().get(0).getAsInt(), e.getAsJsonArray().get(1).getAsInt()} : new int[]{1, e.getAsInt()};
            if (n[0] < 1 || n[1] < 1 || n[0] > 64 || n[1] > 64) throw new IllegalArgumentException("must be 1..64");
            return n;
        });
        columns = sheet[0];
        rows = sheet[1];
        JsonElement te = o.get("trail");
        JsonObject t = te != null && te.isJsonObject() ? te.getAsJsonObject() : new JsonObject();
        known(t, Set.of("seconds", "width"), "trail");
        trailSeconds = field("trail", () -> te == null || te.isJsonObject() ? range(t, "seconds", te == null ? 0 : 0.25, 0, 5) : te.getAsBoolean() ? one(new JsonPrimitive(0.25), 0, 5) : one(new JsonPrimitive(0), 0, 5));
        trailWidth = field("trail", () -> range(t, "width", 0.5, 0, 4));
        JsonElement d = o.get("direction");
        direction = field("direction", () -> d == null ? "up" : d.isJsonArray() ? "" : d.getAsString());
        if (!Set.of("", "up", "down", "forward", "target").contains(direction)) throw new IllegalArgumentException("direction: " + direction + " is none of up, down, forward, target, [x, y, z]");
        vector = direction.isEmpty() ? field("direction", () -> new float[]{d.getAsJsonArray().get(0).getAsFloat(), d.getAsJsonArray().get(1).getAsFloat(), d.getAsJsonArray().get(2).getAsFloat()}) : null;
    }

    public static EmitterDef parse(JsonElement o) { return field("emitter", () -> new EmitterDef(o.getAsJsonObject())); }

    /** 算成具体的数。算式算出来的也收进合法范围。 */
    public EmitterSpec resolve(VfxExpr.Vars v) {
        List<Gradient.Stop> stops = color.stream()
                .map(s -> new Gradient.Stop(s.t, Math.round(s.alpha * 255) << 24 | (int) (long) s.rgb.applyAsDouble(v) & 0xFFFFFF)).toList();
        float l0 = clamp(life.min(v), 0.02f, 60), l1 = clamp(life.max(v), 0.02f, 60);
        float deg = (float) (Math.PI / 180);
        return new EmitterSpec(clamp(rate.min(v), 0, 20000), (int) clamp(burst.min(v), 0, EmitterSpec.MAX), Math.min(l0, l1), Math.max(l0, l1),
                (int) clamp(max.min(v), 1, EmitterSpec.MAX), shape, clamp(angle.min(v), 0, 180) * deg, clamp(radius.min(v), 0, 128),
                clamp(box[0].min(v), 0, 128), clamp(box[1].min(v), 0, 128), clamp(box[2].min(v), 0, 128), shell,
                clamp(speed.min(v), -200, 200), clamp(speed.max(v), -200, 200), clamp(gravity.min(v), -200, 200), clamp(drag.min(v), 0, 50),
                clamp(turbulence.min(v), 0, 50), collide, clamp(bounce.min(v), 0, 1), size, clamp(scale.min(v), 0, 64), clamp(scale.max(v), 0, 64), stops,
                clamp(spin.min(v), -3600, 3600) * deg, clamp(spin.max(v), -3600, 3600) * deg, render, texture, columns, rows, blend, soft, clamp(light.min(v), 0, 1),
                clamp(trailSeconds.min(v), 0, 5), clamp(trailWidth.min(v), 0, 4), local);
    }

    // ---- 读 ----

    private static void known(JsonObject o, Set<String> fields, String where) {
        Set<String> odd = new HashSet<>(o.keySet());
        odd.removeAll(fields);
        if (!odd.isEmpty()) throw new IllegalArgumentException(where + " has no field " + odd);
    }

    private static <T> T field(String name, Supplier<T> read) {
        try {
            return read.get();
        } catch (IllegalArgumentException | IllegalStateException | ClassCastException | NullPointerException | IndexOutOfBoundsException | UnsupportedOperationException e) {
            boolean ours = e.getClass() == IllegalArgumentException.class || e instanceof NumberFormatException;
            throw new IllegalArgumentException(name + ": " + (ours && e.getMessage() != null ? e.getMessage() : "wrong type or missing value"));
        }
    }

    /** 不是数（NaN）也收成下限。 */
    private static float clamp(float v, float lo, float hi) { return v >= lo ? Math.min(v, hi) : lo; }

    private static Range range(JsonObject o, String key, double def, double lo, double hi) {
        return field(key, () -> {
            JsonElement e = o.get(key);
            if (e == null) return new Range(VfxExpr.constant(def), VfxExpr.constant(def));
            if (!e.isJsonArray()) return one(e, lo, hi);
            JsonArray a = e.getAsJsonArray();
            if (a.size() != 2) throw new IllegalArgumentException("a range is [min, max]");
            return new Range(one(a.get(0), lo, hi).a, one(a.get(1), lo, hi).a);
        });
    }

    private static Range one(JsonElement e, double lo, double hi) {
        var p = e.getAsJsonPrimitive();
        ToDoubleFunction<VfxExpr.Vars> f;
        if (p.isNumber()) {
            double d = p.getAsDouble();
            if (!(d >= lo && d <= hi)) throw new IllegalArgumentException(d + " is not in " + lo + ".." + hi);
            f = VfxExpr.constant(d);
        } else f = VfxExpr.compile(p.getAsString());
        return new Range(f, f);
    }

    private static boolean flag(JsonObject o, String key) { return field(key, () -> o.has(key) && o.get(key).getAsBoolean()); }

    private static <E extends Enum<E>> E choice(JsonObject o, String key, E def) {
        return field(key, () -> {
            if (!o.has(key)) return def;
            String s = o.get(key).getAsString();
            E[] all = def.getDeclaringClass().getEnumConstants();
            for (E e : all) if (e.name().equalsIgnoreCase(s)) return e;
            throw new IllegalArgumentException(s + " is none of " + java.util.Arrays.toString(all).toLowerCase(Locale.ROOT));
        });
    }

    private static JsonArray keys(JsonElement e) {
        JsonArray a = e.getAsJsonArray();
        if (a.isEmpty() || a.size() > EmitterSpec.KEYS) throw new IllegalArgumentException("needs 1.." + EmitterSpec.KEYS + " keys");
        return a;
    }

    private static float time(JsonArray key) {
        float t = key.get(0).getAsFloat();
        if (!(t >= 0 && t <= 1)) throw new IllegalArgumentException("key time " + t + " is not in 0..1");
        return t;
    }

    /** 圆滑的曲线在这里就取成一串点，客户端只走直线。 */
    private static List<Curve.Point> curve(JsonObject o) {
        known(o, Set.of("curve", "scale", "smooth"), "size");
        List<Curve.Point> pts = new ArrayList<>();
        for (JsonElement e : keys(o.get("curve"))) {
            JsonArray k = e.getAsJsonArray();
            float v = k.get(1).getAsFloat();
            if (!(v >= 0 && v <= 64)) throw new IllegalArgumentException("size " + v + " is not in 0..64");
            pts.add(new Curve.Point(time(k), v));
        }
        var c = new Curve(pts, flag(o, "smooth"));
        if (!c.smooth()) return c.points();
        List<Curve.Point> fine = new ArrayList<>();
        for (int i = 0; i < EmitterSpec.KEYS; i++) fine.add(new Curve.Point(i / (EmitterSpec.KEYS - 1f), c.evaluate(i / (EmitterSpec.KEYS - 1f))));
        return List.copyOf(fine);
    }

    /** {@code "#RRGGBB"}、{@code "#RRGGBBAA"} 或算式（通常就是 {@code "color"}）。 */
    private static Stop stop(float t, JsonElement e, float alpha) {
        if (!(alpha >= 0 && alpha <= 1)) throw new IllegalArgumentException("alpha " + alpha + " is not in 0..1");
        if (e.getAsJsonPrimitive().isNumber()) return new Stop(t, VfxExpr.constant(e.getAsDouble()), alpha);
        String s = e.getAsString();
        if (!s.startsWith("#")) return new Stop(t, VfxExpr.compile(s), alpha);
        if (s.length() != 7 && s.length() != 9) throw new IllegalArgumentException(s + " is not #RRGGBB or #RRGGBBAA");
        long c = Long.parseLong(s.substring(1), 16);
        return s.length() == 9 ? new Stop(t, VfxExpr.constant(c >> 8), alpha * (c & 255) / 255f) : new Stop(t, VfxExpr.constant(c), alpha);
    }
}
