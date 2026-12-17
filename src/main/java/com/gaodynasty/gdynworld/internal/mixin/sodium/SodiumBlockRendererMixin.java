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

@Mixin(value = BlockRenderer.class, remap = false)
public abstract class SodiumBlockRendererMixin {
    @Unique private BlockState gdyn$state;

    @Inject(method = "renderModel", at = @At("HEAD"))
    private void gdyn$block(BakedModel model, BlockState state, BlockPos pos, BlockPos origin, CallbackInfo ci) {
        int[] s = SodiumMaterialBits.state();
        s[0] = Math.max(0, TerrainMaterials.of(state));
        s[1] = -1;
        gdyn$state = state;
    }

    @Inject(method = "renderModel", at = @At("RETURN"))
    private void gdyn$blockEnd(CallbackInfo ci) {
        int[] s = SodiumMaterialBits.state();
        s[0] = 0;
        s[1] = -1;
        gdyn$state = null;
    }

    @Inject(method = "bufferQuad", at = @At("HEAD"))
    private void gdyn$face(MutableQuadViewImpl quad, float[] brightness, net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.Material material, CallbackInfo ci) {
        if (gdyn$state == null || !TerrainMaterials.hasFaceRules()) return;
        if (!((Object) quad instanceof net.caffeinemc.mods.sodium.client.model.quad.ModelQuadView view)) return;
        SodiumMaterialBits.state()[1] = TerrainMaterials.face(gdyn$state, view.getLightFace(), view.getSprite());
    }

    @Inject(method = "bufferQuad", at = @At("RETURN"))
    private void gdyn$faceEnd(CallbackInfo ci) {
        SodiumMaterialBits.state()[1] = -1;
    }
}
