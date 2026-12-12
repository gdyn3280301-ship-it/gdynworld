package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.internal.client.script.ScriptText;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 空位的显示名：原版界面按固定的语言键找名字（按键设置里的 {@code key.gdynworld.script_3}、附魔名、死亡信息），
 * 这里把这些键改指到绑定的脚本语言键上。包在原版语言外面，资源重载换了语言以后下一刻重新包上。
 */
public final class ScriptLanguage extends Language {
    /** 原版要的键 → {脚本语言键, 找不到时显示的}。 */
    private static final Map<String, String[]> ALIASES = new ConcurrentHashMap<>();
    private final Language base;

    private ScriptLanguage(Language base) {
        this.base = base;
    }

    /** 让 {@code vanillaKey} 显示脚本语言表里 {@code scriptKey} 的文字（没有就显示 {@code fallback}）。 */
    public static void alias(String vanillaKey, String scriptKey, String fallback) {
        ALIASES.put(vanillaKey, new String[] {scriptKey, fallback});
    }

    public static void unalias(String vanillaKey) {
        ALIASES.remove(vanillaKey);
    }

    /** 每刻看一眼：语言被重载换掉了就重新包上。 */
    static void ensure() {
        Language now = Language.getInstance();
        if (!(now instanceof ScriptLanguage)) {
            Language.inject(new ScriptLanguage(now));
        }
    }

    @Override
    public String getOrDefault(String key, String fallback) {
        String[] a = ALIASES.get(key);
        if (a != null) {
            String raw = ScriptText.lookup(a[0]);
            if (raw != null) {
                return raw;
            }
            return base.has(a[0]) ? base.getOrDefault(a[0], a[1]) : a[1];
        }
        String direct = ScriptText.lookup(key);
        if (direct != null) {
            return direct;
        }
        return base.getOrDefault(key, fallback);
    }

    @Override
    public boolean has(String key) {
        return ALIASES.containsKey(key) || ScriptText.lookup(key) != null || base.has(key);
    }

    @Override
    public boolean isDefaultRightToLeft() {
        return base.isDefaultRightToLeft();
    }

    @Override
    public FormattedCharSequence getVisualOrder(FormattedText text) {
        return base.getVisualOrder(text);
    }
}
