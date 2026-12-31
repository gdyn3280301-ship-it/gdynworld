package com.gaodynasty.gdynworld.api.script;

/** Main-thread primitive storage. getLong and unobserved primitive writes avoid boxing.
 * The regular Cell API still supports batch, computed dependencies and coroutine waits. */
public final class LongCell extends Cell<Long> {
    private long value;
    public LongCell(String name, long initial) { super(name, null); value = initial; }
    public long getLong() { readDependency(); return value; }
    @Override Long stored() { return value; }
    @Override public Long get() { readDependency(); return value; }
    @Override public void set(Long next) { set(next.longValue()); }
    public void set(long next) {
        if (value == next) return;
        long previous = value;
        value = next;
        primitiveChanged(observed() ? Long.valueOf(previous) : null);
    }
    public long add(long delta) { set(value + delta); return value; }
}
