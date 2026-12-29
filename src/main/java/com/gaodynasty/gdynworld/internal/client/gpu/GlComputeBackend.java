package com.gaodynasty.gdynworld.internal.client.gpu;

import com.gaodynasty.gdynworld.internal.gpu.GpuBackend;
import com.gaodynasty.gdynworld.internal.gpu.GpuJob;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GLCapabilities;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * OpenGL 4.3 计算着色器后端。
 * <ul>
 *   <li><b>自己的上下文</b>：第一次用时在渲染线程建一个看不见的 1×1 窗口（GLFW 要求在主线程建窗口），不和 Minecraft 的上下文共享，
 *       然后交给专门的「Lordera GPU」线程用。渲染完全不受影响，GPU 线程也不碰 Minecraft 的渲染状态。</li>
 *   <li><b>流水线</b>：每个任务上传 → 派发 → 插一个栅栏（fence）就去做下一个，不原地等；栅栏到了再取回结果。这样传输和计算能叠起来。</li>
 *   <li><b>计算核</b>从 jar 里的 {@code assets/gdynworld/packs/local/shaders/compute/<名字>.comp} 读，编译一次缓存。</li>
 * </ul>
 * 需要 OpenGL 4.3（Windows / Linux 的独显和近几年的核显都有；macOS 只有 4.1，会标记失败退回 CPU）。
 * 现在每个任务新建、删除缓冲；以后可以按大小留着复用（省掉分配）。
 */
public final class GlComputeBackend implements GpuBackend {
    private static final Logger LOGGER = LogUtils.getLogger();

    private record Task(GpuJob job, CompletableFuture<ByteBuffer[]> result) {}

    private record InFlight(Task task, int[] buffers, int[] outputs, long fence) {}

    private final LinkedBlockingQueue<Task> queue = new LinkedBlockingQueue<>();
    private final Map<String, Integer> programs = new HashMap<>();
    private volatile boolean started, ready, failed;
    @Nullable
    private volatile String name;
    private long window;

    @Override
    public String name() {
        return name;
    }

    @Override
    public boolean ready() {
        return ready;
    }

    @Override
    public boolean failed() {
        return failed;
    }

    @Override
    public CompletableFuture<ByteBuffer[]> submit(GpuJob job) {
        CompletableFuture<ByteBuffer[]> f = new CompletableFuture<>();
        if (failed) {
            f.completeExceptionally(new IllegalStateException("GPU backend failed to start"));
            return f;
        }
        queue.add(new Task(job, f));
        start();
        return f;
    }

    private synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        Minecraft.getInstance().execute(() -> {
            try {
                long previous = GLFW.glfwGetCurrentContext();
                GLFW.glfwDefaultWindowHints();
                GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
                GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 4);
                GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 3);
                GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
                window = GLFW.glfwCreateWindow(1, 1, "Lord Era GPU", 0L, 0L);
                GLFW.glfwDefaultWindowHints();
                GLFW.glfwMakeContextCurrent(previous);   // 渲染线程换回 Minecraft 自己的上下文
                if (window == 0L) {
                    fail("no OpenGL 4.3 context", null);
                    return;
                }
                Thread t = new Thread(this::loop, "Lordera GPU");
                t.setDaemon(true);
                t.start();
            } catch (Throwable e) {
                fail("window creation failed", e);
            }
        });
    }

    private void fail(String why, @Nullable Throwable e) {
        LOGGER.warn("GPU compute unavailable: {}", why, e);
        failed = true;
        for (Task t; (t = queue.poll()) != null; ) {
            t.result.completeExceptionally(new IllegalStateException(why));
        }
    }

    private void loop() {
        GLCapabilities caps;
        try {
            GLFW.glfwMakeContextCurrent(window);
            caps = GL.createCapabilities();
        } catch (Throwable e) {
            fail("context failed", e);
            return;
        }
        if (!caps.OpenGL43) {
            fail("OpenGL 4.3 not supported", null);
            return;
        }
        name = GL43C.glGetString(GL43C.GL_RENDERER) + " (" + GL43C.glGetString(GL43C.GL_VERSION) + ")";
        ready = true;
        LOGGER.info("GPU compute ready: {}", name);
        List<InFlight> flying = new ArrayList<>();
        while (true) {
            try {
                Task next = flying.isEmpty() ? queue.take() : queue.poll(200, TimeUnit.MICROSECONDS);
                while (next != null) {
                    InFlight f = dispatch(next);
                    if (f != null) {
                        flying.add(f);
                    }
                    next = queue.poll();
                }
                GL43C.glFlush();
                flying.removeIf(this::collect);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable e) {
                LOGGER.error("GPU loop error", e);
            }
        }
    }

    /** 常驻缓冲：名字 → (缓冲, 容量)。 */
    private final Map<String, long[]> residents = new HashMap<>();

    private int resident(String name, long capacity) {
        long[] r = residents.get(name);
        if (r == null || r[1] != capacity) {
            if (r != null) {
                GL43C.glDeleteBuffers((int) r[0]);
            }
            int b = GL43C.glGenBuffers();
            GL43C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, b);
            GL43C.glBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, capacity, GL43C.GL_DYNAMIC_DRAW);
            r = new long[] {b, capacity};
            residents.put(name, r);
        }
        return (int) r[0];
    }

    /** 上传输入和常驻缓冲改了的段、建输出、派发、插栅栏。出错就让这一个任务失败（调用方退回 CPU）。 */
    @Nullable
    private InFlight dispatch(Task task) {
        GpuJob job = task.job();
        List<Integer> owned = new ArrayList<>();
        int[] outs = new int[job.outputs()];
        try {
            int program = program(job.kernel());
            int o = 0;
            for (var bind : job.bindings()) {
                int buffer;
                switch (bind) {
                    case GpuJob.In in -> {
                        buffer = GL43C.glGenBuffers();
                        owned.add(buffer);
                        GL43C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, buffer);
                        GL43C.glBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, in.data().duplicate().rewind(), GL43C.GL_STREAM_DRAW);
                        GL43C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, in.index(), buffer);
                    }
                    case GpuJob.Out out -> {
                        buffer = GL43C.glGenBuffers();
                        owned.add(buffer);
                        outs[o++] = buffer;
                        GL43C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, buffer);
                        GL43C.glBufferData(GL43C.GL_SHADER_STORAGE_BUFFER, out.bytes(), GL43C.GL_STREAM_READ);
                        GL43C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, out.index(), buffer);
                    }
                    case GpuJob.Res res -> {
                        buffer = resident(res.name(), res.capacity());
                        GL43C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, buffer);
                        for (GpuJob.Patch p : res.patches()) {
                            GL43C.glBufferSubData(GL43C.GL_SHADER_STORAGE_BUFFER, p.offset(), p.data().duplicate().rewind());
                        }
                        GL43C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, res.index(), buffer);
                    }
                }
            }
            GL43C.glUseProgram(program);
            GL43C.glUniform4i(0, job.param(0), job.param(1), job.param(2), job.param(3));
            GL43C.glDispatchCompute(job.groups(), 1, 1);
            GL43C.glMemoryBarrier(GL43C.GL_BUFFER_UPDATE_BARRIER_BIT);
            long fence = GL43C.glFenceSync(GL43C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            return new InFlight(task, owned.stream().mapToInt(Integer::intValue).toArray(), outs, fence);
        } catch (Throwable e) {
            owned.forEach(GL43C::glDeleteBuffers);
            task.result().completeExceptionally(e);
            return null;
        }
    }

    /** 栅栏到了就取回、收拾，返回 true；还没到返回 false。 */
    private boolean collect(InFlight f) {
        int status = GL43C.glClientWaitSync(f.fence(), 0, 0L);
        if (status != GL43C.GL_ALREADY_SIGNALED && status != GL43C.GL_CONDITION_SATISFIED) {
            if (status == GL43C.GL_WAIT_FAILED) {
                GL43C.glDeleteSync(f.fence());
                GL43C.glDeleteBuffers(f.buffers());
                f.task().result().completeExceptionally(new IllegalStateException("glClientWaitSync failed"));
                return true;
            }
            return false;
        }
        GpuJob job = f.task().job();
        ByteBuffer[] out = new ByteBuffer[job.outputs()];
        for (int o = 0; o < out.length; o++) {
            out[o] = GpuJob.buffer(job.outputBytes(o));
            GL43C.glBindBuffer(GL43C.GL_SHADER_STORAGE_BUFFER, f.outputs()[o]);
            GL43C.glGetBufferSubData(GL43C.GL_SHADER_STORAGE_BUFFER, 0L, out[o]);
        }
        GL43C.glDeleteSync(f.fence());
        GL43C.glDeleteBuffers(f.buffers());
        f.task().result().complete(out);
        return true;
    }

    private int program(String kernel) throws IOException {
        Integer cached = programs.get(kernel);
        if (cached != null) {
            return cached;
        }
        String path = "/assets/gdynworld/packs/local/shaders/compute/" + kernel + ".comp";
        String src;
        if (GlComputeBackend.class.getResource(path) == null)
            path = "/assets/gdynworld/shaders/compute/" + kernel + ".comp";
        try (InputStream in = GlComputeBackend.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("Missing compute kernel " + path);
            }
            src = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        int shader = GL43C.glCreateShader(GL43C.GL_COMPUTE_SHADER);
        GL43C.glShaderSource(shader, src);
        GL43C.glCompileShader(shader);
        if (GL43C.glGetShaderi(shader, GL43C.GL_COMPILE_STATUS) == 0) {
            String log = GL43C.glGetShaderInfoLog(shader);
            GL43C.glDeleteShader(shader);
            throw new IOException("Kernel " + kernel + " failed to compile: " + log);
        }
        int program = GL43C.glCreateProgram();
        GL43C.glAttachShader(program, shader);
        GL43C.glLinkProgram(program);
        GL43C.glDeleteShader(shader);
        if (GL43C.glGetProgrami(program, GL43C.GL_LINK_STATUS) == 0) {
            String log = GL43C.glGetProgramInfoLog(program);
            GL43C.glDeleteProgram(program);
            throw new IOException("Kernel " + kernel + " failed to link: " + log);
        }
        programs.put(kernel, program);
        return program;
    }
}
