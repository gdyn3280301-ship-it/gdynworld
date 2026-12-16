package com.gaodynasty.gdynworld.internal.script;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * 脚本语言文件为 {@code gdynworld/server_scripts/lang/<locale>.json}，格式与资源包相同。服务端读取并发送给玩家。客户端优先查脚本语言文件，再回退到普通游戏语言。
 */
public final class ScriptLang {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** 服务端：按语言、键、显示文本存储。 */
    private static Map<String, Map<String, String>> loaded = Map.of();
    /** 客户端：保存服务端下发的文本。 */
    private static volatile Map<String, Map<String, String>> received = Map.of();

    private ScriptLang() {}

    /** 读所有来源的 lang 目录（内置在前、外置在后，后面的同名键覆盖前面的）。 */
    static void load(java.util.List<Path> dirs) {
        Map<String, Map<String, String>> all = new HashMap<>();
        for (Path dir : dirs) {
            try (var files = Files.list(dir)) {
                for (Path file : (Iterable<Path>) files::iterator) {
                    String name = file.getFileName().toString();
                    if (!name.endsWith(".json")) {
                        continue;
                    }
                    try {
                        JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                        Map<String, String> map = all.computeIfAbsent(name.substring(0, name.length() - 5).toLowerCase(java.util.Locale.ROOT), k -> new HashMap<>());
                        json.entrySet().forEach(e -> map.put(e.getKey(), e.getValue().getAsString()));
                    } catch (Exception e) {
                        LOGGER.warn("Bad script lang file {}", file, e);
                    }
                }
            } catch (Exception e) {
                LOGGER.warn("Could not read script lang files", e);
            }
        }
        loaded = Map.copyOf(all);
    }

    /**
     * 脚本继承：子类没写的技能语言键（{@code effect.子类.技能}、{@code .desc} 等）用最近的基类的
     * （{@code effect.基类.技能}）。子类写了的不动。参数、按钮的键本来就按声明它的类找，不用补。
     */
    static void inherit(Map<String, java.util.List<String>> ancestry) {
        if (ancestry.isEmpty()) return;
        Map<String, Map<String, String>> all = new HashMap<>();
        loaded.forEach((locale, map) -> {
            Map<String, String> next = new HashMap<>(map);
            ancestry.forEach((name, bases) -> {
                for (String base : bases) {
                    String from = "effect." + base + ".", to = "effect." + name + ".";
                    map.forEach((k, v) -> {
                        if (k.startsWith(from)) next.putIfAbsent(to + k.substring(from.length()), v);
                    });
                }
            });
            all.put(locale, Map.copyOf(next));
        });
        loaded = Map.copyOf(all);
    }

    /**
     * 字段技能：{@code effect.脚本.字段}（和它的 {@code .desc} 等）没写时用技能类的 {@code effect.技能类}（按列表顺序，先到先得）。
     */
    static void alias(Map<String, java.util.List<String>> aliases) {
        if (aliases.isEmpty()) return;
        Map<String, Map<String, String>> all = new HashMap<>();
        loaded.forEach((locale, map) -> {
            Map<String, String> next = new HashMap<>(map);
            aliases.forEach((to, froms) -> {
                for (String from : froms) {
                    map.forEach((k, v) -> {
                        if (k.equals(from)) next.putIfAbsent(to, v);
                        else if (k.startsWith(from + ".")) next.putIfAbsent(to + k.substring(from.length()), v);
                    });
                }
            });
            all.put(locale, Map.copyOf(next));
        });
        loaded = Map.copyOf(all);
    }

    static Map<String, Map<String, String>> loaded() {
        return loaded;
    }

    static void receive(Map<String, Map<String, String>> map) {
        received = map;
    }

    public static Map<String, Map<String, String>> received() {
        return received;
    }
}
