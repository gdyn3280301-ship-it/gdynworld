package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.script.CallbackProfiler;
import java.util.List;

/** A bounded sample on the calling game thread. Server and client captures are independent. */
public final class ScriptProfile {
    private ScriptProfile() {}

    public enum Metric { CELL, SHARED, SECTION, ENVIRONMENT, LIGHT, RAY, DELTA_ROW, DELTA_PACKET }
    /** A hit means a cached value, duplicate request, unchanged row or merged packet. */
    public record Reuse(String source,String kind,String callback,Metric metric,long requests,long hits) {
        public double ratio() { return requests==0 ? 0 : (double)hits/requests; }
    }
    /** Read before stop(). Work outside a profiled callback is under <engine>. */
    public static List<Reuse> reuse() { return CallbackProfiler.reuse(); }
    static void event(Metric metric,boolean hit) { CallbackProfiler.event(metric,hit); }

    /** Inclusive wall time in ns. Allocated bytes are -1 when the VM counter is unavailable. */
    public record Row(String source, String kind, String callback, long calls, long nanos,
                      long maxNanos, long allocatedBytes) {}

    /** Replace the previous sample on this thread. Valid duration is 1 to 120 real seconds. */
    public static void start(int seconds) { CallbackProfiler.start(seconds); }
    public static List<Row> snapshot() { return CallbackProfiler.rows(false); }
    public static List<Row> stop() { return CallbackProfiler.rows(true); }
}
