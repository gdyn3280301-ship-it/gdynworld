package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.chunk.SectionPack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.thread.ProcessorMailbox;
import net.minecraft.util.thread.StrictQueue;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.IOWorker;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/** 存盘线程收下一个区块之前，先等后台把它打包完。同一档按先后做，所以排在它前面的这一件一定先做完。 */
@Mixin(IOWorker.class)
public abstract class IOWorkerMixin {
    @Shadow @Final private ProcessorMailbox<StrictQueue.IntRunnable> mailbox;

    @Inject(method = "store", at = @At("HEAD"))
    private void gdynworld$pack(ChunkPos pos, CompoundTag data, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        if (SectionPack.packing(data)) mailbox.tell(new StrictQueue.IntRunnable(0, () -> SectionPack.finish(data)));
    }
}
