package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.StreamBuffer;
import com.gaodynasty.gdynworld.internal.client.fx.Streamed;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL32;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.ByteBuffer;

/** 画完就扔的顶点写进 {@link StreamBuffer}，画的时候从写到的地方开始。放不进去的照原版。 */
@Mixin(VertexBuffer.class)
abstract class VertexBufferMixin implements Streamed {
    @Shadow private VertexFormat format;
    @Unique private boolean gdynworld$streams, gdynworld$attached;
    @Unique private int gdynworld$firstVertex, gdynworld$firstIndex;

    @Override
    public void gdynworld$stream() {
        gdynworld$streams = true;
    }

    @Inject(method = "uploadVertexBuffer", at = @At("HEAD"), cancellable = true)
    private void gdynworld$vertices(MeshData.DrawState state, ByteBuffer data, CallbackInfoReturnable<VertexFormat> cir) {
        if (!gdynworld$streams || data == null) return;
        VertexFormat wanted = state.format();
        int first = StreamBuffer.vertices(data, wanted.getVertexSize());
        if (first < 0) {
            gdynworld$firstVertex = 0;
            if (gdynworld$attached) {
                gdynworld$attached = false;
                format.clearBufferState();
                format = null;   // 原版看到格式变了会重新接上自己那块
            }
            return;
        }
        if (!gdynworld$attached || !wanted.equals(format)) {
            if (format != null) format.clearBufferState();
            GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, StreamBuffer.id());
            wanted.setupBufferState();
            gdynworld$attached = true;
        }
        gdynworld$firstVertex = first;
        cir.setReturnValue(wanted);
    }

    @Inject(method = "uploadIndexBuffer(Lcom/mojang/blaze3d/vertex/MeshData$DrawState;Ljava/nio/ByteBuffer;)Lcom/mojang/blaze3d/systems/RenderSystem$AutoStorageIndexBuffer;", at = @At("HEAD"), cancellable = true)
    private void gdynworld$indices(MeshData.DrawState state, ByteBuffer data, CallbackInfoReturnable<RenderSystem.AutoStorageIndexBuffer> cir) {
        gdynworld$firstIndex = 0;
        if (!gdynworld$streams || data == null) return;
        int first = StreamBuffer.indices(data);
        if (first < 0) return;
        GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, StreamBuffer.id());
        gdynworld$firstIndex = first;
        cir.setReturnValue(null);
    }

    @WrapOperation(method = "draw", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;drawElements(III)V"))
    private void gdynworld$from(int mode, int count, int type, Operation<Void> vanilla) {
        if (gdynworld$firstVertex == 0 && gdynworld$firstIndex == 0) vanilla.call(mode, count, type);
        else GL32.glDrawElementsBaseVertex(mode, count, type, gdynworld$firstIndex, gdynworld$firstVertex);
    }
}
