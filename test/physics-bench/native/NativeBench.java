package com.gaodynasty.gdynworld.internal.physics.solver;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Random;

/** 一堆箱子掉下来，量完整的一刻（3 个物理步）和其中求解那一段。每种规模、线程数一行。 */
public final class NativeBench {
    private static World pile(int n) {
        World w = new World();
        for (int x = -48; x < 48; x++) for (int z = -48; z < 48; z++) w.terrain.set(x, -1, z, true);
        w.sleeping = false;
        Random r = new Random(3);
        for (int i = 0; i < n; i++) {
            float yaw = r.nextFloat(), tilt = r.nextFloat() * 0.2F;
            int b = w.add(Shape.box(0.3 + r.nextDouble() * 0.3, 0.3 + r.nextDouble() * 0.3, 0.5, 1), i % 16 * 1.3 - 10, 1 + i / 256 * 1.3, i / 16 % 16 * 1.3 - 10);
            double[] at = new double[3];
            w.position(b, at);
            w.setPose(b, at[0], at[1], at[2], tilt, yaw, 0, 1);
        }
        return w;
    }

    public static void main(String[] a) throws Exception {
        while (!Kernel.INSTANCE.ready()) Thread.sleep(20);
        for (int n : new int[]{200, 1000, 4096}) for (int threads : new int[]{1, 4}) run(n, threads, n == 200 ? 600 : n == 1000 ? 240 : 80);
    }

    private static void run(int n, int threads, int ticks) throws Exception {
        World w = pile(n);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(Math.max(1, threads - 1), r -> {
            Thread t = new Thread(r);
            t.setDaemon(true);
            return t;
        });
        double[] whole = new double[ticks], solve = new double[ticks], copy = new double[ticks];
        double[] phases = new double[5];
        for (int i = 0; i < 100; i++) tick(w, threads, pool, null);
        long gcs = gcs(), bytes = bytes();
        double most = 0, deep = 0;
        long contacts = 0;
        for (int i = 0; i < ticks; i++) {
            double[] out = new double[7];
            long t = System.nanoTime();
            tick(w, threads, pool, out);
            whole[i] = (System.nanoTime() - t) / 1e6;
            solve[i] = out[3];
            copy[i] = out[5];
            for (int k = 0; k < 5; k++) phases[k] += out[k] / ticks;
            contacts += w.contacts();
        }
        bytes = bytes() - bytes;
        gcs = gcs() - gcs;
        long hash = 0;
        double[] p = new double[3];
        float[] v = new float[6];
        double height = 0, energy = 0, low = 9;
        for (int b = 1; b <= n; b++) {
            w.position(b, p);
            w.velocity(b, v);
            for (double d : p) hash = hash * 31 + Double.doubleToLongBits(d);
            for (float f : v) hash = hash * 31 + Float.floatToIntBits(f + 0F);
            for (float f : v) most = Math.max(most, Math.abs(f));
            height += p[1] / n;
            low = Math.min(low, p[1]);
        }
        Arrays.sort(whole);
        Arrays.sort(solve);
        Arrays.sort(copy);
        System.out.printf(java.util.Locale.ROOT, "{\"n\":%d,\"threads\":%d,\"contacts\":%d,\"whole\":%.4f,\"whole95\":%.4f,\"solve\":%.4f,\"copy\":%.4f,\"phases\":%s,\"kb\":%.1f,\"gc\":%d,\"hash\":\"%x\",\"height\":%.5f,\"low\":%.4f,\"fastest\":%.3f}%n",
                n, threads, contacts / ticks, whole[ticks / 2], whole[ticks * 95 / 100], solve[ticks / 2], copy[ticks / 2], Arrays.toString(phases), bytes / 1024.0 / ticks, gcs, hash, height, low, most);
        // 从同一个状态走一秒，落地撞上了但还没散开：看各种写法差多少。再往后一点误差就会让整堆散得不同
        World one = pile(n);
        Crew none = new Crew();
        for (int i = 0; i < 60; i++) one.step(1 / 60F, none);
        StringBuilder s = new StringBuilder("STATE " + n + " " + threads);
        for (int b = 1; b <= Math.min(n, 1000); b++) {
            one.position(b, p);
            one.velocity(b, v);
            for (double d : p) s.append(' ').append((float) d);
            for (float f : v) s.append(' ').append(f);
        }
        System.out.println(s);
        pool.shutdownNow();
    }

    private static void tick(World w, int threads, java.util.concurrent.ExecutorService pool, double[] out) throws Exception {
        Crew c = new Crew();
        var left = new java.util.concurrent.CountDownLatch(threads - 1);
        for (int i = 1; i < threads; i++) pool.execute(() -> {
            try {
                c.help();
            } finally {
                left.countDown();
            }
        });
        for (int i = 0; i < 3; i++) {
            w.step(1 / 60F, c);
            if (out == null) continue;
            for (int k = 0; k < 5; k++) out[k] += w.nanos[k] / 1e6;
            out[5] += Native.copied / 1e6;
        }
        c.close();
        left.await();
    }

    private static long gcs() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(GarbageCollectorMXBean::getCollectionCount).sum();
    }

    private static long bytes() {
        return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean()).getTotalThreadAllocatedBytes();
    }
}
