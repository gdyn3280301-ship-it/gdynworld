package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.npc.ai.path.SectionSnapshots;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 方块变了：作废后台寻路用的那一段区块拷贝（{@link SectionSnapshots}），通知范围包含它的建筑复核完整度。 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void gdynworld$sectionChanged(BlockPos pos, BlockState state, boolean isMoving, CallbackInfoReturnable<BlockState> cir) {
        if (cir.getReturnValue()!=null) {
            var world=((LevelChunk)(Object)this).getLevel();
            if (world.isClientSide()) com.gaodynasty.gdynworld.internal.concurrent.BlockSignals.clientChanged(world,pos);
            else if (world instanceof com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel space)
                com.gaodynasty.gdynworld.internal.concurrent.BlockSignals.changed(space,pos);
        }
        if (cir.getReturnValue() != null && !cir.getReturnValue().is(state.getBlock()) && ((LevelChunk) (Object) this).getLevel() instanceof ServerLevel l) {
            com.gaodynasty.gdynworld.internal.physics.damage.DamageStore.replaced(l, pos);
            com.gaodynasty.gdynworld.internal.physics.heat.HeatStore.replaced(l, pos, state);
        }
        if (cir.getReturnValue() != null && ((LevelChunk) (Object) this).getLevel() instanceof ServerLevel level
                && !(level instanceof com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel)) {   // 船上的方块不是地形
            com.gaodynasty.gdynworld.internal.world.BlastCache.changed();
            SectionSnapshots.changed(level, pos);
            com.gaodynasty.gdynworld.internal.concurrent.BlockSignals.changed(level, pos);
            com.gaodynasty.gdynworld.internal.physics.builtin.BuiltinBackend.blockChanged(level, pos);
            com.gaodynasty.gdynworld.internal.building.BuildingManager.blockChanged(level, pos);   // 建筑完整度按通知复核
            com.gaodynasty.gdynworld.internal.far.FarServer.blockChanged(level, pos);
        }
    }
}
