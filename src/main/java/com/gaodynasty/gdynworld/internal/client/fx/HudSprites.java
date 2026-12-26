package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;

/** 仅在原版单种状态条内部合并连续同图集图标。禁止跨物品、文字或其他 HUD 层排序。 */
public final class HudSprites {
    private static GuiGraphics owner;
    private static ResourceLocation atlas;
    private static BufferBuilder vertices;

    public static boolean begin(GuiGraphics graphics) {
        if (owner != null || !GdynClientConfig.hudBatch()) return false;
        owner = graphics;
        return true;
    }

    public static boolean add(GuiGraphics graphics, ResourceLocation texture, int x1, int x2, int y1, int y2, int z,
                              float u1, float u2, float v1, float v2) {
        if (owner != graphics) return false;
        if (!texture.equals(atlas)) {
            flush();
            atlas = texture;
            vertices = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        }
        var m = graphics.pose().last().pose();
        vertices.addVertex(m, x1, y1, z).setUv(u1, v1);
        vertices.addVertex(m, x1, y2, z).setUv(u1, v2);
        vertices.addVertex(m, x2, y2, z).setUv(u2, v2);
        vertices.addVertex(m, x2, y1, z).setUv(u2, v1);
        return true;
    }

    private static void flush() {
        if (vertices == null) return;
        RenderSystem.enableBlend();
        try {
            RenderSystem.setShaderTexture(0, atlas);
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            BufferUploader.drawWithShader(vertices.buildOrThrow());
        } finally {
            vertices = null;
            atlas = null;
            RenderSystem.disableBlend();
        }
    }

    public static void end() {
        owner = null;
        flush();
    }
}
