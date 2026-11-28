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
 * Translucent "ghost" blocks of blueprints in control mode: the building being placed (blue where it
 * fits, red where something is in the way), and the missing cells of unfinished or damaged buildings.
 * Client-only rendering; the world is untouched.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class GhostBlocks {
    private static final int MAX_GHOSTS = 6000;
    private static final double BUILDING_RANGE = 96.0;
    private static final float SHRINK = 0.96F;

    /** Per building: its placed blueprint, cached against the synced view it was made from. */
    private static final Map<UUID, Map.Entry<ClientBuildings.View, Map<BlockPos, BlockState>>> CACHE = new HashMap<>();

    private GhostBlocks() {}

    @SubscribeEvent
    static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || !ControlCamera.isActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        PoseStack pose = event.getPoseStack();
        if (level == null || pose == null) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        RenderType type = Sheets.translucentCullBlockSheet();
        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();
        int[] budget = {MAX_GHOSTS};

        // Building being placed.
        boolean placing = ControlBuild.placeMode();
        if (placing) {
            for (Map.Entry<BlockPos, BlockState> e : ControlBuild.placeCells.entrySet()) {
                boolean free = ControlBuild.cellFree(level, e.getKey(), e.getValue());
                if (free && com.gaodynasty.gdynworld.internal.building.Dyeables.matches(level.getBlockState(e.getKey()), e.getValue())) {
                    continue;
                }
                draw(pose, buffers, type, dispatcher, cam, e.getKey(), e.getValue(),
                        free ? 0.55F : 1.0F, free ? 0.8F : 0.35F, free ? 1.0F : 0.3F, free ? 120 : 150, budget);
            }
        }

        // Missing parts of unfinished / damaged buildings nearby.
        CACHE.keySet().removeIf(id -> ClientBuildings.buildings().stream().noneMatch(v -> v.id().equals(id)));
        for (ClientBuildings.View view : ClientBuildings.buildings()) {
            if (view.completeness() >= 0.9999F || budget[0] <= 0) {
                continue;
            }
            Vec3 center = view.bounds().getCenter().getCenter();
            if (center.distanceTo(cam) > BUILDING_RANGE) {
                continue;
            }
            for (Map.Entry<BlockPos, BlockState> e : cells(view).entrySet()) {
                BlockState current = level.getBlockState(e.getKey());
                if (com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, e.getValue()) || !current.canBeReplaced()) {
                    continue;
                }
                draw(pose, buffers, type, dispatcher, cam, e.getKey(), e.getValue(), 0.6F, 0.85F, 1.0F, 90, budget);
            }
        }
        buffers.endBatch(type);
    }

    private static Map<BlockPos, BlockState> cells(ClientBuildings.View view) {
        var cached = CACHE.get(view.id());
        if (cached != null && cached.getKey() == view) {
            return cached.getValue();
        }
        var placed = BlueprintCells.placed(ClientBuildings.blueprint(view.typeId()), view.origin(),
                Rotation.values()[Math.floorMod(view.rotation(), 4)]);
        CACHE.put(view.id(), Map.entry(view, placed));
        return placed;
    }

    private static void draw(PoseStack pose, MultiBufferSource buffers, RenderType type, BlockRenderDispatcher dispatcher,
                             Vec3 cam, BlockPos pos, BlockState state, float r, float g, float b, int alpha, int[] budget) {
        if (budget[0]-- <= 0 || state.getRenderShape() != RenderShape.MODEL) {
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

    /** Passes vertices through, scaling their alpha (block models are drawn opaque otherwise). */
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
