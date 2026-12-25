package com.gaodynasty.gdynworld.internal.mixin.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.gaodynasty.gdynworld.internal.client.fx.Streamed;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.VertexBuffer;

import static org.lwjgl.opengl.GL30C.*;

/**
 * 原版 {@code BLOCK} 格式的空字节（偏移 31）开成整数顶点属性 5，地形着色器用 {@code layout(location = 5) in uint MaterialId;} 读。
 * 原版着色器不声明这个属性，开着不影响它们。
 */
@Mixin(VertexFormat.class)
public abstract class VertexFormatMixin {
    private static final int GDYNWORLD_MATERIAL = 5;

    @Inject(method = "_setupBufferState", at = @At("TAIL"))
    private void gdynworld$materialAttribute(CallbackInfo ci) {
        if ((Object) this == DefaultVertexFormat.BLOCK) {
            glEnableVertexAttribArray(GDYNWORLD_MATERIAL);
            glVertexAttribIPointer(GDYNWORLD_MATERIAL, 1, GL_UNSIGNED_BYTE, ((VertexFormat) (Object) this).getVertexSize(), 31L);
        }
    }

    /** 每种格式一块、画完就扔的那种，标出来让它写进 {@link com.gaodynasty.gdynworld.internal.client.fx.StreamBuffer}。 */
    @ModifyExpressionValue(method = "getImmediateDrawVertexBuffer", at = @At(value = "NEW", target = "(Lcom/mojang/blaze3d/vertex/VertexBuffer$Usage;)Lcom/mojang/blaze3d/vertex/VertexBuffer;"))
    private VertexBuffer gdynworld$streams(VertexBuffer made) {
        ((Streamed) made).gdynworld$stream();
        return made;
    }

    @Inject(method = "_clearBufferState", at = @At("TAIL"))
    private void gdynworld$materialAttributeOff(CallbackInfo ci) {
        if ((Object) this == DefaultVertexFormat.BLOCK) {
            glDisableVertexAttribArray(GDYNWORLD_MATERIAL);
        }
    }
}
