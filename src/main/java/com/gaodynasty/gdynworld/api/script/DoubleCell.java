package com.gaodynasty.gdynworld.api.script;

/** Main-thread primitive storage. getDouble and unobserved primitive writes avoid boxing.
 * The regular Cell API still supports batch, computed dependencies and coroutine waits. */
public final class DoubleCell extends Cell<Double> {
    private double value;
    public DoubleCell(String name, double initial) { super(name, null); value = initial; }
    public double getDouble() { readDependency(); return value; }
    @Override Double stored() { return value; }
    @Override public Double get() { readDependency(); return value; }
    @Override public void set(Double next) { set(next.doubleValue()); }
    public void set(double next) {
        if (Double.compare(value, next) == 0) return;
        double previous = value;
        value = next;
        primitiveChanged(observed() ? Double.valueOf(previous) : null);
    }
    public double add(double delta) { set(value + delta); return value; }
}
