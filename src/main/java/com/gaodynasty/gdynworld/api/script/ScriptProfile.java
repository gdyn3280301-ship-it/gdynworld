package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.script.CallbackProfiler;
import java.util.List;

/** A bounded sample on the calling game thread. Server and client captures are independent. */
public final class ScriptProfile {
    private ScriptProfile() {}

    /** Inclusive wall time in ns. Allocated bytes are -1 when the VM counter is unavailable. */
    public record Row(String source, String kind, String callback, long calls, long nanos,
                      long maxNanos, long allocatedBytes) {}

    /** Replace the previous sample on this thread. Valid duration is 1 to 120 real seconds. */
    public static void start(int seconds) { CallbackProfiler.start(seconds); }
    public static List<Row> snapshot() { return CallbackProfiler.rows(false); }
    public static List<Row> stop() { return CallbackProfiler.rows(true); }
}
