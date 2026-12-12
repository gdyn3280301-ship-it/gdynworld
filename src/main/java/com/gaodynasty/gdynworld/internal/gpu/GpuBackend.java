package com.gaodynasty.gdynworld.internal.gpu;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;

/**
 * 真正跑在显卡上的那一层。现在只有客户端的 OpenGL 4.3 计算着色器（{@code GlComputeBackend}，单人 / 局域网开房时服务端和客户端在同一个进程，
 * 用得上本机显卡）。之后可以加别的（比如给无显示器的 Linux 专用服务器用 EGL 或 OpenCL），接口不变。
 */
public interface GpuBackend {
    /** 显示名（显卡型号、驱动版本）；还没初始化完是 null。 */
    String name();

    /** 能用了。 */
    boolean ready();

    /** 初始化失败了（以后都走 CPU）。 */
    boolean failed();

    /** 交一个任务；结果的 future 在 GPU 线程上完成（不是主线程）。可以在任意线程调用。 */
    CompletableFuture<ByteBuffer[]> submit(GpuJob job);
}
