package com.gaodynasty.gdynworld.internal.chunk;

import com.gaodynasty.gdynworld.internal.mixin.TicketThrottlerAccessor;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * 把原版排成一队做的几步分给几个线程。装饰会写到周围一圈，所以占着 3×3；光照初始化要读完整的自己，占一格，一直占到状态写好，
 * 邻居的装饰才不会写在它读到一半的时候。别的步骤只写自己、只读邻居已经定下来的东西，不用占。
 */
public final class ChunkSteps {
    private static ForkJoinPool pool;
    private static int size;

    private record Job(int x, int z, int radius, Supplier<CompletableFuture<ChunkAccess>> work, CompletableFuture<ChunkAccess> done) {}

    private final LongOpenHashSet held = new LongOpenHashSet();
    // Each blocked job waits on exactly one held chunk. Unrelated completions do no work.
    private record Wait(long order, Job job) {}
    private long sequence;
    private final Long2ObjectOpenHashMap<ArrayList<Wait>> waiting = new Long2ObjectOpenHashMap<>();
    private final AtomicInteger busy = new AtomicInteger();

    public static synchronized ForkJoinPool pool() {
        int cores = Runtime.getRuntime().availableProcessors();
        var server = ServerLifecycleHooks.getCurrentServer();
        int n = ChunkConfig.threads > 0 ? ChunkConfig.threads : Math.max(1, server != null && server.isDedicatedServer() ? cores - 1 : cores - 3);
        if (pool == null || size != n) {
            if (pool != null) pool.shutdown();   // 已经交进去的照样做完
            size = n;
            pool = new ForkJoinPool(n, p -> {
                ForkJoinWorkerThread t = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(p);
                t.setName("Lordera chunks #" + t.getPoolIndex());
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 2);
                return t;
            }, null, true);
        }
        return pool;
    }

    public static boolean on() {
        return ChunkConfig.parallel;
    }

    /** 关掉以后，还有没做完的就接着这样走：在原队伍里直接做的那一步不看谁占着哪里。只在世界生成那条队伍里问。 */
    public boolean active() {
        return ChunkConfig.parallel || busy.get() > 0;
    }

    /** 玩家周围还有区块在排队进场。哪个线程都能问。 */
    public static boolean nearBusy(ServerLevel level) {
        return ((TicketThrottlerAccessor) level.getChunkSource().chunkMap.getDistanceManager()).gdynworld$throttler().hasWork();
    }

    public CompletableFuture<ChunkAccess> run(ChunkPos pos, ChunkStatus step, Supplier<CompletableFuture<ChunkAccess>> work) {
        int radius = step == ChunkStatus.FEATURES ? 1 : step == ChunkStatus.INITIALIZE_LIGHT ? 0 : step == ChunkStatus.SURFACE || step == ChunkStatus.CARVERS ? -1 : -2;
        if (radius == -2) return work.get();
        busy.incrementAndGet();
        var job = new Job(pos.x, pos.z, radius, work, new CompletableFuture<>());
        if (radius >= 0) synchronized (this) {
            if (!reserve(job, null)) return job.done;
        }
        start(job);
        return job.done;
    }

    private boolean reserve(Job j, Wait retry) {
        for (int x = -j.radius; x <= j.radius; x++) for (int z = -j.radius; z <= j.radius; z++) {
            long key = ChunkPos.asLong(j.x+x, j.z+z);
            if (!held.contains(key)) continue;
            waiting.computeIfAbsent(key, k -> new ArrayList<>()).add(retry == null ? new Wait(sequence++, j) : retry);
            return false;
        }
        hold(j);
        return true;
    }

    private void hold(Job j) {
        for (int x = -j.radius; x <= j.radius; x++) for (int z = -j.radius; z <= j.radius; z++) held.add(ChunkPos.asLong(j.x + x, j.z + z));
    }

    // 与换池共用锁。异步噪声计算也只持有提交入口，不能缓存已经 shutdown 的池。
    public static synchronized void submit(Runnable task) {
        pool().execute(task);
    }

    private void start(Job j) {
        try {
            submit(() -> {
                try {
                    j.work.get().whenComplete((chunk, error) -> finish(j, chunk, error));
                } catch (Throwable error) {
                    finish(j, null, error);
                }
            });
        } catch (RuntimeException error) {
            finish(j, null, error);
        }
    }

    private void finish(Job j, ChunkAccess chunk, Throwable error) {
        if (j.radius >= 0) release(j);
        busy.decrementAndGet();
        if (error != null) j.done.completeExceptionally(error);
        else j.done.complete(chunk);
    }

    private void release(Job j) {
        ArrayList<Wait> ready = null;
        synchronized (this) {
            for (int x = -j.radius; x <= j.radius; x++) for (int z = -j.radius; z <= j.radius; z++) {
                long key = ChunkPos.asLong(j.x+x, j.z+z);
                held.remove(key);
                var bucket = waiting.remove(key);
                if (bucket == null) continue;
                if (ready == null) ready = bucket;
                else ready.addAll(bucket);
            }
            if (ready == null) return;
            if (ready.size() > 1) ready.sort(java.util.Comparator.comparingLong(Wait::order));
            ready.removeIf(w -> !reserve(w.job, w));
        }
        for (Wait w : ready) start(w.job);
    }
}
