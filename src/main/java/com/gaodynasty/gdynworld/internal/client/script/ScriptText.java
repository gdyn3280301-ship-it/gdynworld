package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.internal.script.ScriptLang;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * Client lookup of script text: the scripts' lang files (sent by the server) in the player's
 * language, then English, then the game's own lang files, then the fallback.
 */
public final class ScriptText {
    private ScriptText() {}

    public static Component get(String key, String fallback) {
        String raw = lookup(key);
        return raw != null ? Component.literal(raw) : Component.translatableWithFallback(key, fallback);
    }

    /** Name of a skill ("Script.effectId"). */
    public static Component skillName(String key) {
        int dot = key.indexOf('.');
        String id = dot >= 0 ? key.substring(dot + 1) : key;
        return get("effect." + key, id);
    }

    /** Description of a skill, or null if the scripts give none. */
    @Nullable
    public static Component skillDescription(String key) {
        String raw = lookup("effect." + key + ".desc");
        return raw != null ? Component.literal(raw) : null;
    }

    /** Name of a script (falls back to its class name). */
    public static Component scriptName(String name) {
        return get("script." + name, name);
    }

    @Nullable
    private static String lookup(String key) {
        Map<String, Map<String, String>> all = ScriptLang.received();
        Map<String, String> mine = all.get(Minecraft.getInstance().getLanguageManager().getSelected());
        String text = mine != null ? mine.get(key) : null;
        if (text == null) {
            Map<String, String> en = all.get("en_us");
            text = en != null ? en.get(key) : null;
        }
        return text;
    }
}
