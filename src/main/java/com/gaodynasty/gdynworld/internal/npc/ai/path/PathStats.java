package com.gaodynasty.gdynworld.internal.npc.ai.path;

import java.util.concurrent.atomic.AtomicLong;

/** 后台寻路的计数（{@code /lordera workers} 显示）。 */
public final class PathStats {
    private static final AtomicLong SUBMITTED = new AtomicLong(), FINISHED = new AtomicLong(), DROPPED = new AtomicLong(),
            NANOS = new AtomicLong(), SECTIONS = new AtomicLong();

    private PathStats() {}
    private static final AtomicLong RETRIES = new AtomicLong(), EXPIRED = new AtomicLong();
    static void retry() { RETRIES.incrementAndGet(); }
    static void expired() { EXPIRED.incrementAndGet(); }
    private static final AtomicLong RUNNING = new AtomicLong(), QUEUED = new AtomicLong(),
            DELIVERY = new AtomicLong(), RESCUED = new AtomicLong(), CANCELLED = new AtomicLong();
    private static final AtomicLong WAIT_NS = new AtomicLong(), RUN_NS = new AtomicLong(), DELIVERY_NS = new AtomicLong();
    static void started(boolean rescue) {
        QUEUED.decrementAndGet();
        RUNNING.incrementAndGet();
        if (rescue) RESCUED.incrementAndGet();
    }
    static void cancelled() {
        QUEUED.decrementAndGet();
        CANCELLED.incrementAndGet();
        FINISHED.incrementAndGet();
        dropped();
    }
    static void ready(long wait, long compute) {
        WAIT_NS.addAndGet(wait);
        RUN_NS.addAndGet(compute);
        RUNNING.decrementAndGet();
        DELIVERY.incrementAndGet();
        finished(wait + compute);
    }
    static void delivered(long delay) { DELIVERY_NS.addAndGet(delay); DELIVERY.decrementAndGet(); }
    private static final AtomicLong FIELDS = new AtomicLong(), ROUTES = new AtomicLong();
    static void fieldBuilt() { FIELDS.incrementAndGet(); }
    static void fieldUsed() { ROUTES.incrementAndGet(); }
    public static long fields() { return FIELDS.get(); }
    public static long routes() { return ROUTES.get(); }

    static void submitted(int sections) {
        QUEUED.incrementAndGet();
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
        long n = Math.max(1, FINISHED.get() - CANCELLED.get());
        return "paths submitted=" + SUBMITTED.get() + " finished=" + FINISHED.get() + " dropped=" + DROPPED.get()
                + " queued=" + QUEUED.get() + " running=" + RUNNING.get() + " delivery=" + DELIVERY.get()
                + " rescued=" + RESCUED.get() + " cancelled=" + CANCELLED.get()
                + " slowRetries=" + RETRIES.get() + " expired=" + EXPIRED.get()
                + String.format(java.util.Locale.ROOT, " queueMs=%.2f computeMs=%.2f deliveryMs=%.2f",
                        WAIT_NS.get() / 1e6 / n, RUN_NS.get() / 1e6 / n,
                        DELIVERY_NS.get() / 1e6 / Math.max(1, n - DELIVERY.get()))
                + " avg=" + String.format("%.2f", NANOS.get() / 1e6 / n) + "ms fields=" + fields() + " sharedRoutes=" + routes() + " sections/req=" + (SECTIONS.get() / Math.max(1, SUBMITTED.get())) + gpuSummary();
    }
}
