package com.gaodynasty.gdynworld.internal.client.uikit.render;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.slf4j.Logger;

/**
 * 统一 SDF 圆角矩形着色器（{@code gdynworld:ui_box}）：一次绘制圆角、填充/渐变、描边与投影，能攒的交给 {@link UiBatch} 一起画。
 * 若着色器尚未加载或受环境限制不可用，自动回退到原版 {@link GuiGraphics#fill}。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class UiBoxShader {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static ShaderInstance shader;

    private UiBoxShader() {}

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(
                    new ShaderInstance(
                            event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "ui_box"),
                            UiBatch.BOX
                    ),
                    instance -> shader = instance
            );
        } catch (Exception e) {
            LOGGER.warn("Failed to register gdynworld:ui_box shader, falling back to GuiGraphics", e);
        }
    }

    public static boolean available() {
        return shader != null;
    }

    public static void drawBox(GuiGraphics g, float x, float y, float w, float h, Style s, float opacity) {
        drawBox(g, x, y, w, h, s, opacity, s.glass == null ? 0f : s.glass);
    }

    /** {@code glass} 大于 0 时是玻璃，值是填充色占多少。背景没有（单独的窗口）时就是实色。 */
    public static void drawBox(GuiGraphics g, float x, float y, float w, float h, Style s, float opacity, float glass) {
        if (UiCanvas.hidden(g, x - 32f, y - 32f, w + 64f, h + 64f)) return;
        if (w <= 0f || h <= 0f || opacity <= 0.002f) return;
        int fill = s.background != null ? s.background : 0;
        int fillEnd = s.backgroundEnd != null ? s.backgroundEnd : fill;
        int border = s.borderColor != null ? s.borderColor : 0;
        float bw = s.borderWidth != null ? s.borderWidth : 0f;
        Style.Shadow sh = s.effShadow();
        if (((fill >>> 24) == 0) && ((border >>> 24) == 0 || bw <= 0f) && ((sh.color() >>> 24) == 0 || sh.blur() <= 0f)) {
            return;
        }

        if (shader == null) {
            drawFallback(g, x, y, w, h, fill, border, bw, opacity);
            return;
        }

        float pad = sh.blur() > 0f && (sh.color() >>> 24) > 0
                ? sh.blur() + Math.max(Math.abs(sh.offsetX()), Math.abs(sh.offsetY())) + 2f
                : 1f;
        float scale = UiCanvas.scale() * Math.max(0.2f, g.pose().last().pose().m00());
        boolean gather = UiBatch.gathers(g);
        if (!gather) g.flush();
        UiBatch.box(g, x, y, w, h, pad, s, fill, fillEnd, border, bw, opacity, glass > 0f && UiBackdrop.texture() != 0 ? glass : 0f, scale);
        if (!gather) UiBatch.flush();
    }

    /** 接下来画一批框。 */
    static void use() {
        int behind = UiBackdrop.texture();
        // 没有玻璃也要绑正常的贴图：槽里留着的可能是别人已经删掉的，显卡每画一次报一次错
        int plain = behind != 0 ? 0 : net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getTexture().getId();
        RenderSystem.setShaderTexture(0, behind != 0 ? behind : plain);
        RenderSystem.setShaderTexture(1, behind != 0 ? UiBackdrop.sharp() : plain);
        RenderSystem.setShader(() -> shader);
        var pixels = shader.getUniform("Pixels");
        if (pixels != null) pixels.set((float) UiCanvas.width(), (float) UiCanvas.height());
    }

    private static void drawFallback(GuiGraphics g, float x, float y, float w, float h,
                                     int fill, int border, float bw, float opacity) {
        int x0 = Math.round(x), y0 = Math.round(y), x1 = Math.round(x + w), y1 = Math.round(y + h);
        if ((fill >>> 24) > 0) {
            g.fill(x0, y0, x1, y1, scaleAlpha(fill, opacity));
        }
        if ((border >>> 24) > 0 && bw > 0f) {
            int b = Math.max(1, Math.round(bw));
            int bc = scaleAlpha(border, opacity);
            g.fill(x0, y0, x1, y0 + b, bc);
            g.fill(x0, y1 - b, x1, y1, bc);
            g.fill(x0, y0 + b, x0 + b, y1 - b, bc);
            g.fill(x1 - b, y0 + b, x1, y1 - b, bc);
        }
    }

    private static int scaleAlpha(int argb, float opacity) {
        int a = Math.clamp(Math.round(((argb >>> 24) & 0xFF) * opacity), 0, 255);
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}
