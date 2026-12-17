package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.MaterialSink;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainMaterials;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/** 区块编译：逐面 / 逐贴图材质规则按每个四边形的朝向和贴图覆盖整块的材质编号（没有逐面规则时直接走原逻辑）。 */
@Mixin(ModelBlockRenderer.class)
public abstract class ModelBlockRendererMixin {
    @WrapMethod(method = "putQuadData", require = 0)
    private void gdynworld$faceMaterial(BlockAndTintGetter level, BlockState state, BlockPos pos, VertexConsumer consumer, PoseStack.Pose pose,
                                        BakedQuad quad, float b0, float b1, float b2, float b3, int l0, int l1, int l2, int l3, int overlay,
                                        Operation<Void> original) {
        if (!(consumer instanceof MaterialSink sink) || !TerrainMaterials.hasFaceRules()) {
            original.call(level, state, pos, consumer, pose, quad, b0, b1, b2, b3, l0, l1, l2, l3, overlay);
            return;
        }
        int face = TerrainMaterials.face(state, quad.getDirection(), quad.getSprite());
        if (face < 0) {
            original.call(level, state, pos, consumer, pose, quad, b0, b1, b2, b3, l0, l1, l2, l3, overlay);
            return;
        }
        int before = sink.gdynworld$material();
        sink.gdynworld$material(face);
        try {
            original.call(level, state, pos, consumer, pose, quad, b0, b1, b2, b3, l0, l1, l2, l3, overlay);
        } finally {
            sink.gdynworld$material(before);
        }
    }
}
