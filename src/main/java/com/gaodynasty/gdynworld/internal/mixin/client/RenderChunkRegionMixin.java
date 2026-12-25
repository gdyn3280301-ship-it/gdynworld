package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.physics.Shades;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(RenderChunkRegion.class)
abstract class RenderChunkRegionMixin {
    @ModifyReturnValue(method = "getBlockState", at = @At("RETURN"))
    private BlockState gdynworld$shade(BlockState real, BlockPos pos) {
        return Shades.of(real, pos);
    }
}
