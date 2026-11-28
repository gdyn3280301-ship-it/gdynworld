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
 * Translations of the scripts ({@code scripts/lang/<locale>.json}, same format as a resource pack's
 * lang file). Scripts live on the server, so the server reads these and sends them to players;
 * the client looks keys up here first, then in the normal game language.
 */
public final class ScriptLang {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** Server: locale -> key -> text. */
    private static Map<String, Map<String, String>> loaded = Map.of();
    /** Client: what the server sent. */
    private static volatile Map<String, Map<String, String>> received = Map.of();

    private ScriptLang() {}

    static void load(Path root) {
        Map<String, Map<String, String>> all = new HashMap<>();
        Path dir = root.resolve("lang");
        if (Files.isDirectory(dir)) {
            try (var files = Files.list(dir)) {
                for (Path file : (Iterable<Path>) files::iterator) {
                    String name = file.getFileName().toString();
                    if (!name.endsWith(".json")) {
                        continue;
                    }
                    try {
                        JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                        Map<String, String> map = new HashMap<>();
                        json.entrySet().forEach(e -> map.put(e.getKey(), e.getValue().getAsString()));
                        all.put(name.substring(0, name.length() - 5).toLowerCase(java.util.Locale.ROOT), map);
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
