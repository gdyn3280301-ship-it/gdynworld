package com.gaodynasty.gdynworld.internal.physics.damage;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.nbt.CompoundTag;

/** 一片方块里坏了的格子：一个区块，或者船身上的一片。没坏的不占地方。 */
public final class Wear {
    private final Long2FloatOpenHashMap cells = new Long2FloatOpenHashMap(0);
    /** 变了还没发给客户端的。 */
    private final LongOpenHashSet unsent = new LongOpenHashSet(0);
    private Long2FloatOpenHashMap copy;
    private final Runnable notifyChange;

    public Wear() { this(null); }
    public Wear(Runnable notifyChange) { this.notifyChange=notifyChange; }

    public float get(long c) {
        return cells.isEmpty() ? 0 : cells.get(c);
    }

    public void set(long c, float v) {
        if (get(c) == v) return;
        if (v <= 0) cells.remove(c);
        else cells.put(c, v);
        copy = null;
        unsent.add(c);
        if (notifyChange!=null) notifyChange.run();
    }

    public boolean isEmpty() {
        return cells.isEmpty();
    }

    /** 给后台看的，没变就是同一个对象。 */
    public Long2FloatOpenHashMap copy() {
        return copy == null ? copy = new Long2FloatOpenHashMap(cells) : copy;
    }

    public long[] changed() {
        if (unsent.isEmpty()) return null;
        long[] out = unsent.toLongArray();
        unsent.clear();
        return out;
    }

    public long[] all() {
        return cells.keySet().toLongArray();
    }

    public void save(CompoundTag t, String key) {
        if (cells.isEmpty()) return;
        long[] at = all();
        int[] v = new int[at.length];
        for (int i = 0; i < v.length; i++) v[i] = Float.floatToRawIntBits(cells.get(at[i]));
        t.putLongArray(key, at);
        t.putIntArray(key + "_v", v);
    }

    public void load(CompoundTag t, String key) {
        long[] at = t.getLongArray(key);
        int[] v = t.getIntArray(key + "_v");
        for (int i = 0; i < Math.min(at.length, v.length); i++) {
            float f = Float.intBitsToFloat(v[i]);
            if (f > 0 && f < 1) cells.put(at[i], f);
        }
        copy = null;
    }
}
