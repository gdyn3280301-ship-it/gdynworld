package com.gaodynasty.gdynworld.internal.gpu;

import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

/**
 * GPU 计算入口（可选）。服务端设置 {@code performance.gpu} 打开、并且本机有能用的后端时，任务交给显卡；否则按任务自带的 CPU 版本
 * 在线程池里算。调用方拿到的都是同一种结果，不用管跑在哪。
 * <p>
 * 用法和 {@code Workers} 一样是「主线程准备 → 别处算 → 回主线程用」：
 * <pre>{@code
 * Gpu.run(job).thenAccept(out -> Workers.onServer(() -> use(out)));   // 或 Workers.deliver(Gpu.run(job), ticket, this::use)
 * }</pre>
 * 延迟：一次来回（上传、计算、取回）一般一到几毫秒，加上排队，结果通常下一刻或下下刻到。适合「晚一两刻知道也行」的批量工作。
 */
public final class Gpu {
    private Gpu() {}

    @Nullable
    private static volatile GpuBackend backend;

    private static final AtomicLong GPU_JOBS = new AtomicLong(), CPU_JOBS = new AtomicLong(), FAILED = new AtomicLong();

    /** 客户端启动时装上（专用服务器上没有）。 */
    public static void install(GpuBackend b) {
        backend = b;
    }

    @Nullable
    public static GpuBackend backend() {
        return backend;
    }

    /** 这一刻交任务会不会上 GPU。 */
    public static boolean active() {
        GpuBackend b = backend;
        return b != null && !b.failed() && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.gpu();
    }

    /** 交任务：GPU 能用就上 GPU（出错退回 CPU），否则直接 CPU。 */
    public static CompletableFuture<ByteBuffer[]> run(GpuJob job) {
        return active() ? onGpu(job) : onCpu(job);
    }

    /** 同 {@link #run(GpuJob)}；只要这次没在显卡上跑成（GPU 关着、没有、出错），就先调 {@code onGpuFailure}（比如作废常驻缓冲的记账）。 */
    public static CompletableFuture<ByteBuffer[]> run(GpuJob job, Runnable onGpuFailure) {
        if (!active()) {
            onGpuFailure.run();   // 没上显卡：常驻缓冲没收到这次的改动
            return onCpu(job);
        }
        GpuBackend b = backend;
        GPU_JOBS.incrementAndGet();
        return b.submit(job).handle((out, err) -> {
            if (err == null) {
                return CompletableFuture.completedFuture(out);
            }
            FAILED.incrementAndGet();
            onGpuFailure.run();
            com.mojang.logging.LogUtils.getLogger().warn("GPU job {} failed, using CPU", job.kernel, err);
            return onCpu(job);
        }).thenCompose(f -> f);
    }

    /** 强制上 GPU（测试用）；后端没有或初始化失败时退回 CPU。 */
    public static CompletableFuture<ByteBuffer[]> onGpu(GpuJob job) {
        GpuBackend b = backend;
        if (b == null || b.failed()) {
            return onCpu(job);
        }
        GPU_JOBS.incrementAndGet();
        return b.submit(job).handle((out, err) -> {
            if (err == null) {
                return CompletableFuture.completedFuture(out);
            }
            FAILED.incrementAndGet();
            com.mojang.logging.LogUtils.getLogger().warn("GPU job {} failed, using CPU", job.kernel, err);
            return onCpu(job);
        }).thenCompose(f -> f);
    }

    public static CompletableFuture<ByteBuffer[]> onCpu(GpuJob job) {
        CPU_JOBS.incrementAndGet();
        return Workers.async(() -> job.cpu.apply(job));
    }

    /** 一行状态（{@code /lordera gpu}）。 */
    public static String summary() {
        GpuBackend b = backend;
        String dev = b == null ? "none" : b.failed() ? "failed" : b.ready() ? b.name() : "not started";
        return dev + (com.gaodynasty.gdynworld.internal.config.GdynServerConfig.gpu() ? ", on" : ", off")
                + ", jobs gpu " + GPU_JOBS.get() + " / cpu " + CPU_JOBS.get() + " / failed " + FAILED.get()
                + com.gaodynasty.gdynworld.internal.npc.ai.path.PathStats.gpuSummary()
                + com.gaodynasty.gdynworld.internal.physics.backend.WaveGpu.summary();
    }
}
