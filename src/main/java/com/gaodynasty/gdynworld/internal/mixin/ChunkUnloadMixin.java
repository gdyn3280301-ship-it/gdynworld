package com.gaodynasty.gdynworld.internal.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Queue;

/**
 * 关世界时原版不限时间地处理卸载队列，还在生成的区块会把自己一直排回队尾，主线程就卡死在「保存世界」。
 * 每次只处理一开始就在队里的，剩下的下一轮再说，生成的收尾才轮得到。
 */
@Mixin(ChunkMap.class)
public abstract class ChunkUnloadMixin {
    @WrapOperation(method = "processUnloads", at = @At(value = "INVOKE", target = "Ljava/util/Queue;poll()Ljava/lang/Object;"))
    private Object gdynworld$once(Queue<?> queue, Operation<Object> vanilla, @Share("left") LocalIntRef left) {
        if (left.get() == 0) left.set(queue.size() + 1);   // 第一次
        if (left.get() == 1) return null;
        left.set(left.get() - 1);
        return vanilla.call(queue);
    }
}
