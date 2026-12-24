package com.gaodynasty.gdynworld.internal.client.uikit.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;

/** 磨砂玻璃要的背景：把界面后面的画面缩小几次。窗口的着色器读它再糊一点，只在窗口底下看得到，别处照样清楚。 */
public final class UiBackdrop {
    private static final int LEVELS = 4;
    private static final RenderTarget[] STEPS = new RenderTarget[LEVELS];
    private static boolean ready;

    private UiBackdrop() {}

    /** 界面开始画之前调一次。 */
    public static void capture() {
        RenderTarget from = Minecraft.getInstance().getMainRenderTarget();
        int back = from.frameBufferId;
        for (int i = 0; i < LEVELS; i++) {
            int w = Math.max(1, from.width / 2), h = Math.max(1, from.height / 2);
            RenderTarget to = STEPS[i];
            if (to == null) {
                to = STEPS[i] = new TextureTarget(w, h, false, Minecraft.ON_OSX);
                to.setFilterMode(GL11C.GL_LINEAR);
            } else if (to.width != w || to.height != h) {
                to.resize(w, h, Minecraft.ON_OSX);
                to.setFilterMode(GL11C.GL_LINEAR);
            }
            GlStateManager._glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, from.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, to.frameBufferId);
            GlStateManager._glBlitFrameBuffer(0, 0, from.width, from.height, 0, 0, w, h, GL11C.GL_COLOR_BUFFER_BIT, GL11C.GL_LINEAR);
            from = to;
        }
        GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, back);
        ready = true;
    }

    /** 没有就是 0。 */
    static int texture() {
        return ready && !UiCanvas.detached() ? STEPS[LEVELS - 1].getColorTextureId() : 0;
    }

    /** 只缩了一半的，折射用。 */
    static int sharp() { return STEPS[0].getColorTextureId(); }

    /** 界面都关了，把图放掉。 */
    public static void release() {
        ready = false;
        for (int i = 0; i < LEVELS; i++) {
            if (STEPS[i] != null) STEPS[i].destroyBuffers();
            STEPS[i] = null;
        }
    }
}
