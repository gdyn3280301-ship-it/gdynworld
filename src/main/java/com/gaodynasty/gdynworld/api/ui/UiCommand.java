package com.gaodynasty.gdynworld.api.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 统一命令定义与模糊搜索（供菜单、快捷键、命令面板 {@code Ctrl+P} 共用）。
 * <p>支持前缀、子串、按顺序跳字模糊匹配，以及拼音/首字母关键词匹配。
 */
public record UiCommand(String id, String title, String keywords, String shortcut, Runnable action) {
    public UiCommand(String id, String title, String shortcut, Runnable action) {
        this(id, title, "", shortcut, action);
    }

    /** 模糊匹配得分：<= 0 表示不匹配，越高越靠前。中文也可以打全拼、首字母。 */
    public static int fuzzyScore(String query, String target) {
        int s = score(query, target);
        return s > 0 || !com.gaodynasty.gdynworld.internal.text.Pinyin.matches(target, query) ? s : 250;
    }

    private static int score(String query, String target) {
        if (query == null || query.isBlank()) return 1;
        if (target == null || target.isEmpty()) return 0;
        String q = query.trim().toLowerCase(Locale.ROOT);
        String t = target.toLowerCase(Locale.ROOT);
        if (t.equals(q)) return 1000;
        if (t.startsWith(q)) return 800 - (t.length() - q.length());
        int idx = t.indexOf(q);
        if (idx >= 0) return 500 - idx;

        // Subsequence match
        int qi = 0;
        int score = 0;
        int streak = 0;
        for (int ti = 0; ti < t.length() && qi < q.length(); ti++) {
            if (t.charAt(ti) == q.charAt(qi)) {
                qi++;
                streak++;
                score += 10 + streak * 5;
                if (ti == 0 || !Character.isLetterOrDigit(t.charAt(ti - 1))) score += 15;
            } else {
                streak = 0;
            }
        }
        return qi == q.length() ? score : 0;
    }

    public static List<UiCommand> filter(List<UiCommand> all, String query) {
        if (all == null || all.isEmpty()) return List.of();
        if (query == null || query.isBlank()) return all;
        record Scored(UiCommand cmd, int score) {}
        List<Scored> matched = new ArrayList<>();
        for (UiCommand c : all) {
            int s = Math.max(fuzzyScore(query, c.title()),
                    Math.max(fuzzyScore(query, c.id()), fuzzyScore(query, c.keywords())));
            if (s > 0) matched.add(new Scored(c, s));
        }
        matched.sort(Comparator.comparingInt(Scored::score).reversed());
        List<UiCommand> out = new ArrayList<>(matched.size());
        for (Scored sc : matched) out.add(sc.cmd);
        return out;
    }
}
