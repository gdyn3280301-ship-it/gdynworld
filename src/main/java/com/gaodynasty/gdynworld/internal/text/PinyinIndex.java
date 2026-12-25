package com.gaodynasty.gdynworld.internal.text;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 一批名字的拼音搜索。同样的字（创造栏提示里反复出现的分页名）只比一次。 */
public final class PinyinIndex {
    private final Map<String, List<Integer>> owners = new LinkedHashMap<>();
    private String[] texts;
    private int[] letters;
    private int[][] ids;

    /** 只收有汉字的，{@code text} 要是小写。 */
    public void add(int id, String text) {
        if (Pinyin.hasHan(text)) owners.computeIfAbsent(text, k -> new ArrayList<>(2)).add(id);
    }

    public int size() { return texts == null ? owners.size() : texts.length; }

    /** 收完了，把读音都查好。慢，在后台做。 */
    public void build() {
        texts = owners.keySet().toArray(String[]::new);
        ids = owners.values().stream().map(l -> l.stream().mapToInt(Integer::intValue).toArray()).toArray(int[][]::new);
        letters = new int[texts.length];
        for (int i = 0; i < texts.length; i++) letters[i] = Pinyin.letters(texts[i]);
        owners.clear();
    }

    /** 哪些编号对得上，不含字面就对得上的那种判断。 */
    public BitSet search(String query) {
        var out = new BitSet();
        String q = query.strip();
        if (texts == null || !Pinyin.usable(q)) return out;
        int need = 0;
        for (int i = 0; i < q.length(); i++) need |= Pinyin.letter(q.charAt(i));
        boolean loose = Pinyin.fuzzy.getAsBoolean();
        for (int i = 0; i < texts.length; i++)
            if ((need & ~letters[i]) == 0 && Pinyin.walk(texts[i], q, loose)) for (int id : ids[i]) out.set(id);
        return out;
    }
}
