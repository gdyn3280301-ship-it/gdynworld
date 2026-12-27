package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.ScriptProfile.Row;
import java.util.*;
import java.lang.management.ManagementFactory;

/** Per-thread counters. Only strings and numbers survive a script reload. */
public final class CallbackProfiler {
    private CallbackProfiler() {}
    private static final ThreadLocal<Sample> LOCAL = new ThreadLocal<>();
    private static final int LIMIT = 2048;
    private static final Key OVERFLOW = new Key("*", "*", "*");
    private record Key(String source, String kind, String name) {}
    private static final class Count { long calls, nanos, peak, bytes; }
    private static final class Sample {
        final Map<Key,Count> counts = new HashMap<>();
        final com.sun.management.ThreadMXBean bean = counter();
        final long until;
        boolean stopped;
        Sample(int seconds) { until = System.nanoTime() + seconds * 1_000_000_000L; }
    }

    private static com.sun.management.ThreadMXBean counter() {
        try {
            if (ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean
                    && bean.isThreadAllocatedMemorySupported() && bean.isThreadAllocatedMemoryEnabled()) return bean;
        } catch (RuntimeException | LinkageError ignored) {}
        return null;
    }

    public static void start(int seconds) {
        if (seconds < 1 || seconds > 120) throw new IllegalArgumentException("Duration outside 1..120");
        LOCAL.set(new Sample(seconds));
    }

    public static Span enter(Class<?> owner, String kind, String name) {
        var sample = LOCAL.get();
        if (sample == null || sample.stopped || owner == null) return null;
        if (System.nanoTime() - sample.until >= 0) {
            sample.stopped = true;
            return null;
        }
        var key = new Key(ScriptClasses.sourceOrClass(owner), kind, name);
        Count count = sample.counts.get(key);
        if (count == null) {
            if (sample.counts.size() >= LIMIT) key = OVERFLOW;
            count = sample.counts.computeIfAbsent(key, k -> new Count());
        }
        return new Span(sample, count);
    }

    public static final class Span implements AutoCloseable {
        private final Count count;
        private final com.sun.management.ThreadMXBean bean;
        private final long bytes, start;
        private Span(Sample sample, Count count) {
            this.count = count;
            bean = sample.bean;
            bytes = bean == null ? -1 : bean.getCurrentThreadAllocatedBytes();
            start = System.nanoTime();
        }
        @Override public void close() {
            long elapsed = System.nanoTime() - start;
            count.calls++;
            count.nanos += elapsed;
            count.peak = Math.max(count.peak, elapsed);
            long after = bytes < 0 ? -1 : bean.getCurrentThreadAllocatedBytes();
            if (after < 0) count.bytes = -1;
            else if (count.bytes >= 0) count.bytes += Math.max(0, after - bytes);
        }
    }

    public static List<Row> rows(boolean stop) {
        var sample = LOCAL.get();
        if (sample == null) return List.of();
        if (stop) LOCAL.remove();
        var rows = new ArrayList<Row>();
        sample.counts.forEach((k,v) -> {
            if (v.calls > 0) rows.add(new Row(k.source, k.kind, k.name, v.calls, v.nanos, v.peak, v.bytes));
        });
        rows.sort(Comparator.comparingLong(Row::nanos).reversed().thenComparing(Row::source)
                .thenComparing(Row::kind).thenComparing(Row::callback));
        return List.copyOf(rows);
    }
}
