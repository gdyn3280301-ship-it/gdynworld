package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathTypeCache;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 原版每个世界有一份寻路类型缓存（主线程用，不是线程安全的）。后台寻路线程上不读也不写它，直接按（拷贝里的）方块算。
 */
@Mixin(PathTypeCache.class)
public abstract class PathTypeCacheMixin {
    @Inject(method = "getOrCompute", at = @At("HEAD"), cancellable = true)
    private void gdynworld$offThread(BlockGetter level, BlockPos pos, CallbackInfoReturnable<PathType> cir) {
        if (Workers.onWorker()) {
            if (level instanceof com.gaodynasty.gdynworld.internal.npc.ai.path.SnapshotRegion
                    && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.snapshotPaths())
                cir.setReturnValue(com.gaodynasty.gdynworld.internal.concurrent.SnapshotPaths.get(level, pos));
            else cir.setReturnValue(WalkNodeEvaluator.getPathTypeFromState(level, pos));
        }
    }
}
