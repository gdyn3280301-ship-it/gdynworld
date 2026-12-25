package com.gaodynasty.gdynworld.internal.sound;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 现场合成的声音：按钮、激光、警报、摩擦声。写在声音事件的采样里（{@code "synth": {…}}，几段叠着写成数组），不用音频文件。
 * 同样的参数每次出来一样。
 */
public record Synth(List<Voice> voices) {
    public static final int RATE = 44100;

    /**
     * @param wave sine / square / saw / triangle / noise（白）/ rumble（低沉的）
     * @param freq 开头的音高，{@code to} 是结尾的
     * @param attack 渐强几秒，{@code hold} 保持几秒，剩下的时间衰减，{@code curve} 越大掉得越快
     * @param cutoff 只留这以下的频率，{@code cutoffTo} 是结尾的；{@code low} 只留这以上的
     * @param ring 在 cutoff 附近多响，0～1
     */
    public record Voice(String wave, float freq, float to, float seconds, float start, float volume, float attack, float hold, float curve, float cutoff, float cutoffTo, float low, float ring,
                        float vibrato, float vibratoDepth, float fm, float fmDepth, float drive, int crush, boolean loop, int seed) {}

    static final List<String> WAVES = List.of("sine", "square", "saw", "triangle", "noise", "rumble");

    static Synth of(JsonElement e) {
        List<Voice> all = new ArrayList<>();
        for (JsonElement one : e.isJsonArray() ? e.getAsJsonArray() : List.of(e)) all.add(voice(one.getAsJsonObject()));
        if (all.isEmpty()) throw new IllegalArgumentException("empty synth");
        return new Synth(List.copyOf(all));
    }

    private static Voice voice(JsonObject o) {
        String wave = o.has("wave") ? o.get("wave").getAsString() : "sine";
        if (!WAVES.contains(wave)) throw new IllegalArgumentException("wave is one of " + WAVES);
        float freq = num(o, "freq", 440), cutoff = num(o, "cutoff", 20000);
        return new Voice(wave, freq, num(o, "to", freq), Math.clamp(num(o, "seconds", 0.3F), 0.01F, 10), Math.clamp(num(o, "start", 0), 0, 10), num(o, "volume", 0.7F), num(o, "attack", 0.005F), num(o, "hold", 0),
                num(o, "curve", 4), cutoff, num(o, "cutoffTo", cutoff), num(o, "low", 0), Math.clamp(num(o, "ring", 0), 0, 0.97F), num(o, "vibrato", 0), num(o, "vibratoDepth", 0), num(o, "fm", 0), num(o, "fmDepth", 0),
                num(o, "drive", 0), (int) num(o, "crush", 0), o.has("loop") && o.get("loop").getAsBoolean(), (int) num(o, "seed", 1));
    }

    private static float num(JsonObject o, String key, float def) {
        return o.has(key) ? o.get(key).getAsFloat() : def;
    }

    public Pcm render() {
        float length = 0;
        for (Voice v : voices) length = Math.max(length, v.start + v.seconds);
        double[] mix = new double[(int) (length * RATE)];
        for (Voice v : voices) add(mix, v);
        double peak = 0;
        for (double d : mix) peak = Math.max(peak, Math.abs(d));
        double gain = 32000 / Math.max(1, peak);
        short[] out = new short[mix.length];
        for (int i = 0; i < out.length; i++) out[i] = Pcm.clip(mix[i] * gain);
        return new Pcm(out, 1, RATE);
    }

    private static void add(double[] mix, Voice v) {
        int from = (int) (v.start * RATE), n = Math.min((int) (v.seconds * RATE), mix.length - from);
        int over = v.loop ? Math.min(n / 3, RATE / 5) : 0;   // 循环的多算一截，叠到开头上
        double[] own = new double[n + over];
        Random random = new Random(v.seed);
        double phase = 0, mod = 0, brown = 0, low = 0, band = 0, under = 0, was = 0;
        for (int i = 0; i < own.length; i++) {
            double t = Math.min(1, (double) i / n), sec = (double) i / RATE;
            double f = v.freq * Math.pow(Math.max(1e-3, v.to) / Math.max(1e-3, v.freq), t) * (1 + v.vibratoDepth * Math.sin(2 * Math.PI * v.vibrato * sec));
            mod += v.fm * f / RATE;
            phase += f * (1 + v.fmDepth * Math.sin(2 * Math.PI * mod)) / RATE;
            double p = phase - Math.floor(phase), white = random.nextDouble() * 2 - 1;
            double s = switch (v.wave) {
                case "square" -> p < 0.5 ? 0.7 : -0.7;
                case "saw" -> 1.4 * p - 0.7;
                case "triangle" -> 4 * Math.abs(p - 0.5) - 1;
                case "noise" -> white;
                case "rumble" -> (brown = brown * 0.985 + white * 0.12);
                default -> Math.sin(2 * Math.PI * p);
            };
            if (v.drive > 0) s = Math.tanh(s * (1 + v.drive * 8));
            double cut = v.cutoff * Math.pow(Math.max(20, v.cutoffTo) / Math.max(20, v.cutoff), t);
            if (cut < 19000) {
                double g = 2 * Math.sin(Math.PI * Math.min(cut, 7000) / RATE), q = 1 - v.ring;
                low += g * band;
                band += g * (s - low - Math.max(0.03, q) * band);
                s = low;
            }
            if (v.low > 0) {
                double k = 1 / (1 + 2 * Math.PI * v.low / RATE);
                under = k * (under + s - was);
                was = s;
                s = under;
            }
            double env = v.loop ? 1 : sec < v.attack ? sec / v.attack : sec < v.attack + v.hold ? 1 : Math.exp(-v.curve * (sec - v.attack - v.hold) / Math.max(1e-3, v.seconds - v.attack - v.hold)) * Math.min(1, (v.seconds - sec) * 200);
            if (v.crush > 0) {
                double steps = 1 << Math.clamp(v.crush, 1, 15);
                s = Math.round(s * steps) / steps;
            }
            own[i] = s * Math.max(0, env) * v.volume;
        }
        for (int i = 0; i < n; i++) {
            double s = own[i];
            if (i < over) {
                double k = (i + 0.5) / over;
                s = s * Math.sqrt(k) + own[n + i] * Math.sqrt(1 - k);
            }
            mix[from + i] += s;
        }
    }

    /** 写回 JSON，编辑器用。 */
    public static JsonObject json(Voice v) {
        JsonObject o = new JsonObject();
        o.addProperty("wave", v.wave);
        o.addProperty("freq", v.freq);
        if (v.to != v.freq) o.addProperty("to", v.to);
        o.addProperty("seconds", v.seconds);
        put(o, "start", v.start, 0);
        put(o, "volume", v.volume, 0.7F);
        put(o, "attack", v.attack, 0.005F);
        put(o, "hold", v.hold, 0);
        put(o, "curve", v.curve, 4);
        put(o, "cutoff", v.cutoff, 20000);
        put(o, "cutoffTo", v.cutoffTo, v.cutoff);
        put(o, "low", v.low, 0);
        put(o, "ring", v.ring, 0);
        put(o, "vibrato", v.vibrato, 0);
        put(o, "vibratoDepth", v.vibratoDepth, 0);
        put(o, "fm", v.fm, 0);
        put(o, "fmDepth", v.fmDepth, 0);
        put(o, "drive", v.drive, 0);
        put(o, "crush", v.crush, 0);
        if (v.loop) o.addProperty("loop", true);
        put(o, "seed", v.seed, 1);
        return o;
    }

    private static void put(JsonObject o, String key, float v, float def) {
        if (v != def) o.addProperty(key, v);
    }
}
