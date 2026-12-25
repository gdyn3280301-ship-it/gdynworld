package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.chunk.ChunkConfig;
import com.gaodynasty.gdynworld.internal.chunk.ChunkFocus;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkTaskPriorityQueue;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** 玩家周围的区块进场：同时放几个，谁先进。只管 {@code DistanceManager} 那一条队，别的队照原版。 */
@Mixin(ChunkTaskPriorityQueue.class)
public abstract class ChunkTaskPriorityQueueMixin<T> implements ChunkFocus.Queue {
    @Shadow @Final private List<Long2ObjectLinkedOpenHashMap<List<Optional<T>>>> taskQueue;
    @Shadow private volatile int firstQueue;
    @Unique private ChunkFocus gdynworld$focus;

    @Override
    public void gdynworld$focus(ChunkFocus focus) {
        gdynworld$focus = focus;
    }

    @ModifyExpressionValue(method = "pop", at = @At(value = "FIELD", target = "Lnet/minecraft/server/level/ChunkTaskPriorityQueue;maxTasks:I", opcode = Opcodes.GETFIELD))
    private int gdynworld$inFlight(int vanilla) {
        return gdynworld$focus == null ? vanilla : Math.max(vanilla, ChunkConfig.inFlight());
    }

    /** 把要先进的那个挪到队头，剩下的原版自己做。 */
    @Inject(method = "pop", at = @At("HEAD"))
    private void gdynworld$pick(CallbackInfoReturnable<Stream<?>> cir) {
        if (gdynworld$focus == null || !gdynworld$focus.active()) return;
        long best = 0;
        int at = -1;
        double least = Double.MAX_VALUE;
        for (int i = firstQueue; i < taskQueue.size(); i++) {
            var level = taskQueue.get(i);
            if (level.isEmpty()) continue;
            for (var it = level.keySet().iterator(); it.hasNext(); ) {
                long pos = it.nextLong();
                double d = gdynworld$focus.distance(pos);
                if (d < least) {
                    least = d;
                    best = pos;
                    at = i;
                }
            }
        }
        if (at < 0) return;
        // 名次只在这一次有用，挪到最前面那一档不影响之后重新排
        if (at != firstQueue) {
            var list = taskQueue.get(at).remove(best);
            taskQueue.get(firstQueue).put(best, list);
        }
        taskQueue.get(firstQueue).getAndMoveToFirst(best);
    }
}
