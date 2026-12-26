package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.chunk.ChunkSteps;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.Executor;

/** 群系和地形也用我们限了线程数的那一组，单机时留几个核给画面。 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseGeneratorMixin {
    @ModifyArg(method = {"createBiomes", "fillFromNoise"}, index = 1, at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;supplyAsync(Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
    private Executor gdynworld$pool(Executor vanilla) {
        return ChunkSteps.on() ? ChunkSteps::submit : vanilla;
    }
}
