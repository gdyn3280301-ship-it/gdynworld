package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.MaterialSink;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 地形材质 ID：区块编译时给每个新顶点的最后一个字节（原版 {@code BLOCK} 格式的空字节）写当前方块的材质编号。
 * 编号由 {@link SectionCompilerMixin} 在画每个方块前设、画完撤；没设（-1）时什么都不写。
 */
@Mixin(BufferBuilder.class)
public abstract class BufferBuilderMixin implements MaterialSink {
    @Shadow @Final private VertexFormat format;
    @Unique private int gdynworld$material = -1;

    @Override
    public int gdynworld$material() {
        return gdynworld$material;
    }

    @Override
    public void gdynworld$material(int id) {
        gdynworld$material = format == DefaultVertexFormat.BLOCK ? id : -1;
    }

    @Inject(method = "beginVertex", at = @At("RETURN"))
    private void gdynworld$writeMaterial(CallbackInfoReturnable<Long> cir) {
        if (gdynworld$material >= 0) {
            MemoryUtil.memPutByte(cir.getReturnValueJ() + 31, (byte) gdynworld$material);
        }
    }
}
