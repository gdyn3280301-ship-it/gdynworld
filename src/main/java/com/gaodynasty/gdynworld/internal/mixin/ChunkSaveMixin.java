package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.save.SaveSpread;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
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
            if (h != null) saveChunkIfNeeded(h);
        });
    }
}
