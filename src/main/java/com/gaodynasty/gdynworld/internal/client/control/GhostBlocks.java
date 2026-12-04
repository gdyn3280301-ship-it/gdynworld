package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.building.BlueprintCells;
import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 半透明的「虚影」方块：通用的绘制工具（客户端脚本通过 {@code WorldDraw.ghostBlock} 用），不改世界。
 * 画什么（正在放的建筑、没建完 / 损坏的建筑缺的格位）由内置客户端脚本 core:BuildingBasics 决定。
 */
public final class GhostBlocks {
    private static final float SHRINK = 0.96F;

    /** 按建筑缓存已定位的蓝图，并与生成它时使用的同步视图关联。 */
    private static final Map<UUID, Map.Entry<ClientBuildings.View, Map<BlockPos, BlockState>>> CACHE = new HashMap<>();

    private GhostBlocks() {}

    /** 建筑蓝图摆到它的位置以后的格位（按同步视图缓存）。 */
    public static Map<BlockPos, BlockState> cells(ClientBuildings.View view) {
        CACHE.keySet().removeIf(id -> ClientBuildings.building(id) == null);
        var cached = CACHE.get(view.id());
        if (cached != null && cached.getKey() == view) {
            return cached.getValue();
        }
        var placed = BlueprintCells.placed(ClientBuildings.blueprint(view.typeId()), view.origin(),
                Rotation.values()[Math.floorMod(view.rotation(), 4)]);
        CACHE.put(view.id(), Map.entry(view, placed));
        return placed;
    }

    /** 画一个虚影方块（{@code alpha} 0～255，颜色乘到方块模型上）。 */
    public static void draw(PoseStack pose, MultiBufferSource buffers, RenderType type, BlockRenderDispatcher dispatcher,
                            Vec3 cam, BlockPos pos, BlockState state, float r, float g, float b, int alpha) {
        if (state.getRenderShape() != RenderShape.MODEL) {
            return;
        }
        pose.pushPose();
        pose.translate(pos.getX() - cam.x + 0.5, pos.getY() - cam.y + 0.5, pos.getZ() - cam.z + 0.5);
        pose.scale(SHRINK, SHRINK, SHRINK);
        pose.translate(-0.5, -0.5, -0.5);
        VertexConsumer consumer = new Tinted(buffers.getBuffer(type), alpha);
        dispatcher.getModelRenderer().renderModel(pose.last(), consumer, state, dispatcher.getBlockModel(state),
                r, g, b, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        pose.popPose();
    }

    /** 通过顶点，扩大它们的阿尔法 (否则方块模型是不透明的). */
    private record Tinted(VertexConsumer delegate, int alpha) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            delegate.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int a) {
            delegate.setColor(red, green, blue, a * alpha / 255);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            delegate.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            delegate.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            delegate.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            delegate.setNormal(x, y, z);
            return this;
        }
    }
}
