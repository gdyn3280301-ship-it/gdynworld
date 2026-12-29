package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.gpu.Gpu;
import com.gaodynasty.gdynworld.internal.gpu.GpuJob;
import com.mojang.logging.LogUtils;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/** Experimental. Only terrain masks cross the device boundary, never worlds, entities or paths. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class MarchGpu {
    static final int IN_BYTES = 144 * 5 * 4, OUT_BYTES = (144 * 144 + 256) * 4;
    private static volatile Session session;
    private MarchGpu() {}

    @SubscribeEvent
    static void start(ServerStartedEvent event) {
        Session next = new Session(event.getServer().isDedicatedServer());
        session = next;
        if (next.dedicated && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.marchGpu())
            next.prepare();
    }

    @SubscribeEvent
    static void stop(ServerStoppingEvent event) {
        Session previous = session;
        session = null;
        if (previous != null) previous.close();
    }

    static short[] tryBuild(short[] grid) {
        Session s = session;
        if (s == null || !Workers.onWorker()) return null;
        return s.submit(grid);
    }

    static String summary() {
        Session s = session;
        if (s == null || s.attempts.sum() == 0) return "";
        return " marchGpu=" + (s.dedicated ? "OpenCL" : "OpenGL") + (s.failed ? "(disabled)" : "")
                + " delivered=" + s.delivered.sum() + "/" + s.attempts.sum()
                + " busy=" + s.busy.sum() + " timeout=" + s.timeout.sum()
                + " overflow=" + s.overflow.sum() + " verified=" + s.verified.sum()
                + " mismatch=" + s.mismatch.sum();
    }

    private static final class Session {
        final boolean dedicated;
        final boolean verifyAll = Boolean.getBoolean("lordera.marchGpu.verify");
        final AtomicBoolean occupied = new AtomicBoolean();
        final LongAdder attempts = new LongAdder(), busy = new LongAdder(), delivered = new LongAdder(),
                timeout = new LongAdder(), overflow = new LongAdder(), verified = new LongAdder(), mismatch = new LongAdder();
        volatile boolean failed;
        private ExecutorService executor;
        private MarchOpenCL cl;
        private ByteBuffer mask;

        Session(boolean dedicated) { this.dedicated = dedicated; }

        private ExecutorService owner() {
            if (executor == null) executor = Executors.newSingleThreadExecutor(r -> {
                Thread thread = new Thread(r, "LordEra-MarchGPU");
                thread.setDaemon(true);
                return thread;
            });
            return executor;
        }

        synchronized void prepare() {
            if (failed || !occupied.compareAndSet(false, true)) return;
            owner().execute(() -> {
                try {
                    if (cl == null) cl = new MarchOpenCL();
                } catch (Exception | LinkageError e) {
                    failed = true;
                    LogUtils.getLogger().warn("OpenCL march unavailable, using CPU", e);
                } finally {
                    occupied.set(false);
                }
            });
        }

        short[] submit(short[] grid) {
            attempts.increment();
            if (failed) return null;
            if (!occupied.compareAndSet(false, true)) {
                busy.increment();
                return null;
            }
            // A timed-out caller immediately starts CPU BFS and mutates its own grid.
            short[] copy = grid.clone();
            CompletableFuture<short[]> done = new CompletableFuture<>();
            synchronized (this) {
                if (failed) return null;
                owner().execute(() -> {
                    short[] result = null;
                    try {
                        result = dispatch(copy);
                    } catch (Exception | LinkageError e) {
                        failed = true;
                        LogUtils.getLogger().warn("GPU march disabled for this server session, using CPU", e);
                    } finally {
                        occupied.set(false);
                        done.complete(result);
                    }
                });
            }
            try {
                short[] result = done.get(4, TimeUnit.MILLISECONDS);
                if (result != null) delivered.increment();
                return result;
            } catch (TimeoutException e) {
                timeout.increment();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                failed = true;
            }
            return null;
        }

        private short[] dispatch(short[] grid) throws Exception {
            if (mask == null) mask = GpuJob.buffer(IN_BYTES);
            mask.clear();
            for (int z=0; z<144; z++) {
                for (int x=0; x<144; x+=32) {
                    int word = 0;
                    for (int b=0; b<Math.min(32,144-x); b++)
                        if (grid[z*144+x+b] != -2) word |= 1 << b;
                    mask.putInt(word);
                }
            }
            mask.flip();
            ByteBuffer out;
            if (dedicated) {
                if (cl == null) cl = new MarchOpenCL();
                out = cl.compute(mask);
            } else {
                var backend = Gpu.backend();
                if (backend == null || backend.failed()) throw new IllegalStateException("No GL compute backend");
                var job = new GpuJob("march", 1, 128).input(0, mask).output(1, OUT_BYTES);
                out = backend.submit(job).get(10, TimeUnit.SECONDS)[0];
            }
            for (int i=grid.length; i<grid.length+256; i++) {
                if (out.getInt(i*4) != 0) {
                    overflow.increment();
                    return null;
                }
            }
            short[] result = new short[grid.length];
            for (int i=0; i<grid.length; i++) {
                int value = out.getInt(i*4);
                if (value < -2 || value >= 128 || (grid[i] == -2) != (value == -2)
                        || (grid[i] == 0) != (value == 0)) throw invalid(i);
                result[i] = (short)value;
            }
            if (verifyAll || verified.sum() == 0) {
                MarchField.expand(grid);
                int index = Arrays.mismatch(grid, result);
                if (index >= 0) throw invalid(index);
                verified.increment();
            }
            return result;
        }

        private IllegalStateException invalid(int index) {
            mismatch.increment();
            return new IllegalStateException("Invalid GPU distance at " + index%144 + "," + index/144);
        }

        synchronized void close() {
            failed = true;
            if (executor != null) {
                executor.execute(() -> { if (cl != null) cl.close(); });
                executor.shutdown();
            }
        }
    }
}
