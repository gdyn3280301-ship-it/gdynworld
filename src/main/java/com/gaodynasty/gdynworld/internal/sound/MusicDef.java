package com.gaodynasty.gdynworld.internal.sound;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 分层分段的背景音乐，写在声音事件的 {@code "music"} 里。
 *
 * @param beats 一小节几拍
 * @param fade 换段落时两段叠几秒
 */
public record MusicDef(float bpm, int beats, float fade, String start, Map<String, Section> sections, Map<String, SoundDef.Param> params) {
    /**
     * @param bars 几小节，0 是按第一层多长
     * @param then 放完接哪一段，null 是自己循环，{@code stop} 是停
     */
    public record Section(List<Layer> layers, int bars, @Nullable String then) {}

    public record Layer(String sound, SoundDef.Value volume) {}

    public static MusicDef plain(String id) {
        return new MusicDef(120, 4, 0.5F, "main", Map.of("main", new Section(List.of(new Layer(id, SoundDef.Value.ONE)), 0, null)), Map.of());
    }

    /** {@code root} 是整个声音事件，没有 {@code music} 返回 null。 */
    public static @Nullable MusicDef parse(JsonObject root) {
        if (!root.has("music")) return null;
        try {
            JsonObject o = root.getAsJsonObject("music");
            Map<String, Section> all = new LinkedHashMap<>();
            for (var e : o.getAsJsonObject("sections").entrySet()) {
                JsonObject s = e.getValue().getAsJsonObject();
                List<Layer> layers = new ArrayList<>();
                for (JsonElement l : s.getAsJsonArray("layers")) {
                    if (l.isJsonPrimitive()) layers.add(new Layer(l.getAsString(), SoundDef.Value.ONE));
                    else layers.add(new Layer(l.getAsJsonObject().get("sound").getAsString(), SoundDef.Value.of(l.getAsJsonObject().get("volume"), 1)));
                }
                if (layers.isEmpty()) throw new IllegalArgumentException("section " + e.getKey() + " has no layers");
                all.put(e.getKey(), new Section(List.copyOf(layers), s.has("bars") ? s.get("bars").getAsInt() : 0, s.has("then") ? s.get("then").getAsString() : null));
            }
            if (all.isEmpty()) throw new IllegalArgumentException("music needs sections");
            all.forEach((k, s) -> {
                if (s.then != null && !s.then.equals("stop") && !all.containsKey(s.then)) throw new IllegalArgumentException("section " + k + " goes to unknown " + s.then);
            });
            String start = o.has("start") ? o.get("start").getAsString() : all.keySet().iterator().next();
            if (!all.containsKey(start)) throw new IllegalArgumentException("no section " + start);
            Map<String, SoundDef.Param> params = new LinkedHashMap<>();
            if (root.has("params")) root.getAsJsonObject("params").entrySet().forEach(e -> {
                JsonObject v = e.getValue().getAsJsonObject();
                float min = v.has("min") ? v.get("min").getAsFloat() : 0;
                params.put(e.getKey(), new SoundDef.Param(min, v.has("max") ? v.get("max").getAsFloat() : 1, v.has("default") ? v.get("default").getAsFloat() : min, 0));
            });
            return new MusicDef(o.has("bpm") ? Math.clamp(o.get("bpm").getAsFloat(), 20, 400) : 120, o.has("beats") ? Math.max(1, o.get("beats").getAsInt()) : 4,
                    o.has("fade") ? Math.max(0.01F, o.get("fade").getAsFloat()) : 0.05F, start, all, params);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("wrong music definition: " + e.getMessage(), e);
        }
    }
}
