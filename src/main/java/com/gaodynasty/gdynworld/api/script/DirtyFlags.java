package com.gaodynasty.gdynworld.api.script;

/** Owner-thread bit mask. Consume before dispatch so writes inside a callback stay pending. */
public final class DirtyFlags {
    private int bits;
    public DirtyFlags() {}
    public DirtyFlags(int initial) { bits = initial; }
    public boolean mark(int mask) { int old = bits; bits |= mask; return bits != old; }
    public boolean has(int mask) { return (bits & mask) != 0; }
    public int take(int mask) { int found = bits & mask; bits &= ~mask; return found; }
    public int drain() { return take(-1); }
}
