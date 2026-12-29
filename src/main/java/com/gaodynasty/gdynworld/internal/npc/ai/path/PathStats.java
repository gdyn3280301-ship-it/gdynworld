package com.gaodynasty.gdynworld.internal.npc.ai.path;

import java.util.concurrent.atomic.AtomicLong;

/** 后台寻路的计数（{@code /lordera workers} 显示）。 */
public final class PathStats {
    private static final AtomicLong SUBMITTED = new AtomicLong(), FINISHED = new AtomicLong(), DROPPED = new AtomicLong(),
            NANOS = new AtomicLong(), SECTIONS = new AtomicLong();

    private PathStats() {}
    private static final AtomicLong FIELDS = new AtomicLong(), ROUTES = new AtomicLong();
    static void fieldBuilt() { FIELDS.incrementAndGet(); }
    static void fieldUsed() { ROUTES.incrementAndGet(); }
    public static long fields() { return FIELDS.get(); }
    public static long routes() { return ROUTES.get(); }

    static void submitted(int sections) {
        SUBMITTED.incrementAndGet();
        SECTIONS.addAndGet(sections);
    }

    static void finished(long nanos) {
        FINISHED.incrementAndGet();
        NANOS.addAndGet(nanos);
    }

    static void dropped() {
        DROPPED.incrementAndGet();
    }

    public static String gpuSummary() { return MarchGpu.summary(); }

    public static String summary() {
        long n = Math.max(1, FINISHED.get());
        return "paths submitted=" + SUBMITTED.get() + " finished=" + FINISHED.get() + " dropped=" + DROPPED.get()
                + " avg=" + String.format("%.2f", NANOS.get() / 1e6 / n) + "ms fields=" + fields() + " sharedRoutes=" + routes() + " sections/req=" + (SECTIONS.get() / Math.max(1, SUBMITTED.get())) + gpuSummary();
    }
}
