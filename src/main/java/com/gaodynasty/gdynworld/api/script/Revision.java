package com.gaodynasty.gdynworld.api.script;

/** Owner-thread invalidation token. Compare for equality only. */
public final class Revision {
    private long version;
    public long get() { return version; }
    public long bump() { return ++version; }
    public boolean changed(long seen) { return version != seen; }
}
