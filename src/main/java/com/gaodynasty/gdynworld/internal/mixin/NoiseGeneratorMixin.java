package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.chunk.ChunkSteps;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.ExecutorService;

/** 群系和地形也用我们限了线程数的那一组，单机时留几个核给画面。 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseGeneratorMixin {
    @ModifyExpressionValue(method = {"createBiomes", "fillFromNoise"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/Util;backgroundExecutor()Ljava/util/concurrent/ExecutorService;"))
    private ExecutorService gdynworld$pool(ExecutorService vanilla) {
        return ChunkSteps.on() ? ChunkSteps.pool() : vanilla;
    }
}
