package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.internal.script.ScriptLang;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * 客户端搜索脚本文本：脚本的lang文件 (由服务器发送) 在玩家的语言，然后是英语，然后是游戏的lang文件，然后是 fallback.
 */
public final class ScriptText {
    private ScriptText() {}

    public static Component get(String key, String fallback) {
        String raw = lookup(key);
        return raw != null ? Component.literal(raw) : Component.translatableWithFallback(key, fallback);
    }

    /** 技能名称 ("Script.effectId"). */
    public static Component skillName(String key) {
        int dot = key.indexOf('.');
        String id = dot >= 0 ? key.substring(dot + 1) : key;
        return get("effect." + key, id);
    }

    /** 返回技能说明。脚本未提供说明时返回 null。 */
    @Nullable
    public static Component skillDescription(String key) {
        String raw = lookup("effect." + key + ".desc");
        return raw != null ? Component.literal(raw) : null;
    }

    /** 建筑交互菜单项的名字：交互名（脚本语言表优先），按职位分开的接上「：职位名 人数」。 */
    public static Component interaction(com.gaodynasty.gdynworld.internal.building.InteractionInfo info) {
        String key = com.gaodynasty.gdynworld.internal.building.Interactions.langKey(info.id());
        String base = key.substring(key.lastIndexOf('.') + 1);
        Component name = get(key, base);
        if (info.label().isEmpty()) {
            return name;
        }
        return Component.empty().append(name).append("：").append(get(info.label(), info.label())).append(" " + info.detail());
    }

    /** 一个脚本的名称 (回归于其类名字). */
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
