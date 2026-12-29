package com.gaodynasty.gdynworld.internal.script;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.PriorityQueue;

/** Main thread. Sparse phases support arbitrary intervals without allocating an array per tick of a long period. */
final class UpdateWheel {
    private final Int2ObjectOpenHashMap<Int2ObjectOpenHashMap<Bucket>> periods = new Int2ObjectOpenHashMap<>();
    private final IdentityHashMap<ScriptHost, Registration> registered = new IdentityHashMap<>();
    private long serial;

    private static final class Registration {
        final long order;
        Task head;
        Registration(long order) { this.order = order; }
    }

    static final class Task implements Comparable<Task> {
        final ScriptHost host;
        final ScriptHost.Attached[] snapshot;
        final ScriptHost.Attached entry;
        final ScriptType.UpdateDef def;
        final int index, phase, ordinal;
        final long order;
        final boolean global, region;
        final Task next;

        Task(Registration registration, ScriptHost host, ScriptHost.Attached entry, int index,
             int ordinal, boolean global, int ownerPhase) {
            this.host = host;
            this.snapshot = host.updates();
            this.entry = entry;
            this.index = index;
            this.ordinal = ordinal;
            this.order = registration.order;
            this.global = global;
            def = entry.type().updates.get(index);
            region = !global && def.annotation().region() > 0;
            phase = global || region ? def.id().hashCode() : ownerPhase;
            next = registration.head;
            registration.head = this;
        }

        int period() { return Math.max(1, def.interval()); }
        int slot() { return Math.floorMod(-(long)phase, period()); }
        @Override public int compareTo(Task other) {
            return order == other.order ? Integer.compare(ordinal, other.ordinal) : Long.compare(order, other.order);
        }
    }

    private static final class Bucket {
        final LinkedHashSet<Task> tasks = new LinkedHashSet<>();
        Task[] flat;
        boolean reordered;
        Task[] snapshot() {
            if (flat == null) {
                flat = tasks.toArray(Task[]::new);
                if (reordered) Arrays.sort(flat);
            }
            return flat;
        }
    }

    void register(ScriptHost host, boolean global, int phase) {
        Registration prior = remove(host);
        Registration registration = new Registration(prior == null ? ++serial : prior.order);
        registered.put(host, registration);
        int ordinal = 0;
        for (var a : host.updates()) {
            var defs = a.type().updates;
            for (int index = 0; index < defs.size(); index++) {
                if (!global && defs.get(index).elem() == ScriptType.UpdateDef.Elem.DATA_ONLY) continue;
                Task task = new Task(registration, host, a, index, ordinal++, global, phase);
                var phases = periods.computeIfAbsent(task.period(), k -> new Int2ObjectOpenHashMap<>());
                Bucket bucket = phases.computeIfAbsent(task.slot(), k -> new Bucket());
                bucket.tasks.add(task);
                bucket.reordered |= prior != null;
                bucket.flat = null;
            }
        }
    }

    private Registration remove(ScriptHost host) {
        Registration prior = registered.remove(host);
        if (prior == null) return null;
        for (Task t = prior.head; t != null; t = t.next) {
            var phases = periods.get(t.period());
            Bucket bucket = phases.get(t.slot());
            bucket.tasks.remove(t);
            bucket.flat = null;
            if (bucket.tasks.isEmpty()) phases.remove(t.slot());
            if (phases.isEmpty()) periods.remove(t.period());
        }
        return prior;
    }

    void unregister(ScriptHost host) { remove(host); }

    private static final class Cursor implements Comparable<Cursor> {
        final Task[] tasks;
        int index;
        Cursor(Task[] tasks) { this.tasks = tasks; }
        @Override public int compareTo(Cursor other) {
            return tasks[index].compareTo(other.tasks[other.index]);
        }
    }

    // Capture every due array before the first callback: callbacks may mutate any bucket.
    void tick(long now, java.util.function.Consumer<Task> action) {
        Task[] only = null;
        PriorityQueue<Cursor> merge = null;
        var it = periods.int2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            var period = it.next();
            Bucket bucket = period.getValue().get(Math.floorMod(now, period.getIntKey()));
            if (bucket == null) continue;
            if (only == null) only = bucket.snapshot();
            else {
                if (merge == null) {
                    merge = new PriorityQueue<>();
                    merge.add(new Cursor(only));
                }
                merge.add(new Cursor(bucket.snapshot()));
            }
        }
        if (only == null) return;
        if (merge == null) {
            for (Task task : only) action.accept(task);
            return;
        }
        while (!merge.isEmpty()) {
            Cursor c = merge.poll();
            do {
                action.accept(c.tasks[c.index++]);
            } while (c.index < c.tasks.length && (merge.isEmpty() || c.compareTo(merge.peek()) < 0));
            if (c.index < c.tasks.length) merge.add(c);
        }
    }
}
