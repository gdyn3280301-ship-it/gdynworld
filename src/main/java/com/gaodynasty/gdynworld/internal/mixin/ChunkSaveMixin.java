package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.save.SaveSpread;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/** 自动存档时区块的那一半，见 {@link SaveSpread}。 */
@Mixin(ChunkMap.class)
public abstract class ChunkSaveMixin {
    @Shadow @Final ServerLevel level;
    @Shadow private volatile Long2ObjectLinkedOpenHashMap<ChunkHolder> visibleChunkMap;
    @Shadow @Final private Long2LongMap chunkSaveCooldowns;
    @Unique private final SaveSpread gdynworld$saves = new SaveSpread();

    @Shadow
    private boolean saveChunkIfNeeded(ChunkHolder holder) { throw new AssertionError(); }

    @Inject(method = "saveAllChunks", at = @At("HEAD"), cancellable = true)
    private void gdynworld$later(boolean flush, CallbackInfo ci) {
        if (SaveSpread.periodic() && !flush) {
            gdynworld$saves.add(visibleChunkMap.keySet());
            ci.cancel();
        } else {
            gdynworld$saves.clear();
        }
    }

    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At("RETURN"))
    private void gdynworld$some(BooleanSupplier hasMoreTime, CallbackInfo ci) {
        // /save-off 是给备份用的，那时候不能写文件；打开以后接着存
        if (!level.noSave()) gdynworld$saves.run(c -> {
            ChunkHolder h = visibleChunkMap.get(c);
            if (h == null || !h.wasAccessibleSinceLastSave() || !h.isReadyForSaving()) return;
            var chunk = h.getLatestChunk();
            if (chunk == null || !chunk.isUnsaved()) return;
            // 后台保存可能刚存过旧内容。定期存档每个区块只有一次机会，
            // 仅在这次调用中解除冷却，成功时保留原版写入的新截止时间。
            long previous = chunkSaveCooldowns.remove(c);
            try {
                saveChunkIfNeeded(h);
            } finally {
                if (previous > 0 && !chunkSaveCooldowns.containsKey(c)) chunkSaveCooldowns.put(c, previous);
            }
        });
    }
}
