package com.gaodynasty.gdynworld.internal.npc.ai.path;

import java.util.concurrent.atomic.AtomicLong;

/** 后台寻路的计数（{@code /lordera workers} 显示）。 */
public final class PathStats {
    private static final AtomicLong SUBMITTED = new AtomicLong(), FINISHED = new AtomicLong(), DROPPED = new AtomicLong(),
            NANOS = new AtomicLong(), SECTIONS = new AtomicLong();

    private PathStats() {}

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

    public static String summary() {
        long n = Math.max(1, FINISHED.get());
        return "paths submitted=" + SUBMITTED.get() + " finished=" + FINISHED.get() + " dropped=" + DROPPED.get()
                + " avg=" + String.format("%.2f", NANOS.get() / 1e6 / n) + "ms sections/req=" + (SECTIONS.get() / Math.max(1, SUBMITTED.get()));
    }
}
