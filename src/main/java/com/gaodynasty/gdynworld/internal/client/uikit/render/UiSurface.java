package com.gaodynasty.gdynworld.internal.client.uikit.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;

import java.util.function.Consumer;

/** 把界面画进一张图里：单独的系统窗口和世界里的面板用。画完恢复原来的画布和投影。 */
public final class UiSurface {
    /** 原版的裁剪、提示位置都按游戏窗口算，这里换成这张图的大小。 */
    static final class Graphics extends GuiGraphics {
        final int w, h;

        Graphics(Minecraft mc, int w, int h) {
            super(mc, mc.renderBuffers().bufferSource());
            this.w = w;
            this.h = h;
        }

        @Override public int guiWidth() { return w; }
        @Override public int guiHeight() { return h; }
        @Override public void enableScissor(int x0, int y0, int x1, int y1) { UiCanvas.clip(this, x0, y0, x1, y1); }
        @Override public void disableScissor() { UiCanvas.unclip(this); }

        /** 原版自己画什么之前之后都会走这里，攒着的先出去，次序就不会乱。 */
        @Override public void flush() {
            UiBatch.flush();
            super.flush();
        }
    }

    /** 直接画在游戏画面上，用界面自己的缩放。 */
    public static void onScreen(float scale, Consumer<GuiGraphics> paint) {
        var mc = Minecraft.getInstance();
        float w = mc.getWindow().getWidth() / scale, h = mc.getWindow().getHeight() / scale;
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, w, h, 0, 1000, net.neoforged.neoforge.client.ClientHooks.getGuiFarPlane()), VertexSorting.ORTHOGRAPHIC_Z);
        try {
            UiCanvas.onScreen(scale, () -> {
                var g = new Graphics(mc, Math.round(w), Math.round(h));
                paint.accept(g);
                g.flush();
                return null;
            });
        } finally {
            RenderSystem.restoreProjectionMatrix();
        }
    }

    private TextureTarget target;

    public void draw(int width, int height, float scale, int clear, Consumer<GuiGraphics> paint) {
        var mc = Minecraft.getInstance();
        if (target == null) {
            target = new TextureTarget(width, height, true, Minecraft.ON_OSX);
            target.setFilterMode(GL11C.GL_LINEAR);
        } else if (target.width != width || target.height != height) {
            target.resize(width, height, Minecraft.ON_OSX);
            target.setFilterMode(GL11C.GL_LINEAR);
        }
        target.setClearColor((clear >> 16 & 255) / 255f, (clear >> 8 & 255) / 255f, (clear & 255) / 255f, (clear >>> 24) / 255f);
        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, width / scale, height / scale, 0, 1000, 21000), VertexSorting.ORTHOGRAPHIC_Z);
        var view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.identity().translation(0, 0, -11000);
        RenderSystem.applyModelViewMatrix();
        var g = new Graphics(mc, Math.round(width / scale), Math.round(height / scale));
        UiCanvas.begin(scale, width, height);
        try {
            paint.accept(g);
            g.flush();
        } finally {
            UiCanvas.end();
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
            mc.getMainRenderTarget().bindWrite(true);
        }
    }

    /** 要贴到世界里远看的，缩小时不闪。画完调一次。 */
    public void mipmaps() {
        RenderSystem.bindTexture(target.getColorTextureId());
        GL30C.glGenerateMipmap(GL11C.GL_TEXTURE_2D);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, GL11C.GL_LINEAR_MIPMAP_LINEAR);
        RenderSystem.bindTexture(0);
    }

    public RenderTarget target() { return target; }

    public void close() {
        if (target != null) target.destroyBuffers();
        target = null;
    }
}
