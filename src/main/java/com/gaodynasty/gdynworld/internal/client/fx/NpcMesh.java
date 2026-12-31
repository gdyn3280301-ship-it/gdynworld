package com.gaodynasty.gdynworld.internal.client.fx;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.model.geom.ModelPart;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.lwjgl.opengl.GL32C.*;

/** Bake the resource pack's actual cubes once. Proxy vertices contain both sides
 * of one axis pair, with their own winding and UVs, including mirrored slim arms. */
final class NpcMesh {
    private static final int STRIDE = 9 * Float.BYTES;
    private static final int[] TRIANGLES = {0,1,2,2,3,0};
    final boolean proxy;
    final int bones, vertices, rows;
    int vao, vbo;

    NpcMesh(ModelPart[] parts, int bones, boolean proxy) {
        this.proxy = proxy;
        this.bones = bones;
        rows = bones * 3 + 1;
        vertices = bones * (proxy ? 18 : 36);
        int stride = proxy ? STRIDE * 2 : STRIDE;
        ByteBuffer packed = MemoryUtil.memAlloc(vertices * stride);
        try (var memory = new ByteBufferBuilder(16384)) {
            var writer = new BufferBuilder(memory, VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
            var pose = new PoseStack();
            var identity = new PoseStack().last();
            for (int i = 0; i < bones; i++) {
                parts[i].visit(pose, (ignored, path, index, cube) -> cube.compile(identity, writer, 0, 0, -1));
            }
            try (var mesh = writer.buildOrThrow()) {
                ByteBuffer src = mesh.vertexBuffer().order(ByteOrder.nativeOrder());
                int size = DefaultVertexFormat.NEW_ENTITY.getVertexSize();
                if (size != 36 || src.remaining() != bones * 24 * size)
                    throw new IllegalArgumentException("Expected a six-face cube per NPC bone");
                for (int i = 0; i < bones; i++) {
                    int base = src.position() + i * 24 * size;
                    for (int face = 0; face < 6; face++) {
                        int start = base + face * 4 * size;
                        int opposite = proxy ? opposite(src, base, start, size) : -1;
                        if (proxy && opposite < start) continue;
                        for (int vertex : TRIANGLES) {
                            put(packed, src, start + vertex * size, i);
                            if (proxy) put(packed, src, opposite + vertex * size, i);
                        }
                    }
                }
            }
            if (packed.hasRemaining()) throw new IllegalArgumentException("Incomplete NPC mesh");
            vao = glGenVertexArrays();
            vbo = glGenBuffers();
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, vbo);
            glBufferData(GL_ARRAY_BUFFER, packed.flip(), GL_STATIC_DRAW);
            for (int side = 0; side < (proxy ? 2 : 1); side++) {
                int loc = 3 * side, offset = STRIDE * side;
                glVertexAttribPointer(loc, 4, GL_FLOAT, false, stride, offset);
                glVertexAttribPointer(loc+1, 2, GL_FLOAT, false, stride, offset+16L);
                glVertexAttribPointer(loc+2, 3, GL_FLOAT, false, stride, offset+24L);
                for (int k = 0; k < 3; k++) glEnableVertexAttribArray(loc+k);
            }
        } catch (RuntimeException e) {
            close();
            throw e;
        } finally {
            MemoryUtil.memFree(packed);
        }
    }

    private static int opposite(ByteBuffer src, int base, int start, int size) {
        for (int i = 0; i < 6; i++) {
            int other = base + i * 4 * size;
            if (src.get(other+32) == -src.get(start+32) && src.get(other+33) == -src.get(start+33)
                    && src.get(other+34) == -src.get(start+34)) return other;
        }
        throw new IllegalArgumentException("Unpaired NPC face");
    }

    private static void put(ByteBuffer out, ByteBuffer in, int at, int bone) {
        out.putFloat(in.getFloat(at)).putFloat(in.getFloat(at+4)).putFloat(in.getFloat(at+8)).putFloat(bone);
        out.putFloat(in.getFloat(at+16)).putFloat(in.getFloat(at+20));
        for (int i = 32; i < 35; i++) out.putFloat(in.get(at+i) / 127f);
    }

    void close() {
        if (vao != 0) glDeleteVertexArrays(vao);
        if (vbo != 0) glDeleteBuffers(vbo);
    }
}
