package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads;
import com.gaodynasty.gdynworld.internal.territory.Territory;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.Map;

/**
 * Chunk view of control mode (N): every chunk around the camera is outlined on the ground and
 * tinted by territory — yours green, others' red, border orange, wild untinted. Click a chunk to
 * select it; its details show in the chunk window.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ControlChunkView {
    static final int RADIUS = 8;
    private static final int REFRESH_TICKS = 40;

    static boolean active;
    @Nullable
    static ChunkPos selected;
    private static int refreshIn;

    private ControlChunkView() {}

    static void toggle() {
        active = !active;
        refreshIn = 0;
        if (!active) {
            selected = null;
        }
    }

    @Nullable
    static ChunkMapPayloads.Entry entry(ChunkPos pos) {
        return ChunkMapPayloads.index().get(pos.toLong());
    }

    static Territory.Status status(ChunkPos pos) {
        ChunkMapPayloads.Entry e = entry(pos);
        return e != null ? e.statusEnum() : Territory.Status.WILD;
    }

    static int color(Territory.Status s) {
        return switch (s) {
            case MINE -> 0x8BE08B;
            case OTHERS -> 0xFF6A5F;
            case CONTESTED -> 0xFFB347;
            case WILD -> 0xC7C7CC;
        };
    }

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        if (!active || !ControlCamera.isActive()) {
            return;
        }
        if (--refreshIn <= 0) {
            refreshIn = REFRESH_TICKS;
            ChunkPos c = new ChunkPos(net.minecraft.core.BlockPos.containing(ControlCamera.focus()));
            PacketDistributor.sendToServer(new ChunkMapPayloads.Request(c.x, c.z, RADIUS));
        }
    }

    @SubscribeEvent
    static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || !active || !ControlCamera.isActive()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        PoseStack pose = event.getPoseStack();
        if (mc.level == null || pose == null) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        ChunkPos center = new ChunkPos(net.minecraft.core.BlockPos.containing(ControlCamera.focus()));
        Map<Long, ChunkMapPayloads.Entry> data = ChunkMapPayloads.index();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Matrix4f m = pose.last().pose();

        // A flat map layer floating just above the ground the camera looks at, drawn over everything
        // (no depth test), like a strategy map: one translucent sheet per chunk, borders as bands on it.
        // Hugging the terrain made it break up over trees, walls and slopes.
        if (Double.isNaN(planeY)) {
            planeY = ControlCamera.focus().y + 1.5;
        }
        float y = (float) (planeY - cam.y);
        VertexConsumer vc = buffers.getBuffer(XrayRenderTypes.QUADS);
        for (int cx = center.x - RADIUS; cx <= center.x + RADIUS; cx++) {
            for (int cz = center.z - RADIUS; cz <= center.z + RADIUS; cz++) {
                if (!mc.level.getChunkSource().hasChunk(cx, cz)) {
                    continue; // fog: nothing drawn (will become a dark cover)
                }
                ChunkMapPayloads.Entry e = data.get(ChunkPos.asLong(cx, cz));
                Territory.Status s = e != null ? e.statusEnum() : Territory.Status.WILD;
                boolean isSelected = selected != null && selected.x == cx && selected.z == cz;
                int rgb = e != null && e.color() >= 0 ? e.color() : color(s);
                float x0 = (float) ((cx << 4) - cam.x), z0 = (float) ((cz << 4) - cam.z);
                // Fill: owned land tinted, wild land clear; the selected chunk lighter.
                int fillAlpha = isSelected ? 0x40 : s == Territory.Status.WILD ? 0 : s == Territory.Status.MINE ? 0x30 : 0x24;
                if (fillAlpha > 0) {
                    quad(vc, m, x0, z0, x0 + 16, z0 + 16, y, (fillAlpha << 24) | (isSelected ? 0xFFFFFF : rgb));
                }
                // Border bands inside the chunk edge: own land thickest, wild thin and dashed.
                float w = isSelected ? 0.6F : switch (s) {
                    case MINE -> 0.7F;
                    case OTHERS, CONTESTED -> 0.42F;
                    case WILD -> 0.16F;
                };
                int a = s == Territory.Status.WILD && !isSelected ? 0x55 : 0xD0;
                int band = (a << 24) | (isSelected ? 0xFFFFFF : rgb);
                boolean dashed = s == Territory.Status.WILD && !isSelected;
                for (int i = 0; i < 16; i += 2) {
                    if (dashed && (i / 2) % 2 == 1) {
                        continue;
                    }
                    quad(vc, m, x0 + i, z0, x0 + i + 2, z0 + w, y, band);                 // north
                    quad(vc, m, x0 + i, z0 + 16 - w, x0 + i + 2, z0 + 16, y, band);       // south
                    quad(vc, m, x0, z0 + i, x0 + w, z0 + i + 2, y, band);                 // west
                    quad(vc, m, x0 + 16 - w, z0 + i, x0 + 16, z0 + i + 2, y, band);       // east
                }
            }
        }
        buffers.endBatch(XrayRenderTypes.QUADS);
    }

    /** Height of the map layer: eases after the ground the camera looks at, so it doesn't jump on every hill. */
    private static double planeY = Double.NaN;

    @SubscribeEvent
    static void onFrame(ClientTickEvent.Pre event) {
        if (!active || !ControlCamera.isActive()) {
            planeY = Double.NaN;
            return;
        }
        double target = ControlCamera.focus().y + 1.5;
        planeY = Double.isNaN(planeY) ? target : planeY + (target - planeY) * 0.15;
    }

    private static void quad(VertexConsumer vc, Matrix4f m, float x0, float z0, float x1, float z1, float y, int argb) {
        vc.addVertex(m, x0, y, z0).setColor(argb);
        vc.addVertex(m, x0, y, z1).setColor(argb);
        vc.addVertex(m, x1, y, z1).setColor(argb);
        vc.addVertex(m, x1, y, z0).setColor(argb);
    }
}
