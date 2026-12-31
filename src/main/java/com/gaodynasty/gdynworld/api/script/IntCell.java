package com.gaodynasty.gdynworld.api.script;

/** Main-thread primitive storage. getInt and unobserved primitive writes avoid boxing.
 * The regular Cell API still supports batch, computed dependencies and coroutine waits. */
public final class IntCell extends Cell<Integer> {
    private int value;
    public IntCell(String name, int initial) { super(name, null); value = initial; }
    public int getInt() { readDependency(); return value; }
    @Override Integer stored() { return value; }
    @Override public Integer get() { readDependency(); return value; }
    @Override public void set(Integer next) { set(next.intValue()); }
    public void set(int next) {
        if (value == next) return;
        int previous = value;
        value = next;
        primitiveChanged(observed() ? Integer.valueOf(previous) : null);
    }
    public int add(int delta) { set(value + delta); return value; }
}
