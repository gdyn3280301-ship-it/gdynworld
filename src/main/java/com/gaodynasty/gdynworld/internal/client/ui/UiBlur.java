package com.gaodynasty.gdynworld.internal.client.ui;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 屏幕区域冷冻玻璃背景("后坠模糊")。
 * <p>
 * 复制区域 (加上一个边缘，使边缘模糊与实际内容) 从主框架缓冲器到一个小的下样本目标，运行 原版 自己的 {@code blur.json} 链仅在该目标，并将结果拉回。屏幕的其他部分是未触及的。
 * <p>
 * 每个组件都有自己的实例 (自己的小缓冲器).当所有者离开时，请调用 {@link #release()};所有实例也会在资源重装上释放。
 */
public final class UiBlur {
    private static final Set<UiBlur> LIVE = Collections.newSetFromMap(new WeakHashMap<>());

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation BLUR = ResourceLocation.withDefaultNamespace("shaders/post/blur.json");
    /** 低样本本身是一种便宜的模糊， */
    private static final int DOWNSAMPLE = 3;
    private static final float RADIUS = 6.0F;
    /** 从指定区域周围采样 GUI 内容的像素。 */
    private static final int MARGIN = 12;

    private RenderTarget target;
    private PostChain chain;
    private boolean failed;

    public UiBlur() {
        LIVE.add(this);
    }

    /** 释放每一个实例 (它们的 shader 随着资源重载而死亡). */
    public static void releaseAll() {
        for (UiBlur blur : LIVE) {
            blur.release();
            blur.failed = false;
        }
    }

    /**
     * 绘制了目前在给定的 GUI矩形背后的模糊副本。
     *
     * @param radius 角半径 (0 = 平方),相匹配 {@link UiDraw#roundedRect}
     * @param alpha 背景不透明( 用于淡出动画)
     */
    public void backdrop(GuiGraphics g, int x, int y, int w, int h, int radius, float alpha, float partialTick) {
        if (w <= 0 || h <= 0 || failed || alpha <= 0.01F) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Window window = mc.getWindow();
        int guiW = window.getGuiScaledWidth();
        int guiH = window.getGuiScaledHeight();
        double scale = window.getGuiScale();

        // 捕获 GUI矩形 =区域 + 边缘，紧贴在屏幕上。
        int cx0 = Math.max(0, x - MARGIN), cx1 = Math.min(guiW, x + w + MARGIN);
        int cy0 = Math.max(0, y - MARGIN), cy1 = Math.min(guiH, y + h + MARGIN);
        int px0 = (int) (cx0 * scale), px1 = (int) (cx1 * scale);
        // GL 框架缓冲行从底部开始。
        int py0 = window.getHeight() - (int) (cy1 * scale), py1 = window.getHeight() - (int) (cy0 * scale);
        int tw = Math.max(1, (px1 - px0) / DOWNSAMPLE);
        int th = Math.max(1, (py1 - py0) / DOWNSAMPLE);

        g.flush();
        if (!ensure(mc, tw, th)) {
            return;
        }

        RenderTarget main = mc.getMainRenderTarget();
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.frameBufferId);
        GlStateManager._glBlitFrameBuffer(px0, py0, px1, py1, 0, 0, tw, th, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_LINEAR);

        chain.setUniform("Radius", RADIUS);
        chain.process(partialTick);
        main.bindWrite(true);
        target.setFilterMode(GL11.GL_LINEAR);

        if (alpha < 1.0F) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
        } else {
            RenderSystem.disableBlend();
        }
        RenderSystem.setShaderTexture(0, target.getColorTextureId());
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        Matrix4f pose = g.pose().last().pose();
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        int r = Math.min(radius, Math.min(w, h) / 2);
        // 排列插入的形状与 UiDraw.roundedRect相同，所以上线的色彩完全一致。
        strip(buffer, pose, x, y + r, w, h - 2 * r, cx0, cx1, cy0, cy1);
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt(r * r - dy * dy));
            strip(buffer, pose, x + inset, y + i, w - 2 * inset, 1, cx0, cx1, cy0, cy1);
            strip(buffer, pose, x + inset, y + h - i - 1, w - 2 * inset, 1, cx0, cx1, cy0, cy1);
        }
        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    /** 在完全不透明的背景。 */
    public void backdrop(GuiGraphics g, int x, int y, int w, int h, float partialTick) {
        backdrop(g, x, y, w, h, 0, 1.0F, partialTick);
    }

    /** 一个模糊的捕获，从捕获的GUI直线绘制的UV光线。 */
    private static void strip(BufferBuilder buffer, Matrix4f pose, int x, int y, int w, int h,
                              int cx0, int cx1, int cy0, int cy1) {
        if (w <= 0 || h <= 0) {
            return;
        }
        float u0 = (float) (x - cx0) / (cx1 - cx0);
        float u1 = (float) (x + w - cx0) / (cx1 - cx0);
        float vTop = (float) (cy1 - y) / (cy1 - cy0);
        float vBottom = (float) (cy1 - (y + h)) / (cy1 - cy0);
        buffer.addVertex(pose, x, y, 0).setUv(u0, vTop);
        buffer.addVertex(pose, x, y + h, 0).setUv(u0, vBottom);
        buffer.addVertex(pose, x + w, y + h, 0).setUv(u1, vBottom);
        buffer.addVertex(pose, x + w, y, 0).setUv(u1, vTop);
    }

    private boolean ensure(Minecraft mc, int w, int h) {
        if (target == null) {
            target = new TextureTarget(w, h, false, Minecraft.ON_OSX);
        } else if (target.width != w || target.height != h) {
            target.resize(w, h, Minecraft.ON_OSX);
            if (chain != null) {
                chain.resize(w, h);
            }
        }
        if (chain == null) {
            try {
                chain = new PostChain(mc.getTextureManager(), mc.getResourceManager(), target, BLUR);
                chain.resize(w, h);
            } catch (Exception e) {
                LOGGER.warn("[{}] Backdrop blur unavailable, falling back to a flat background", GdynWorld.MOD_ID, e);
                failed = true;
                release();
                return false;
            }
        }
        return true;
    }

    /** 释放 GPU 资源。 随时可以安全拨打。在下次使用时会重新创建。 */
    public void release() {
        if (chain != null) {
            chain.close();
            chain = null;
        }
        if (target != null) {
            target.destroyBuffers();
            target = null;
        }
    }
}
