package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.MaterialSink;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainMaterials;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 区块编译线程：画每个方块 / 流体前把材质编号交给顶点缓冲（只读 {@link TerrainMaterials} 的不可变表，不碰脚本和 GL）。 */
@Mixin(SectionCompiler.class)
public abstract class SectionCompilerMixin {
    /** 有两个同名的，只写名字会挂到转手的那个上，里面什么都没有。 */
    @org.spongepowered.asm.mixin.Unique
    private static final String COMPILE = "compile(Lnet/minecraft/core/SectionPos;Lnet/minecraft/client/renderer/chunk/RenderChunkRegion;Lcom/mojang/blaze3d/vertex/VertexSorting;Lnet/minecraft/client/renderer/SectionBufferBuilderPack;Ljava/util/List;)Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;";

    @Inject(method = SectionCompilerMixin.COMPILE, at = @At("HEAD"))
    private void gdynworld$pinMaterials(net.minecraft.core.SectionPos section, net.minecraft.client.renderer.chunk.RenderChunkRegion region,
            com.mojang.blaze3d.vertex.VertexSorting sorting, net.minecraft.client.renderer.SectionBufferBuilderPack pack,
            java.util.List<?> more, CallbackInfoReturnable<SectionCompiler.Results> cir) {
        com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions.beginSection(section);
        TerrainMaterials.pin();
        com.gaodynasty.gdynworld.internal.client.fx.terrain.LocalMesh.begin(section);
    }

    @Inject(method = SectionCompilerMixin.COMPILE, at = @At("RETURN"))
    private void gdynworld$unpinMaterials(net.minecraft.core.SectionPos section, net.minecraft.client.renderer.chunk.RenderChunkRegion region, com.mojang.blaze3d.vertex.VertexSorting sorting,
            net.minecraft.client.renderer.SectionBufferBuilderPack pack, java.util.List<?> more, CallbackInfoReturnable<SectionCompiler.Results> cir) {
        com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions.endSection();
        com.gaodynasty.gdynworld.internal.client.fx.terrain.LocalMesh.finish();
        TerrainMaterials.unpin();
        com.gaodynasty.gdynworld.internal.client.fx.terrain.MeshRuns.prepare(section, cir.getReturnValue().renderedLayers);
    }

    @WrapOperation(method = SectionCompilerMixin.COMPILE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;Lnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V"))
    private void gdynworld$blockMaterial(BlockRenderDispatcher dispatcher, BlockState state, BlockPos pos, BlockAndTintGetter level,
                                         PoseStack pose, VertexConsumer consumer, boolean cull, RandomSource random,
                                         ModelData data, RenderType type, Operation<Void> original) {
        int id = TerrainMaterials.of(state);
        MaterialSink sink = consumer instanceof MaterialSink m && id >= 0 ? m : null;
        if (sink != null) sink.gdynworld$material(id);
        try {
            if (cull && com.gaodynasty.gdynworld.internal.client.fx.terrain.LocalMesh.active()
                    && com.gaodynasty.gdynworld.internal.client.fx.terrain.LocalMesh.render(dispatcher, state, pos,
                    level, consumer, data, type, id, () -> original.call(dispatcher, state, pos, level, pose, consumer, true, random, data, type))) return;
            original.call(dispatcher, state, pos, level, pose, consumer, cull, random, data, type);
        } finally {
            if (sink != null) sink.gdynworld$material(-1);
        }
    }

    @WrapOperation(method = SectionCompilerMixin.COMPILE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderLiquid(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)V"))
    private void gdynworld$fluidMaterial(BlockRenderDispatcher dispatcher, BlockPos pos, BlockAndTintGetter level,
                                         VertexConsumer consumer, BlockState state, FluidState fluid, Operation<Void> original) {
        int id = TerrainMaterials.of(fluid, !(state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock));
        if (id < 0 || !(consumer instanceof com.gaodynasty.gdynworld.internal.client.fx.MaterialSink sink)) {
            original.call(dispatcher, pos, level, consumer, state, fluid);
            return;
        }
        sink.gdynworld$material(id);
        try {
            original.call(dispatcher, pos, level, consumer, state, fluid);
        } finally {
            sink.gdynworld$material(-1);
        }
    }

    /** 六面都被实心方块盖住的，一个面也不会留下，不用去问模型。 */
    @WrapOperation(method = SectionCompilerMixin.COMPILE, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getRenderShape()Lnet/minecraft/world/level/block/RenderShape;"))
    private net.minecraft.world.level.block.RenderShape gdynworld$buried(BlockState state, Operation<net.minecraft.world.level.block.RenderShape> original,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.client.renderer.chunk.RenderChunkRegion region,
            @com.llamalad7.mixinextras.sugar.Local(ordinal = 2) BlockPos pos) {
        return com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions.buried(region, pos, state) ? net.minecraft.world.level.block.RenderShape.INVISIBLE : original.call(state);
    }
}
