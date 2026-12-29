package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.concurrent.SnapshotPaths;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.npc.ai.path.SnapshotRegion;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WalkNodeEvaluator.class)
abstract class WalkNeighboursMixin {
    @Inject(method = "checkNeighbourBlocks", at = @At("HEAD"), cancellable = true)
    private static void gdynworld$neutral(PathfindingContext context, int x, int y, int z, PathType fallback,
                                           CallbackInfoReturnable<PathType> result) {
        if (context.level() instanceof SnapshotRegion && Workers.onWorker() && GdynServerConfig.snapshotPaths()
                && SnapshotPaths.neutral(context, x, y, z)) result.setReturnValue(fallback);
    }
}
