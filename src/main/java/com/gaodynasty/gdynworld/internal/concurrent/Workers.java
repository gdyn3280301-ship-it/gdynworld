package com.gaodynasty.gdynworld.internal.concurrent;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * 领主纪元的线程池（整个游戏进程一份，客户端和内置服务端共用，守护线程，随进程结束）。
 * <ul>
 *   <li><b>计算</b>（{@link #compute}）：短的纯计算，{@code ForkJoinPool}，线程数默认「核数 - 2」（至少 1，JVM 参数
 *       {@code -Dlordera.workers=N} 可改）。{@link #parallelFor} 把一段下标切块分给它，主线程也一起算，算完才返回。</li>
 *   <li><b>后台</b>（{@link #background}）：会卡住的活：读写文件、联网、编译脚本。两个线程，不和计算抢。</li>
 *   <li><b>交回服务端主线程</b>（{@link #onServer}）：后台算完的结果在服务端刻开始时应用，每刻最多花 {@link #APPLY_BUDGET_NANOS}，
 *       剩下的下一刻接着做。</li>
 * </ul>
 * <b>规矩</b>：池子里的代码不碰世界（方块、实体、建筑、脚本宿主）。要用世界的数据，先在主线程拍一份只读快照，算完再交回主线程，
 * 应用前查一下当初的对象还在不在、版本变没变（{@link Ticket}）。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Workers {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 主线程每刻应用后台结果最多花多久（纳秒）。 */
    public static final long APPLY_BUDGET_NANOS = 2_000_000L;
    /** {@link #parallelFor} 每块至少多少个下标（太小的切块不值得分出去）。 */
    private static final int MIN_GRAIN = 64;

    private static final int THREADS = Math.max(1, Integer.getInteger("lordera.workers",
            Runtime.getRuntime().availableProcessors() - 2));

    private static final ForkJoinPool COMPUTE = new ForkJoinPool(THREADS, pool -> {
        ForkJoinWorkerThread t = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
        t.setName("Lord Era worker #" + t.getPoolIndex());
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);   // 别和服务端主线程、渲染线程抢
        return t;
    }, (t, e) -> LOGGER.error("Uncaught error in {}", t.getName(), e), true);

    private static final AtomicInteger BACKGROUND_IDS = new AtomicInteger();
    private static final ExecutorService BACKGROUND = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
        Thread t = new BackgroundThread(r, "Lord Era background #" + BACKGROUND_IDS.incrementAndGet());
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    // Only for long-queued, single-claim work. Never block the server or borrow the IO pool.
    private static final ThreadPoolExecutor RESCUE = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new java.util.concurrent.ArrayBlockingQueue<>(64), r -> {
                Thread t = new BackgroundThread(r, "Lord Era delayed work");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                return t;
            });

    public static boolean tryRescue(Runnable task) {
        try {
            RESCUE.execute(task);
            return true;
        } catch (java.util.concurrent.RejectedExecutionException full) {
            return false;
        }
    }

    private static final ConcurrentLinkedQueue<Runnable> SERVER_QUEUE = new ConcurrentLinkedQueue<>();

    private static final AtomicLong SUBMITTED = new AtomicLong(), FAILED = new AtomicLong(), APPLIED = new AtomicLong();

    static {
        ((ThreadPoolExecutor) BACKGROUND).allowCoreThreadTimeOut(true);
    }

    private Workers() {}

    /** 当前线程是不是领主纪元的计算或后台线程（这些线程上不跑脚本、不碰世界）。 */
    public static boolean onWorker() {
        Thread t = Thread.currentThread();
        return t instanceof ForkJoinWorkerThread w ? w.getPool() == COMPUTE : t instanceof BackgroundThread;
    }

    private static final class BackgroundThread extends Thread {
        BackgroundThread(Runnable r, String name) {
            super(r, name);
        }
    }

    /** Admission limit for optional CPU work. Never block or resize the compute pool
     * while a physics crew or a pathfinding job may be awaiting a completion. */
    public static int spareThreads(int cap) {
        int idle = THREADS - COMPUTE.getActiveThreadCount();
        if (COMPUTE.hasQueuedSubmissions()) idle = 1;
        return Math.max(1, Math.min(idle, com.gaodynasty.gdynworld.api.script.ServerLoad.share(cap)));
    }

    public static int threads() {
        return THREADS;
    }

    public static Executor compute() {
        return COMPUTE;
    }

    public static Executor background() {
        return BACKGROUND;
    }

    /** 在计算线程上算（短、纯计算）。出错时 future 异常完成，并记日志。 */
    public static <T> CompletableFuture<T> async(Supplier<T> work) {
        SUBMITTED.incrementAndGet();
        return CompletableFuture.supplyAsync(work, COMPUTE).whenComplete(Workers::logFailure);
    }

    /** 在后台线程做（IO、联网、编译）。 */
    public static <T> CompletableFuture<T> io(Supplier<T> work) {
        SUBMITTED.incrementAndGet();
        return CompletableFuture.supplyAsync(work, BACKGROUND).whenComplete(Workers::logFailure);
    }

    private static void logFailure(Object result, Throwable error) {
        if (error != null) {
            FAILED.incrementAndGet();
            LOGGER.warn("Background task failed", error);
        }
    }

    /** 交给服务端主线程，在下一刻开始时做（任何线程都能调）。服务器关掉时没做的直接丢掉。 */
    public static void onServer(Runnable work) {
        SERVER_QUEUE.add(work);
    }

    /** 算完把结果交回服务端主线程（{@code ticket} 失效了就丢掉）；出错的不交回。 */
    public static <T> void deliver(CompletableFuture<T> future, Ticket ticket, Consumer<T> apply) {
        future.whenComplete((v, err) -> {
            if (err == null) {   // 过期只在主线程查（查的东西可能是世界里的）
                onServer(() -> {
                    if (!ticket.stale()) {
                        apply.accept(v);
                    }
                });
            }
        });
    }

    /**
     * 把 {@code [0, n)} 切块在计算线程上并行做完再返回（主线程也参与）。{@code body} 只能写自己那个下标的结果（比如 SoA 的一格），
     * 不碰世界、不互相依赖。量小或共享池正积压后台任务时直接在当前线程做。
     */
    public static void parallelFor(int n, IntConsumer body) {
        parallelFor(n, MIN_GRAIN, body);
    }

    /** Blocking range. A small grain is useful for expensive independent solves. */
    public static void parallelFor(int n, int minGrain, IntConsumer body) {
        if (minGrain < 1) throw new IllegalArgumentException("minGrain must be positive");
        if (n <= 0) {
            return;
        }
        // The caller needs the result this tick. Don't enqueue a blocking invoke
        // behind a burst of asynchronous jobs (e.g. simultaneous path requests).
        if (n / 2 < minGrain || THREADS <= 1 || COMPUTE.hasQueuedSubmissions()
                || COMPUTE.getActiveThreadCount() >= THREADS) {
            for (int i = 0; i < n; i++) {
                body.accept(i);
            }
            return;
        }
        int grain = Math.max(minGrain, n / (THREADS * 4));
        COMPUTE.invoke(new Range(0, n, grain, body));
    }

    private static final class Range extends RecursiveAction {
        private final int from, to, grain;
        private final IntConsumer body;

        Range(int from, int to, int grain, IntConsumer body) {
            this.from = from;
            this.to = to;
            this.grain = grain;
            this.body = body;
        }

        @Override
        protected void compute() {
            if (to - from <= grain) {
                for (int i = from; i < to; i++) {
                    body.accept(i);
                }
                return;
            }
            int mid = (from + to) >>> 1;
            // A failed task must not leave a sibling writing into a caller's reusable buffer.
            Range right = new Range(mid, to, grain, body);
            right.fork();
            try {
                new Range(from, mid, grain, body).compute();
            } finally {
                right.join();
            }
        }
    }

    /** 等计算线程上现有的活做完，最多等这么久。 */
    public static void settle(long millis) {
        COMPUTE.awaitQuiescence(millis, TimeUnit.MILLISECONDS);
    }

    /** 运行情况（调试、性能采样用）。 */
    public static String stats() {
        return "threads=" + THREADS + " compute(active=" + COMPUTE.getActiveThreadCount() + ", queued=" + COMPUTE.getQueuedSubmissionCount()
                + ") background(queued=" + ((ThreadPoolExecutor) BACKGROUND).getQueue().size() + ") serverQueue=" + SERVER_QUEUE.size()
                + " submitted=" + SUBMITTED.get() + " failed=" + FAILED.get() + " applied=" + APPLIED.get();
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Pre event) {
        if (SERVER_QUEUE.isEmpty()) {
            return;
        }
        long deadline = System.nanoTime() + APPLY_BUDGET_NANOS;
        Runnable r;
        while ((r = SERVER_QUEUE.poll()) != null) {
            try {
                r.run();
                APPLIED.incrementAndGet();
            } catch (Throwable t) {
                FAILED.incrementAndGet();
                LOGGER.error("Applying a background result failed", t);
            }
            if (System.nanoTime() > deadline) {
                break;
            }
        }
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent event) {
        RESCUE.getQueue().clear();
        SERVER_QUEUE.clear();
    }
}
