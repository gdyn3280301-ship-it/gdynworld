package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 树冠里面的面不画：往外连着两格都是树叶的那一面，从外面几乎看不到。 */
@Mixin(Block.class)
public abstract class LeavesMixin {
    @Inject(method = "shouldRenderFace", at = @At("HEAD"), cancellable = true)
    private static void gdynworld$inside(BlockState state, BlockGetter level, BlockPos at, Direction face, BlockPos next, CallbackInfoReturnable<Boolean> cir) {
        if (state.getBlock() instanceof LeavesBlock && level instanceof RenderChunkRegion && GdynClientConfig.cullLeaves() && RenderMode.custom()
                && level.getBlockState(next).getBlock() instanceof LeavesBlock && level.getBlockState(next.relative(face)).getBlock() instanceof LeavesBlock) cir.setReturnValue(false);
    }
}
