package com.gaodynasty.gdynworld.internal.sound;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * 一个声音事件（{@code .sound.json}）：放哪些采样、多响、多远、受哪些参数影响。写法见脚本手册「声音」。只管数据，不碰游戏。
 */
public final class SoundDef {
    /** 随时可用的参数：离耳朵几格、放了几秒。 */
    public static final String DISTANCE = "distance", TIME = "time";

    /** 一个数，可以跟着参数沿折线变；几个写成数组就相乘。 */
    public record Value(float base, List<Curve> curves) {
        public static final Value ONE = new Value(1, List.of());

        public float at(ToDoubleFunction<String> params) {
            float v = base;
            for (Curve c : curves) v *= c.at((float) params.applyAsDouble(c.by));
            return v;
        }

        static Value of(@Nullable JsonElement e, float def) {
            if (e == null) return new Value(def, List.of());
            if (e.isJsonPrimitive()) return new Value(e.getAsFloat(), List.of());
            List<Curve> all = new ArrayList<>();
            float base = 1;
            for (JsonElement one : e.isJsonArray() ? e.getAsJsonArray() : List.of(e)) {
                if (one.isJsonPrimitive()) base *= one.getAsFloat();
                else all.add(Curve.of(one.getAsJsonObject()));
            }
            return new Value(base, List.copyOf(all));
        }
    }

    public record Curve(String by, float[] x, float[] y) {
        public float at(float v) {
            if (v <= x[0]) return y[0];
            for (int i = 1; i < x.length; i++) if (v <= x[i]) return y[i - 1] + (y[i] - y[i - 1]) * (v - x[i - 1]) / Math.max(1e-6F, x[i] - x[i - 1]);
            return y[y.length - 1];
        }

        static Curve of(JsonObject o) {
            if (!o.has("by") || !o.has("curve")) throw new IllegalArgumentException("a curve needs \"by\" and \"curve\"");
            JsonArray a = o.getAsJsonArray("curve");
            if (a.isEmpty()) throw new IllegalArgumentException("empty curve");
            float[] x = new float[a.size()], y = new float[x.length];
            for (int i = 0; i < x.length; i++) {
                x[i] = a.get(i).getAsJsonArray().get(0).getAsFloat();
                y[i] = a.get(i).getAsJsonArray().get(1).getAsFloat();
                if (i > 0 && x[i] < x[i - 1]) throw new IllegalArgumentException("curve points must go left to right");
            }
            return new Curve(o.get("by").getAsString(), x, y);
        }
    }

    /** 一条采样：声音 ID（原版的、脚本包的），或者现场合成的。 */
    public record Sample(String id, @Nullable Synth synth, float volume, float pitch, int weight) {
        static Sample of(JsonElement e) {
            if (e.isJsonPrimitive()) return new Sample(e.getAsString(), null, 1, 1, 1);
            JsonObject o = e.getAsJsonObject();
            Synth synth = o.has("synth") ? Synth.of(o.get("synth")) : null;
            if (synth == null && !o.has("sound")) throw new IllegalArgumentException("a sample needs \"sound\" or \"synth\"");
            return new Sample(synth == null ? o.get("sound").getAsString() : "synth", synth, num(o, "volume", 1), num(o, "pitch", 1), Math.max(1, (int) num(o, "weight", 1)));
        }
    }

    /** 颗粒：采样是从低到高录的一段，按 {@code at}（0～1）在里面取一小片一小片叠着放，变快慢不变调。 */
    public record Grain(Value at, float size) {}

    public record Layer(List<Sample> samples, Value volume, Value pitch, Value high, float delay, @Nullable Boolean loop, @Nullable Grain grain) {
        static Layer of(JsonObject o) {
            List<Sample> all = new ArrayList<>();
            JsonElement s = o.get("samples");
            if (s == null) throw new IllegalArgumentException("a layer needs \"samples\"");
            if (s.isJsonArray()) s.getAsJsonArray().forEach(e -> all.add(Sample.of(e)));
            else all.add(Sample.of(s));
            if (all.isEmpty()) throw new IllegalArgumentException("no samples");
            Grain grain = o.has("grain") ? new Grain(Value.of(o.getAsJsonObject("grain").get("at"), 0), Math.clamp(num(o.getAsJsonObject("grain"), "size", 0.06F), 0.02F, 0.3F)) : null;
            return new Layer(List.copyOf(all), Value.of(o.get("volume"), 1), Value.of(o.get("pitch"), 1), Value.of(o.get("high"), 1), num(o, "delay", 0),
                    o.has("loop") ? o.get("loop").getAsBoolean() : null, grain);
        }
    }

    public record Param(float min, float max, float start, float smooth) {}

    /** 放的时候把别的总线压低。 */
    public record Duck(String bus, float to, float high, float attack, float release) {}

    public final List<Layer> layers;
    public final Map<String, Param> params;
    public final Value volume, pitch, high;
    public final float volumeJitter, pitchJitter, near, far, cooldown, loud;
    public final int limit, priority;
    public final String bus, falloff;
    public final boolean loop, travel, spatial;
    /** 没有定义、直接放一个声音的。 */
    public boolean plain;
    public final @Nullable Duck duck;
    public final @Nullable String subtitle;

    private SoundDef(JsonObject o) {
        List<Layer> all = new ArrayList<>();
        if (o.has("layers")) {
            int i = 0;
            for (JsonElement e : o.getAsJsonArray("layers")) {
                i++;
                if (e.getAsJsonObject().has("off") && e.getAsJsonObject().get("off").getAsBoolean()) continue;
                try {
                    all.add(Layer.of(e.getAsJsonObject()));
                } catch (RuntimeException x) {
                    throw new IllegalArgumentException("layer " + i + ": " + x.getMessage());
                }
            }
        } else {
            JsonObject one = new JsonObject();
            for (String k : List.of("samples", "grain")) if (o.has(k)) one.add(k, o.get(k));
            all.add(Layer.of(one));
        }
        layers = List.copyOf(all);
        Map<String, Param> p = new LinkedHashMap<>();
        if (o.has("params")) o.getAsJsonObject("params").entrySet().forEach(e -> {
            JsonObject v = e.getValue().getAsJsonObject();
            float min = num(v, "min", 0), max = num(v, "max", 1);
            p.put(e.getKey(), new Param(min, max, num(v, "default", min), num(v, "smooth", 0)));
        });
        params = java.util.Collections.unmodifiableMap(p);
        volume = Value.of(o.get("volume"), 1);
        pitch = Value.of(o.get("pitch"), 1);
        high = Value.of(o.get("high"), 1);
        JsonObject j = o.has("jitter") ? o.getAsJsonObject("jitter") : new JsonObject();
        volumeJitter = num(j, "volume", 0);
        pitchJitter = num(j, "pitch", 0);
        JsonArray d = o.has("distance") && o.get("distance").isJsonArray() ? o.getAsJsonArray("distance") : null;
        near = d == null ? 1 : d.get(0).getAsFloat();
        far = Math.max(near + 0.1F, d == null ? num(o, "distance", 16) : d.get(1).getAsFloat());
        falloff = text(o, "falloff", "smooth");
        if (!List.of("smooth", "linear", "none").contains(falloff)) throw new IllegalArgumentException("falloff is smooth, linear or none");
        cooldown = num(o, "cooldown", 0);
        limit = Math.max(1, (int) num(o, "limit", 8));
        priority = (int) num(o, "priority", 50);
        loud = num(o, "loud", 65);
        bus = text(o, "bus", "world");
        loop = o.has("loop") && o.get("loop").getAsBoolean();
        travel = o.has("travel") && o.get("travel").getAsBoolean();
        spatial = !o.has("spatial") || o.get("spatial").getAsBoolean();
        subtitle = o.has("subtitle") ? o.get("subtitle").getAsString() : null;
        if (o.has("duck")) {
            JsonObject k = o.getAsJsonObject("duck");
            duck = new Duck(text(k, "bus", "ambient"), num(k, "to", 0.4F), num(k, "high", 1), num(k, "attack", 0.05F), num(k, "release", 0.6F));
        } else duck = null;
    }

    /** 写错了抛 {@link IllegalArgumentException}，说清楚哪里。 */
    public static SoundDef parse(JsonObject o) {
        try {
            return new SoundDef(o);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("wrong value type: " + e.getMessage(), e);
        }
    }

    /** 没写 {@code .sound.json} 的单个声音：和原版一样线性衰减，{@code 16 × 音量} 格。 */
    public static SoundDef plain(String id, float volume, String bus) {
        JsonObject o = new JsonObject();
        o.addProperty("samples", id);
        o.addProperty("bus", bus);
        o.addProperty("falloff", "linear");
        o.addProperty("limit", 32);
        JsonArray d = new JsonArray();
        d.add(0);
        d.add(16 * Math.max(1, volume));
        o.add("distance", d);
        SoundDef def = new SoundDef(o);
        def.plain = true;
        return def;
    }

    /** 隔这么远还剩几成。 */
    public float falloff(double distance) {
        if (falloff.equals("none") || !spatial) return 1;
        float t = (float) Math.clamp((distance - near) / (far - near), 0, 1);
        if (falloff.equals("linear")) return 1 - t;
        // 近处像真的一样按倍数减，到头平滑归零
        float real = near / Math.max(near, (float) Math.min(distance, far));
        return (0.35F * real + 0.65F * (1 - t)) * (1 - t);
    }

    private static float num(JsonObject o, String key, float def) {
        return o.has(key) ? o.get(key).getAsFloat() : def;
    }

    private static String text(JsonObject o, String key, String def) {
        return o.has(key) ? o.get(key).getAsString() : def;
    }
}
