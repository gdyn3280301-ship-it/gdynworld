package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

import static org.lwjgl.opengl.GL32C.*;

/**
 * 世界用低一些的分辨率画，画手之前放大锐化到窗口大小；手、HUD、界面一直是原样大小。
 * 画世界的这段时间里原版问主画面目标时给的是 {@link #target}，别处都不用知道。
 */
public final class Resolution {
    private static @Nullable TextureTarget image;
    private static boolean active, failed;
    private static int program, vao, wide, tall, was;
    private static int locScene;
    private static @Nullable Object outline;

    private Resolution() {}

    /** 这一帧世界画几成大小（按边长）。 */
    static float scale() {
        int percent = GdynClientConfig.renderScale();
        if (GdynClientConfig.autoScale()) percent = Math.max(50, percent - RenderProfile.pressure() * 12);
        return percent / 100F;
    }

    public static boolean active() { return active; }

    public static RenderTarget target(RenderTarget original) { return active ? image : original; }

    public static void begin() {
        active = false;
        var mc = Minecraft.getInstance();
        float scale = scale();
        if (failed || scale >= 0.99F || mc.level == null || !RenderMode.custom() || mc.options.graphicsMode().get() == GraphicsStatus.FABULOUS) {
            free();
            return;
        }
        var main = mc.getMainRenderTarget();
        int w = Math.max(16, Math.round(main.width * scale)), h = Math.max(16, Math.round(main.height * scale));
        try {
            if (image == null) {
                image = new TextureTarget(w, h, true, Minecraft.ON_OSX);
                if (main.isStencilEnabled()) image.enableStencil();
            } else if (image.width != w || image.height != h) image.resize(w, h, Minecraft.ON_OSX);
            image.setFilterMode(GL_LINEAR);
            outlines(w, h);
            // 原版每帧开头清的是真正的主画面
            image.setClearColor(0, 0, 0, 0);
            image.clear(Minecraft.ON_OSX);
            image.bindWrite(true);
            active = true;
        } catch (RuntimeException e) {
            failed = true;
            com.mojang.logging.LogUtils.getLogger().error("Scaled world rendering disabled", e);
            free();
            main.bindWrite(true);
        }
    }

    /** 放大回去。手画不画都会调，只有第一次管用。 */
    public static void end() {
        if (!active) return;
        active = false;
        var main = Minecraft.getInstance().getMainRenderTarget();
        try (var state = new PassState()) {
            if (program == 0) {
                program = PassState.program("fullscreen", "upscale");
                locScene = glGetUniformLocation(program, "scene");
                vao = glGenVertexArrays();
            }
            glUseProgram(program);
            glBindVertexArray(vao);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, image.getColorTextureId());
            glUniform1i(locScene, 0);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, main.frameBufferId);
            glViewport(0, 0, main.width, main.height);
            glDrawArrays(GL_TRIANGLES, 0, 3);
        }
        main.bindWrite(true);
    }

    /** 发光轮廓画在单独一张图上，大小要跟着变，不然描边会错位。 */
    private static void outlines(int w, int h) {
        var effect = Minecraft.getInstance().levelRenderer.entityEffect;
        var window = Minecraft.getInstance().getWindow();
        int full = window.getWidth() * 31 + window.getHeight();
        // 窗口变大小、资源重载以后原版会把它换回窗口大小
        if (wide == w && tall == h && outline == effect && was == full) return;
        if (effect != null) {
            effect.resize(w, h);
            // 它按主画面算投影，这里要按实际大小
            var ortho = new org.joml.Matrix4f().setOrtho(0, w, 0, h, 0.1F, 1000);
            for (var pass : effect.passes) pass.setOrthoMatrix(ortho);
        }
        outline = effect;
        was = full;
        wide = w;
        tall = h;
    }

    private static void free() {
        if (image == null) return;
        image.destroyBuffers();
        image = null;
        var window = Minecraft.getInstance().getWindow();
        outlines(window.getWidth(), window.getHeight());
        wide = tall = 0;
    }
}
