package com.gaodynasty.gdynworld.internal.client.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;

import static org.lwjgl.opengl.GL32C.*;

/**
 * 某个时刻的主画面深度拷贝，只在有人要时拷，同一帧内有效：不透明边界（{@link #OPAQUE}，半透明层和之后的通道读水深、折射）、
 * 画手之前（{@link #WORLD}，原版画手前会清深度）。格式跟主深度一样，按原版 blit 拷，不读回 CPU。空闲两秒放掉。
 */
final class DepthCopy {
    static final DepthCopy OPAQUE = new DepthCopy(), WORLD = new DepthCopy();
    private static int far;

    private int fbo, texture, w, h, format, frame = -1;
    private long used;
    private boolean failed;

    private DepthCopy() {}

    /** 这一帧拷过就给纹理，否则 0。 */
    int texture() {
        return frame == ShaderFx.frameId() ? texture : 0;
    }

    void copy() {
        if (failed || frame == ShaderFx.frameId()) return;
        var main = Minecraft.getInstance().getMainRenderTarget();
        int source = main.getDepthTextureId();
        if (source <= 0 || main.frameBufferId <= 0) return;
        int read = glGetInteger(GL_READ_FRAMEBUFFER_BINDING), draw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        int bound = glGetInteger(GL_TEXTURE_BINDING_2D), unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        try {
            glBindTexture(GL_TEXTURE_2D, source);
            int f = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_INTERNAL_FORMAT);
            if (texture == 0 || f != format || w != main.width || h != main.height) {
                release();
                glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
                boolean stencil = f == GL_DEPTH24_STENCIL8 || f == GL_DEPTH32F_STENCIL8;
                texture = glGenTextures();
                glBindTexture(GL_TEXTURE_2D, texture);
                glTexImage2D(GL_TEXTURE_2D, 0, f, main.width, main.height, 0, stencil ? GL_DEPTH_STENCIL : GL_DEPTH_COMPONENT,
                        f == GL_DEPTH24_STENCIL8 ? GL_UNSIGNED_INT_24_8 : f == GL_DEPTH32F_STENCIL8
                                ? GL_FLOAT_32_UNSIGNED_INT_24_8_REV : GL_FLOAT, 0L);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_MODE, GL_NONE);
                fbo = glGenFramebuffers();
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo);
                glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, stencil ? GL_DEPTH_STENCIL_ATTACHMENT : GL_DEPTH_ATTACHMENT,
                        GL_TEXTURE_2D, texture, 0);
                glDrawBuffer(GL_NONE);
                if (glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE)
                    throw new IllegalStateException("depth copy framebuffer incomplete");
                format = f;
                w = main.width;
                h = main.height;
            }
            glBindFramebuffer(GL_READ_FRAMEBUFFER, main.frameBufferId);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo);
            glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL_DEPTH_BUFFER_BIT, GL_NEAREST);
            RenderProfile.blit();
            frame = ShaderFx.frameId();
            used = System.nanoTime();
        } catch (RuntimeException error) {
            failed = true;
            release();
            LogUtils.getLogger().warn("Depth copy disabled until resource reload", error);
        } finally {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, read);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, draw);
            glBindTexture(GL_TEXTURE_2D, bound);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
        }
    }

    long bytes() {
        if (texture == 0) return 0;
        return (long) w * h * (format == GL_DEPTH32F_STENCIL8 ? 8 : format == GL_DEPTH_COMPONENT16 ? 2 : 4);
    }

    /** 每帧开始：空闲两秒的放掉。 */
    void idle(long now) {
        if (texture != 0 && now - used > 2_000_000_000L) release();
    }

    void release() {
        if (texture != 0) glDeleteTextures(texture);
        if (fbo != 0) glDeleteFramebuffers(fbo);
        texture = fbo = 0;
        frame = -1;
    }

    /** 资源重载后再试。 */
    void reset() {
        failed = false;
        release();
    }

    /** 没有拷贝时给着色器的 1×1 深度 1.0（R32F）。 */
    static int far() {
        RenderSystem.assertOnRenderThread();
        if (far != 0) return far;
        int bound = glGetInteger(GL_TEXTURE_BINDING_2D), unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
        far = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, far);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_R32F, 1, 1, 0, GL_RED, GL_FLOAT, new float[] {1f});
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glBindTexture(GL_TEXTURE_2D, bound);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
        return far;
    }

    static void releaseAll() {
        OPAQUE.reset();
        WORLD.reset();
        if (far != 0) glDeleteTextures(far);
        far = 0;
    }
}
