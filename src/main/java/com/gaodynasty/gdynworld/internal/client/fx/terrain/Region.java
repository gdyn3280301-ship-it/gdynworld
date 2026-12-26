package com.gaodynasty.gdynworld.internal.client.fx.terrain;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.opengl.GL32C.*;

/** 8×4×8 个区段共用的一块顶点缓冲。区段的网格在里面占一段，改了就换一段。 */
final class Region {
    static final int X = 8, Y = 4, Z = 8;
    private static final int LEAST = 1 << 14;

    final int x, y, z;
    /** 这次要画的区段，画之前现排。 */
    final List<SectionRenderDispatcher.RenderSection> seen = new ArrayList<>();
    int stamp;
    private int vao, buffer, room, used;
    /** 空着的，按位置排，挨着的已经并好：{从哪, 多长}。 */
    private final List<int[]> free = new ArrayList<>();

    Region(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    boolean empty() { return used == 0; }

    long bytes() { return (long) room * MeshRuns.STRIDE; }

    /** 要 n 个顶点的地方，返回从哪开始。 */
    int put(ByteBuffer data, int n) {
        int at = take(n);
        if (at < 0) {
            grow(Math.max(room + room / 2, room + n));
            at = take(n);
        }
        patch(data, at, n);
        return at;
    }

    void patch(ByteBuffer data, int at, int n) {
        Regions.stage(data);
        glBindBuffer(GL_COPY_WRITE_BUFFER, buffer);
        glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0, (long) at * MeshRuns.STRIDE, (long) n * MeshRuns.STRIDE);
        glBindBuffer(GL_COPY_READ_BUFFER, 0);
        glBindBuffer(GL_COPY_WRITE_BUFFER, 0);
    }

    void patchRanges(ByteBuffer data, int at, int[] spans, int count) {
        Regions.stage(data);
        glBindBuffer(GL_COPY_WRITE_BUFFER, buffer);
        int source = 0;
        for (int i = 0; i < count; i += 2) {
            int length = spans[i+1]-spans[i];
            glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, source,
                    (long)at * MeshRuns.STRIDE + spans[i], length);
            source += length;
        }
        glBindBuffer(GL_COPY_READ_BUFFER, 0);
        glBindBuffer(GL_COPY_WRITE_BUFFER, 0);
    }

    private int take(int n) {
        int best = -1;
        for (int i = 0; i < free.size(); i++) {
            int len = free.get(i)[1];
            if (len >= n && (best < 0 || len < free.get(best)[1])) best = i;
        }
        if (best < 0) return -1;
        int[] f = free.get(best);
        int at = f[0];
        f[0] += n;
        f[1] -= n;
        if (f[1] == 0) free.remove(best);
        used += n;
        return at;
    }

    void give(int at, int n) {
        used -= n;
        int i = 0;
        while (i < free.size() && free.get(i)[0] < at) i++;
        int[] before = i > 0 ? free.get(i - 1) : null, after = i < free.size() ? free.get(i) : null;
        boolean left = before != null && before[0] + before[1] == at, right = after != null && at + n == after[0];
        if (left) {
            before[1] += n;
            if (right) {
                before[1] += after[1];
                free.remove(i);
            }
        } else if (right) {
            after[0] = at;
            after[1] += n;
        } else free.add(i, new int[]{at, n});
    }

    private void grow(int want) {
        int size = Math.max(LEAST, want), made = glGenBuffers();
        glBindBuffer(GL_COPY_WRITE_BUFFER, made);
        glBufferData(GL_COPY_WRITE_BUFFER, (long) size * MeshRuns.STRIDE, GL_STATIC_DRAW);
        if (buffer != 0) {
            glBindBuffer(GL_COPY_READ_BUFFER, buffer);
            glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0, 0, bytes());
            glDeleteBuffers(buffer);
        } else vao = GlStateManager._glGenVertexArrays();
        buffer = made;
        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(vao);
        GlStateManager._glBindBuffer(GL_ARRAY_BUFFER, buffer);
        DefaultVertexFormat.BLOCK.setupBufferState();
        GlStateManager._glBindVertexArray(0);
        int old = room;
        room = size;
        used += size - old;
        give(old, size - old);
    }

    void bind() { GlStateManager._glBindVertexArray(vao); }

    void close() {
        if (buffer != 0) glDeleteBuffers(buffer);
        if (vao != 0) GlStateManager._glDeleteVertexArrays(vao);
        buffer = vao = room = used = 0;
        free.clear();
    }
}
