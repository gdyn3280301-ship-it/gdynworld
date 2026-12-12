package com.gaodynasty.gdynworld.api.script;

import java.util.Arrays;

/**
 * 一组技能标签（不可变）：写的是哪几个（{@link #names}），判断「算不算某一类」按位（近战算攻击，上级关系在 {@link SkillTags}）。
 * 判断是一次按位与，不比字符串。技能、预告（{@link IntentSpec}）的标签都是它；建一次、一直用。
 * <pre>{@code
 * static final TagSet FIRE_BOLT = TagSet.of(SkillTags.RANGED, SkillTags.PROJECTILE, "mymod:fire");
 * FIRE_BOLT.has(SkillTags.ATTACK)        // true：远程算攻击
 * FIRE_BOLT.with(SkillTags.UNAVOIDABLE)  // 多一个（新的一份）
 * }</pre>
 */
public final class TagSet {
    public static final TagSet EMPTY = new TagSet(new String[0]);

    private final String[] names;
    /** 写的标签和它们所有上级的位（{@link SkillTags#version} 变了重算）。 */
    private long[] bits;
    private int version = -1;

    private TagSet(String[] names) {
        this.names = names;
    }

    public static TagSet of(String... tags) {
        return tags.length == 0 ? EMPTY : new TagSet(Arrays.stream(tags).distinct().toArray(String[]::new));
    }

    /** 写的标签（不含推出来的上级）。 */
    public String[] names() {
        return names.clone();
    }

    public boolean isEmpty() {
        return names.length == 0;
    }

    /** 写了这个标签，或者写了它的下级。 */
    public boolean has(String tag) {
        return has(SkillTags.bit(tag));
    }

    /** 同上，按位号（热路径先 {@code SkillTags.bit} 取好）。 */
    public boolean has(int bit) {
        long[] b = bits();
        int w = bit >>> 6;
        return w < b.length && (b[w] & (1L << bit)) != 0;
    }

    /** 和另一组有没有交集（任一个算）。 */
    public boolean any(TagSet other) {
        long[] a = bits(), b = other.bits();
        for (int i = Math.min(a.length, b.length) - 1; i >= 0; i--) {
            if ((a[i] & b[i]) != 0) {
                return true;
            }
        }
        return false;
    }

    /** 另一组写的每个都算（全满足）。 */
    public boolean all(TagSet other) {
        for (String t : other.names) {
            if (!has(t)) {
                return false;
            }
        }
        return true;
    }

    public TagSet with(String... more) {
        if (more.length == 0) {
            return this;
        }
        String[] out = Arrays.copyOf(names, names.length + more.length);
        System.arraycopy(more, 0, out, names.length, more.length);
        return of(out);
    }

    public TagSet with(TagSet more) {
        return more.isEmpty() ? this : isEmpty() ? more : with(more.names);
    }

    /** 去掉写的这几个（上级是推出来的，去不掉；要去上级就别写下级）。 */
    public TagSet without(String... drop) {
        return of(Arrays.stream(names).filter(n -> Arrays.stream(drop).noneMatch(n::equals)).toArray(String[]::new));
    }

    private long[] bits() {
        int v = SkillTags.version();
        if (v != version) {
            long[] b = new long[0];
            for (String n : names) {
                b = SkillTags.orClosure(n, b);
            }
            bits = b;
            version = v;
        }
        return bits;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof TagSet t && Arrays.equals(names, t.names);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(names);
    }

    @Override
    public String toString() {
        return String.join(",", names);
    }
}
