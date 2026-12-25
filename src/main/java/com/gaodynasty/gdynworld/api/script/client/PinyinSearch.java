package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.text.Pinyin;
import net.minecraft.network.chat.Component;

/** 搜索框用的匹配：照字面找，也认全拼、首字母、混着打。跟着玩家在客户端设置里的开关走。 */
public final class PinyinSearch {
    private PinyinSearch() {}

    /** {@code text} 里有没有 {@code query}。「红石火把」打 {@code hongshi}、{@code hshb}、{@code 红shi} 都算。空的查询总是 true，不分大小写。 */
    public static boolean matches(String text, String query) { return Pinyin.matches(text, query); }

    public static boolean matches(Component text, String query) { return Pinyin.matches(text.getString(), query); }
}
