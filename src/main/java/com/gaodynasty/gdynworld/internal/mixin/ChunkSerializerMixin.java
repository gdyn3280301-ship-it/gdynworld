package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.chunk.SectionPack;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 打包、拆包换到后台，见 {@link SectionPack}。 */
@Mixin(ChunkSerializer.class)
public abstract class ChunkSerializerMixin {
    @WrapOperation(method = "write", at = @At(value = "INVOKE", target = "Lcom/mojang/serialization/Codec;encodeStart(Lcom/mojang/serialization/DynamicOps;Ljava/lang/Object;)Lcom/mojang/serialization/DataResult;"))
    private static DataResult<?> gdynworld$later(Codec<?> codec, DynamicOps<?> ops, Object value, Operation<DataResult<?>> vanilla) {
        var tag = SectionPack.later(codec, value);
        return tag != null ? tag : vanilla.call(codec, ops, value);
    }

    @WrapOperation(method = "read", at = @At(value = "INVOKE", target = "Lcom/mojang/serialization/Codec;parse(Lcom/mojang/serialization/DynamicOps;Ljava/lang/Object;)Lcom/mojang/serialization/DataResult;"))
    private static DataResult<?> gdynworld$ready(Codec<?> codec, DynamicOps<?> ops, Object value, Operation<DataResult<?>> vanilla) {
        var done = SectionPack.parsed(value);
        return done != null ? done : vanilla.call(codec, ops, value);
    }
}
