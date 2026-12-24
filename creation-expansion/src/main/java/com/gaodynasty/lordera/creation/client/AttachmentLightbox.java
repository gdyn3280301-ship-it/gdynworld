package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.lordera.creation.ai.AgentAttachment;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import java.io.ByteArrayInputStream;

import static com.gaodynasty.lordera.creation.ai.ClientAgent.label;

/** 全屏附件大图预览浮层。 */
final class AttachmentLightbox {
    private ResourceLocation texture;
    private AgentAttachment file;

    boolean visible() {
        return texture != null && file != null;
    }

    void open(AgentAttachment source) {
        close();
        try {
            var pixels = NativeImage.read(new ByteArrayInputStream(source.data()));
            var dynamic = new DynamicTexture(pixels);
            try {
                texture = Minecraft.getInstance().getTextureManager().register("lordera_attachment", dynamic);
            } catch (RuntimeException e) {
                dynamic.close();
                throw e;
            }
            file = source;
        } catch (Exception e) {
            close();
            var player = Minecraft.getInstance().player;
            if (player != null) player.displayClientMessage(label("image_error"), false);
        }
    }

    void close() {
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(texture);
        }
        texture = null;
        file = null;
    }

    void buildOverlay(Build ui, Runnable onClose) {
        if (!visible()) return;
        ui.column().cls("lightbox")
                .style(s -> s.position(Style.Position.ABSOLUTE).left(0).top(0)
                        .width(Style.Length.percent(100)).height(Style.Length.percent(100))
                        .background(0xEF101113).padding(10).gap(8))
                .build(() -> {
                    ui.row().widthPercent(100).height(22).center().build(() -> {
                        ui.spacer();
                        ui.button(label("close"), onClose).height(20);
                    });
                    float maxW = 360f, maxH = 220f;
                    float scale = Math.min(maxW / Math.max(1, file.width), maxH / Math.max(1, file.height));
                    float dw = Math.max(16f, file.width * scale);
                    float dh = Math.max(16f, file.height * scale);
                    ui.column().widthPercent(100).grow().center()
                            .style(s -> s.justifyContent(Style.Justify.CENTER))
                            .build(() -> ui.image(texture.toString()).width(dw).height(dh));
                    ui.row().widthPercent(100).height(22).center().build(() -> {
                        ui.spacer();
                        ui.button(label("system_open"), () -> {
                            if (file != null) AgentImages.external(file);
                        }).height(20);
                    });
                });
    }
}
