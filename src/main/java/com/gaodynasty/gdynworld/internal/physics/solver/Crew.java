package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

/**
 * 几个线程一起做一个物理步。带头的线程按顺序发布一段段活，来帮忙的（{@link #help}）领块做；带头的自己也领，
 * 所以没人来帮也一定能做完。块之间互不相干，谁做哪块不影响结果。
 */
public final class Crew {
    private static final class Job {
        final IntConsumer body;
        final int n;
        final AtomicInteger next = new AtomicInteger(), done = new AtomicInteger();

        Job(int n, IntConsumer body) {
            this.n = n;
            this.body = body;
        }

        void work(Crew crew) {
            int i;
            while ((i = next.getAndIncrement()) < n) {
                try {
                    body.accept(i);
                } catch (Throwable t) {
                    crew.error = t;
                } finally {
                    done.incrementAndGet();
                }
            }
        }
    }

    private volatile Job job;
    private volatile boolean closed;
    private volatile Throwable error;
    private final AtomicInteger helpers = new AtomicInteger();

    /** 来帮忙，直到这一步做完。 */
    public void help() {
        helpers.incrementAndGet();
        try {
            int idle = 0;
            while (!closed) {
                Job j = job;
                if (j != null && j.next.get() < j.n) {
                    j.work(this);
                    idle = 0;
                } else if (++idle > 20000) {
                    Thread.yield();
                } else {
                    Thread.onSpinWait();
                }
            }
        } finally {
            helpers.decrementAndGet();
        }
    }

    public void close() {
        closed = true;
    }

    /** 带头的线程调：做完 n 块才返回。 */
    void run(int n, IntConsumer body) {
        if (n <= 0) return;
        if (n == 1 || helpers.get() == 0) {
            for (int i = 0; i < n; i++) body.accept(i);
            return;
        }
        Job j = new Job(n, body);
        job = j;
        j.work(this);
        while (j.done.get() < n) Thread.onSpinWait();
        job = null;
        Throwable t = error;
        if (t != null) {
            error = null;
            throw new IllegalStateException("physics step failed", t);
        }
    }
}
