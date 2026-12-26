package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.physics.DecorWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 客户端的方块变了：装饰物体看到的地形和远景跟着改。 */
@Mixin(LevelChunk.class)
public abstract class ClientChunkMixin {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void gdynworld$decor(BlockPos pos, BlockState state, boolean isMoving, CallbackInfoReturnable<BlockState> cir) {
        var level = ((LevelChunk) (Object) this).getLevel();
        if (!level.isClientSide || cir.getReturnValue() == null) return;
        com.gaodynasty.gdynworld.internal.client.fx.terrain.Unseen.changed(level, pos);
        DecorWorld.blockChanged(level, pos);
        com.gaodynasty.gdynworld.internal.client.far.FarTerrain.blockChanged(level, pos);
    }
}
