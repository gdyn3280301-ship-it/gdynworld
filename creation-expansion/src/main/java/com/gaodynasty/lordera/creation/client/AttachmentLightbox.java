package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.lordera.creation.ai.AgentAttachment;
import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vfyjxf.taffy.style.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import java.io.ByteArrayInputStream;
import static com.gaodynasty.lordera.creation.ai.ClientAgent.label;

final class AttachmentLightbox extends UIElement {
    private ResourceLocation texture;
    private AgentAttachment file;

    AttachmentLightbox(Button close) {
        layout(l->l.positionType(TaffyPosition.ABSOLUTE).left(0).top(0).widthPercent(100).heightPercent(100)
                .flexDirection(FlexDirection.COLUMN).paddingAll(10));
        style(s->s.backgroundTexture(SDFRectTexture.of(0xef101113)));
        var open=new Button().setText(label("system_open")).setOnClick(e->{
            if (file!=null) AgentImages.external(file);
        });
        open.layout(l->l.width(82).height(18));
        open.buttonStyle(s->s.baseTexture(SDFRectTexture.of(0xff393a3e).setRadius(6))
                .hoverTexture(SDFRectTexture.of(0xff55575b).setRadius(6))
                .pressedTexture(SDFRectTexture.of(0xff303134).setRadius(6)));
        var canvas=new UIElement() {
            @Override public void drawBackgroundAdditional(GUIContext ctx) {
                if (texture==null || file==null) return;
                float scale=Math.min(getSizeWidth()/file.width,getSizeHeight()/file.height);
                if (scale<=0) return;
                int w=Math.max(1,Math.round(file.width*scale)),h=Math.max(1,Math.round(file.height*scale));
                ctx.graphics.blit(texture,Math.round(getPositionX()+(getSizeWidth()-w)/2),
                        Math.round(getPositionY()+(getSizeHeight()-h)/2),w,h,0f,0f,
                        file.width,file.height,file.width,file.height);
            }
        };
        canvas.layout(l->l.flex(1));
        addChildren(right(close),canvas,right(open));
        stopInteractionEventsPropagation();
        setDisplay(false);
    }

    private static UIElement right(UIElement item) {
        return new UIElement().layout(l->l.flexDirection(FlexDirection.ROW).height(20).alignItems(AlignItems.CENTER))
                .addChildren(new UIElement().layout(l->l.flex(1)),item);
    }

    boolean visible() { return texture!=null; }

    void open(AgentAttachment source) {
        close();
        try {
            var pixels=NativeImage.read(new ByteArrayInputStream(source.data()));
            var dynamic=new DynamicTexture(pixels);
            try { texture=Minecraft.getInstance().getTextureManager().register("lordera_attachment",dynamic); }
            catch (RuntimeException e) { dynamic.close(); throw e; }
            file=source;
            setDisplay(true);
        } catch (Exception e) {
            close();
            var player=Minecraft.getInstance().player;
            if (player!=null) player.displayClientMessage(label("image_error"),false);
        }
    }

    void close() {
        if (texture!=null) Minecraft.getInstance().getTextureManager().release(texture);
        texture=null;
        file=null;
        setDisplay(false);
    }
}
