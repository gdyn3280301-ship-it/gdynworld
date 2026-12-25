package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL44;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * 每帧临时画的那些零碎顶点（文字、界面、实体、粒子）写进一块一直映射着的显存，一圈一圈往后写。
 * 原版每画一次都让驱动重新分一块显存再拷过去。写到一格之前先等显卡用完那一格，平时早就用完了，不会真的等。
 */
public final class StreamBuffer {
    private static final int PART = 2 << 20, PARTS = 8;
    /** 太大的自己单独传更划算，也免得一下占掉一整格。 */
    private static final int MOST = PART / 4;
    /** 着色器会用顶点编号算是第几个角，起点对齐到这个数的倍数，余数就和从零开始一样。 */
    private static final int CORNERS = 24;

    private static int buffer;
    private static boolean tried;
    private static long address;
    private static int next;
    private static final long[] fences = new long[PARTS];
    private static long puts, waits;

    private StreamBuffer() {}

    public static int id() {
        return buffer;
    }

    /** {写了几次, 其中几次等了显卡}。 */
    public static long[] stats() {
        return new long[]{puts, waits};
    }

    /** 写进去，返回从第几个顶点开始；放不了返回 -1。 */
    public static int vertices(ByteBuffer data, int stride) {
        int at = put(data, stride * CORNERS);
        return at < 0 ? -1 : at / stride;
    }

    /** 写进去，返回从第几个字节开始；放不了返回 -1。 */
    public static int indices(ByteBuffer data) {
        return put(data, 4);
    }

    private static int put(ByteBuffer data, int align) {
        int size = data.remaining();
        if (size > MOST || !GdynClientConfig.streamUploads() || !ready()) return -1;
        int at = (next + align - 1) / align * align;
        int part = Math.max(0, next - 1) / PART;
        if (at + size > PART * PARTS) at = 0;
        int last = (at + size - 1) / PART;
        for (int p = part; p != last; ) {
            // 刚写进这一格的可能还没画，所以给上一格立牌子
            fences[(p + PARTS - 1) % PARTS] = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            p = (p + 1) % PARTS;
            free(p);
        }
        MemoryUtil.memCopy(MemoryUtil.memAddress(data), address + at, size);
        next = at + size;
        puts++;
        return at;
    }

    private static void free(int part) {
        long fence = fences[part];
        if (fence == 0) return;
        if (GL32.glClientWaitSync(fence, 0, 0) == GL32.GL_TIMEOUT_EXPIRED) {
            waits++;
            while (GL32.glClientWaitSync(fence, GL32.GL_SYNC_FLUSH_COMMANDS_BIT, 100_000_000L) == GL32.GL_TIMEOUT_EXPIRED) ;
        }
        GL32.glDeleteSync(fence);
        fences[part] = 0;
    }

    private static boolean ready() {
        if (tried) return buffer != 0;
        tried = true;
        var caps = GL.getCapabilities();
        if (!caps.OpenGL44 && !caps.GL_ARB_buffer_storage) return false;
        int flags = GL30.GL_MAP_WRITE_BIT | GL44.GL_MAP_PERSISTENT_BIT | GL44.GL_MAP_COHERENT_BIT;
        int id = GL15.glGenBuffers();
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, id);
        GL44.glBufferStorage(GL15.GL_ARRAY_BUFFER, (long) PART * PARTS, flags);
        address = GL30.nglMapBufferRange(GL15.GL_ARRAY_BUFFER, 0, (long) PART * PARTS, flags);
        if (address == 0) {
            GL15.glDeleteBuffers(id);
            return false;
        }
        buffer = id;
        return true;
    }
}
