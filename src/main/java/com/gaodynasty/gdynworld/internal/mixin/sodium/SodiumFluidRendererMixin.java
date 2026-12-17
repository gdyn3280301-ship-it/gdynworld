package com.gaodynasty.gdynworld.internal.mixin.sodium;

import com.gaodynasty.gdynworld.internal.client.fx.TerrainMaterials;
import com.gaodynasty.gdynworld.internal.client.fx.sodium.SodiumMaterialBits;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderMeshingTask;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex;
import net.caffeinemc.mods.sodium.client.render.frapi.mesh.MutableQuadViewImpl;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = DefaultFluidRenderer.class, remap = false)
public abstract class SodiumFluidRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void gdyn$fluid(net.caffeinemc.mods.sodium.client.world.LevelSlice level, BlockState block, FluidState fluid, BlockPos pos, BlockPos offset,
                            net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.TranslucentGeometryCollector collector,
                            net.caffeinemc.mods.sodium.client.render.chunk.compile.buffers.ChunkModelBuilder builder,
                            net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.Material material,
                            net.caffeinemc.mods.sodium.client.model.color.ColorProvider<FluidState> color,
                            net.minecraft.client.renderer.texture.TextureAtlasSprite[] sprites, CallbackInfo ci) {
        int[] s = SodiumMaterialBits.state();
        s[0] = Math.max(0, TerrainMaterials.of(fluid, !(block.getBlock() instanceof LiquidBlock)));
        s[1] = -1;
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void gdyn$fluidEnd(CallbackInfo ci) {
        SodiumMaterialBits.state()[0] = 0;
    }
}
