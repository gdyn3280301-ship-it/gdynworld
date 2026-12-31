package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.ScriptProfile.*;
import java.util.*;
import java.lang.management.ManagementFactory;

/** Per-thread counters. Only strings and numbers survive a script reload. */
public final class CallbackProfiler {
    private CallbackProfiler() {}
    // Profiling is per thread. One thread stopping must not disable another.
    private static final java.util.concurrent.atomic.AtomicInteger ACTIVE = new java.util.concurrent.atomic.AtomicInteger();
    private static final ThreadLocal<Sample> LOCAL = new ThreadLocal<>();
    private static final int LIMIT = 2048;
    private static final Key OVERFLOW = new Key("*", "*", "*");
    private record Key(String source, String kind, String name) {}
    private static final Metric[] METRICS=Metric.values();
    private static final class Count { long calls, nanos, peak, bytes; long[] stats; }
    private static final class Sample {
        final Count outside=new Count();
        Count current=outside;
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

    public static boolean sampling() {
        Sample sample=LOCAL.get();
        return sample!=null && !sample.stopped && System.nanoTime()-sample.until<0;
    }

    public static void start(int seconds) {
        if (seconds < 1 || seconds > 120) throw new IllegalArgumentException("Duration outside 1..120");
        Sample previous = LOCAL.get();
        LOCAL.set(new Sample(seconds));
        if (previous == null || previous.stopped) ACTIVE.incrementAndGet();
    }

    public static Span enter(Class<?> owner, String kind, String name) {
        if (ACTIVE.get() == 0) return null;
        var sample = LOCAL.get();
        if (sample == null || sample.stopped || owner == null) return null;
        if (System.nanoTime() - sample.until >= 0) {
            sample.stopped = true;
            ACTIVE.decrementAndGet();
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
        private final Count count,previous;
        private final Sample sample;
        private final com.sun.management.ThreadMXBean bean;
        private final long bytes, start;
        private Span(Sample sample, Count count) {
            this.sample=sample;
            previous=sample.current;
            sample.current=count;
            this.count = count;
            bean = sample.bean;
            bytes = bean == null ? -1 : bean.getCurrentThreadAllocatedBytes();
            start = System.nanoTime();
        }
        @Override public void close() {
            sample.current=previous;
            long elapsed = System.nanoTime() - start;
            count.calls++;
            count.nanos += elapsed;
            count.peak = Math.max(count.peak, elapsed);
            long after = bytes < 0 ? -1 : bean.getCurrentThreadAllocatedBytes();
            if (after < 0) count.bytes = -1;
            else if (count.bytes >= 0) count.bytes += Math.max(0, after - bytes);
        }
    }

    public static void event(Metric metric,boolean hit) {
        if (ACTIVE.get()==0) return;
        Sample s=LOCAL.get();
        if (s==null || s.stopped) return;
        if (System.nanoTime()-s.until>=0) { s.stopped=true; ACTIVE.decrementAndGet(); return; }
        Count c=s.current;
        if (c.stats==null) c.stats=new long[2*METRICS.length];
        int index=metric.ordinal()*2;
        c.stats[index]++;
        if (hit) c.stats[index+1]++;
    }

    public static List<Reuse> reuse() {
        Sample s=LOCAL.get();
        if (s==null) return List.of();
        List<Reuse> out=new ArrayList<>();
        append(out,new Key("<engine>","",""),s.outside);
        s.counts.forEach((k,c)->append(out,k,c));
        out.sort(Comparator.comparingLong(Reuse::requests).reversed());
        return List.copyOf(out);
    }
    private static void append(List<Reuse> out,Key k,Count c) {
        if (c.stats==null) return;
        for (Metric metric:METRICS) {
            int i=metric.ordinal()*2;
            if (c.stats[i]>0) out.add(new Reuse(k.source,k.kind,k.name,metric,c.stats[i],c.stats[i+1]));
        }
    }

    static void clear() {
        Sample sample = LOCAL.get();
        LOCAL.remove();
        if (sample != null && !sample.stopped) ACTIVE.decrementAndGet();
    }

    public static List<Row> rows(boolean stop) {
        var sample = LOCAL.get();
        if (sample == null) return List.of();
        if (stop) clear();
        var rows = new ArrayList<Row>();
        sample.counts.forEach((k,v) -> {
            if (v.calls > 0) rows.add(new Row(k.source, k.kind, k.name, v.calls, v.nanos, v.peak, v.bytes));
        });
        rows.sort(Comparator.comparingLong(Row::nanos).reversed().thenComparing(Row::source)
                .thenComparing(Row::kind).thenComparing(Row::callback));
        return List.copyOf(rows);
    }
}
