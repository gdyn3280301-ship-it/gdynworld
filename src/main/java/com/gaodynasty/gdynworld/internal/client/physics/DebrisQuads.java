package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.ArrayList;
import java.util.IdentityHashMap;

/** 只缓存单层、无染色的基础模型。位置和亮度每个碎块独立。 */
final class DebrisQuads {
    private record Batch(SimpleBakedModel model, RenderType type, BakedQuad[] faces) {}
    private static final IdentityHashMap<BlockState,Batch> CACHE = new IdentityHashMap<>();
    private static int generation;

    static boolean draw(Minecraft mc, BlockState state, PoseStack pose, MultiBufferSource buffers, int light) {
        if (state.getRenderShape() != RenderShape.MODEL || state.hasBlockEntity()) return false;
        if (!(mc.getBlockRenderer().getBlockModel(state) instanceof SimpleBakedModel model)) return false;
        int current = TerrainAtlas.generation();
        if (generation != current || CACHE.size() >= 512) {
            CACHE.clear();
            generation = current;
        }
        Batch batch = CACHE.get(state);
        if (batch == null || batch.model != model) {
            var random = RandomSource.create(42);
            var it = model.getRenderTypes(state,random,ModelData.EMPTY).iterator();
            if (!it.hasNext()) return false;
            RenderType type = it.next();
            if (it.hasNext()) return false;
            var faces = new ArrayList<BakedQuad>();
            for (var d : Direction.values()) {
                random.setSeed(42);
                faces.addAll(model.getQuads(state,d,random,ModelData.EMPTY,type));
            }
            random.setSeed(42);
            faces.addAll(model.getQuads(state,null,random,ModelData.EMPTY,type));
            if (faces.stream().anyMatch(BakedQuad::isTinted)) faces.clear();
            batch = new Batch(model,RenderTypeHelper.getEntityRenderType(type,false),faces.toArray(BakedQuad[]::new));
            CACHE.put(state,batch);
        }
        if (batch.faces.length == 0) return false;
        var out = buffers.getBuffer(batch.type);
        for (BakedQuad face : batch.faces)
            out.putBulkData(pose.last(),face,1,1,1,1,light,OverlayTexture.NO_OVERLAY);
        return true;
    }
}
