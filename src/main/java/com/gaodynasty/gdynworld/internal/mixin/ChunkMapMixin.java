package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.chunk.ChunkConfig;
import com.gaodynasty.gdynworld.internal.chunk.ChunkFocus;
import com.gaodynasty.gdynworld.internal.chunk.ChunkSteps;
import com.gaodynasty.gdynworld.internal.chunk.SectionPack;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** 区块加载的接入点，做法都在 {@code internal/chunk}。 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin implements ChunkFocus.Holder {
    @Shadow @Final ServerLevel level;
    @Unique private final ChunkSteps gdynworld$steps = new ChunkSteps();
    @Unique private final ChunkFocus gdynworld$focus = new ChunkFocus();

    @Override
    public ChunkFocus gdynworld$focus() {
        return gdynworld$focus;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void gdynworld$aim(CallbackInfo ci) {
        var sorter = ((TicketThrottlerAccessor) ((ChunkMap) (Object) this).getDistanceManager()).gdynworld$throttler();
        for (Object q : ((ChunkQueuesAccessor) sorter).gdynworld$queues().values()) ((ChunkFocus.Queue) q).gdynworld$focus(gdynworld$focus);
    }

    @WrapOperation(method = "applyStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/status/ChunkStep;apply(Lnet/minecraft/world/level/chunk/status/WorldGenContext;Lnet/minecraft/util/StaticCache2D;Lnet/minecraft/world/level/chunk/ChunkAccess;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<ChunkAccess> gdynworld$step(ChunkStep step, WorldGenContext context, StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk, Operation<CompletableFuture<ChunkAccess>> vanilla) {
        return gdynworld$steps.active() ? gdynworld$steps.run(chunk.getPos(), step.targetStatus(), () -> vanilla.call(step, context, cache, chunk)) : vanilla.call(step, context, cache, chunk);
    }

    @WrapMethod(method = "save")
    private boolean gdynworld$save(ChunkAccess chunk, Operation<Boolean> vanilla) {
        SectionPack.begin();
        try {
            return vanilla.call(chunk);
        } finally {
            SectionPack.end();
        }
    }

    @WrapOperation(method = "save", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ChunkMap;write(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/nbt/CompoundTag;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Void> gdynworld$write(ChunkMap self, ChunkPos pos, CompoundTag tag, Operation<CompletableFuture<Void>> vanilla) {
        SectionPack.send(tag);
        return vanilla.call(self, pos, tag);
    }

    @WrapOperation(method = "scheduleChunkLoad", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ChunkMap;readChunk(Lnet/minecraft/world/level/ChunkPos;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Optional<CompoundTag>> gdynworld$read(ChunkMap self, ChunkPos pos, Operation<CompletableFuture<Optional<CompoundTag>>> vanilla) {
        var read = vanilla.call(self, pos);
        if (!ChunkConfig.storage()) return read;
        return read.thenApplyAsync(tag -> {
            tag.ifPresent(t -> SectionPack.parse(t, ChunkCodecAccessor.gdynworld$blocks(), ChunkCodecAccessor.gdynworld$biomes(level.registryAccess().registryOrThrow(Registries.BIOME))));
            return tag;
        }, net.minecraft.Util.backgroundExecutor());
    }
}
