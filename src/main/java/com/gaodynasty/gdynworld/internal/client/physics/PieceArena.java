package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.client.fx.RenderProfile;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.regex.Pattern;

import static org.lwjgl.opengl.GL43C.*;

/** Render-thread cache for ordinary opaque quads. One slot per layer, no mesh references kept. */
public final class PieceArena {
    static final int PAGE = 8192;
    private static final int SLOTS = 2048, STRIDE = 32;
    private static final Pattern BODY = Pattern.compile("(?m)^[ \\t]*uniform\\s+mat4\\s+BodyMat\\s*;");
    private static final String INSTANCE = """
            uniform mat4 BodyMat;
            in mat4 GdynPartPose;
            uniform int GdynUsePartPose;
            mat4 gdynReadPose() { return GdynUsePartPose != 0 ? GdynPartPose : BodyMat; }
            #define BodyMat gdynReadPose()
            """;

    public static boolean enabled() {
        return GdynClientConfig.pieceIndirect() && GdynClientConfig.pieceBatch()
                && GL.getCapabilities().OpenGL43;
    }

    public static String variant(String source) {
        if (source.contains("GdynPartPose") || source.contains("GdynUsePartPose")
                || source.contains("gdynReadPose") || source.contains("#define BodyMat")) return source;
        return BODY.matcher(source).replaceFirst(INSTANCE);
    }

    static final class Slot {
        private int page = -1;
        private boolean dirty = true;
        void changed() { dirty = true; }
        void release() {
            if (page >= 0) {
                slots[page] = null;
                page = -1;
                dirty = true;
            }
        }
    }

    private static final Slot[] slots = new Slot[SLOTS];
    private static final Slot[] queue = new Slot[SLOTS];
    private static final byte[][] sources = new byte[SLOTS][];
    private static final int[] pinned = new int[SLOTS];
    private static int cursor, count, epoch, vao, vertices, poses, commands;
    private static int toggle, location, previousLocation = -1;
    private static ShaderInstance lastShader;
    private static ByteBuffer matrices, draws, staging;
    private static boolean failed, announced;
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    static boolean begin(ShaderInstance shader) {
        if (failed || !enabled()) return false;
        if (lastShader != shader) {
            lastShader = shader;
            toggle = glGetUniformLocation(shader.getId(),"GdynUsePartPose");
            location = glGetAttribLocation(shader.getId(),"GdynPartPose");
        }
        if (toggle < 0 || location < 5) return false;
        if (matrices == null) {
            matrices = MemoryUtil.memAlloc(SLOTS*64);
            draws = MemoryUtil.memAlloc(SLOTS*20);
            staging = MemoryUtil.memAlloc(PAGE);
        }
        if (++epoch == 0) {
            java.util.Arrays.fill(pinned,0);
            ++epoch;
        }
        count = 0;
        matrices.clear();
        draws.clear();
        return true;
    }

    static boolean add(Slot slot, byte[] source, Matrix4f pose) {
        if (count >= SLOTS || source.length > PAGE || source.length == 0 || source.length % 128 != 0) return false;
        if (slot.page < 0) {
            while (pinned[cursor] == epoch) cursor = (cursor+1)%SLOTS;
            if (slots[cursor] != null) slots[cursor].release();
            slots[cursor] = slot;
            slot.page = cursor;
            cursor = (cursor+1)%SLOTS;
        }
        pinned[slot.page] = epoch;
        queue[count] = slot;
        sources[count] = source;
        pose.get(count*64,matrices);
        draws.putInt(source.length / 128 * 6).putInt(1).putInt(0)
                .putInt(slot.page * (PAGE / STRIDE)).putInt(count);
        ++count;
        return true;
    }

    static void discard() {
        while (count > 0) {
            queue[--count] = null;
            sources[count] = null;
        }
    }

    private static void bind() {
        BufferUploader.invalidate();
        if (vao == 0) {
            vao = GlStateManager._glGenVertexArrays();
            vertices = glGenBuffers();
            poses = glGenBuffers();
            commands = glGenBuffers();
            GlStateManager._glBindVertexArray(vao);
            GlStateManager._glBindBuffer(GL_ARRAY_BUFFER,vertices);
            glBufferData(GL_ARRAY_BUFFER,(long)SLOTS*PAGE,GL_DYNAMIC_DRAW);
            if (glGetBufferParameteri(GL_ARRAY_BUFFER,GL_BUFFER_SIZE) != SLOTS*PAGE)
                throw new IllegalStateException("Piece arena allocation failed");
            DefaultVertexFormat.BLOCK.setupBufferState();
        } else GlStateManager._glBindVertexArray(vao);
        if (previousLocation != location) {
            if (previousLocation >= 0)
                for (int i=0;i<4;i++) glDisableVertexAttribArray(previousLocation+i);
            GlStateManager._glBindBuffer(GL_ARRAY_BUFFER,poses);
            for (int i=0;i<4;i++) {
                glEnableVertexAttribArray(location+i);
                glVertexAttribPointer(location+i,4,GL_FLOAT,false,64,i*16L);
                glVertexAttribDivisor(location+i,1);
            }
            previousLocation = location;
        }
    }

    static boolean flush() {
        if (count == 0) return true;
        int array = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        int indirect = glGetInteger(GL_DRAW_INDIRECT_BUFFER_BINDING);
        try {
            bind();
            GlStateManager._glBindBuffer(GL_ARRAY_BUFFER,vertices);
            for (int i=0;i<count;i++) {
                Slot slot = queue[i];
                if (!slot.dirty) continue;
                glBufferSubData(GL_ARRAY_BUFFER,(long)slot.page*PAGE,staging.clear().put(sources[i]).flip());
                slot.dirty = false;
            }
            GlStateManager._glBindBuffer(GL_ARRAY_BUFFER,poses);
            glBufferData(GL_ARRAY_BUFFER,matrices.limit(count*64),GL_STREAM_DRAW);
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER,commands);
            glBufferData(GL_DRAW_INDIRECT_BUFFER,draws.flip(),GL_STREAM_DRAW);
            var indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
            indices.bind(PAGE/128*6);
            glUniform1i(toggle,1);
            glMultiDrawElementsIndirect(GL_TRIANGLES,indices.type().asGLType,0L,count,0);
            RenderProfile.draw();
            if (!announced) {
                announced = true;
                LOGGER.info("Piece MDI submitted {} draws in one batch", count);
            }
            return true;
        } catch (RuntimeException failure) {
            failed = true;
            LOGGER.warn("Disabling indirect piece draws",failure);
            return false;
        } finally {
            glUniform1i(toggle,0);
            VertexBuffer.unbind();
            GlStateManager._glBindBuffer(GL_ARRAY_BUFFER,array);
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER,indirect);
            discard();
        }
    }

    static void reset() {
        discard();
        for (Slot slot : slots) if (slot != null) slot.release();
        if (vao != 0) GlStateManager._glDeleteVertexArrays(vao);
        if (vertices != 0) glDeleteBuffers(vertices);
        if (poses != 0) glDeleteBuffers(poses);
        if (commands != 0) glDeleteBuffers(commands);
        MemoryUtil.memFree(matrices);
        MemoryUtil.memFree(draws);
        MemoryUtil.memFree(staging);
        matrices = draws = staging = null;
        vao = vertices = poses = commands = 0;
        previousLocation = -1;
        lastShader = null;
        failed = announced = false;
    }
}
