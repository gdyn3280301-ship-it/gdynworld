package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.ClientWorkSites;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSite;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * In-world markers for control mode: a flat square frame under each selected NPC's feet, a
 * dashed waypoint line to where it is going, and a
 * shrinking square "ping" where a move order was given.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ControlWorldMarkers {
    private static final int SELECTION_COLOR = 0xE664D2FF;
    private static final int SELECTION_FILL = 0x2864D2FF;
    private static final int PING_COLOR = 0x0064FF8C; // alpha applied per frame
    private static final float LINE = 0.07F;
    private static final float LIFT = 0.03F;
    private static final long PING_MILLIS = 600;
    /** Sites with more remaining blocks than this are drawn as one box instead of per block. */
    private static final int PER_BLOCK_OUTLINE_LIMIT = 512;
    private static final int WAYPOINT_COLOR = 0xB464FF8C;
    private static final int QUEUE_COLOR = 0x7864D2FF;
    private static final float WAYPOINT_WIDTH = 0.08F;
    private static final float DASH_LENGTH = 0.5F;
    private static final float DASH_PERIOD = 0.9F;

    private record Ping(Vec3 pos, long start, int color) {}

    private static final List<Ping> pings = new ArrayList<>();

    private ControlWorldMarkers() {}

    static void ping(Vec3 pos) {
        pings.add(new Ping(pos, Util.getMillis(), PING_COLOR));
    }

    /** Red ping where an attack order was given. */
    static void attackPing(Vec3 pos) {
        pings.add(new Ping(pos, Util.getMillis(), ATTACK_COLOR & 0x00FFFFFF));
    }

    private static final int ATTACK_COLOR = 0xD2FF453A;
    /** Clearing moves (dig / bridge through): amber. */
    private static final int CLEARING_COLOR = 0xD2FFB020;

    static void clearingPing(Vec3 pos) {
        pings.add(new Ping(pos, Util.getMillis(), CLEARING_COLOR & 0x00FFFFFF));
    }

    @SubscribeEvent
    static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || !ControlCamera.isActive()) {
            return;
        }
        PoseStack poseStack = event.getPoseStack();
        if (poseStack == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Vec3 cam = event.getCamera().getPosition();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(RenderType.debugQuads());
        Matrix4f m = poseStack.last().pose();

        for (GdynNpc npc : ControlSelection.npcs()) {
            float x = (float) (Mth.lerp(partialTick, npc.xo, npc.getX()) - cam.x);
            float y = (float) (Mth.lerp(partialTick, npc.yo, npc.getY()) - cam.y) + LIFT;
            float z = (float) (Mth.lerp(partialTick, npc.zo, npc.getZ()) - cam.z);
            float half = npc.getBbWidth() / 2.0F + 0.3F;
            quad(vc, m, x - half + LINE, z - half + LINE, x + half - LINE, z + half - LINE, y, SELECTION_FILL);
            frame(vc, m, x, y, z, half, SELECTION_COLOR);

            BlockPos target = npc.taskTarget();
            if (target != null) {
                float tx = (float) (target.getX() + 0.5 - cam.x);
                float ty = (float) (target.getY() - cam.y) + LIFT;
                float tz = (float) (target.getZ() + 0.5 - cam.z);
                int wayColor = switch (npc.activity()) {
                    case ATTACKING -> ATTACK_COLOR;
                    case CLEARING -> CLEARING_COLOR;
                    default -> WAYPOINT_COLOR;
                };
                dashedLine(vc, m, x, y, z, tx, ty, tz, wayColor);
                frame(vc, m, tx, ty, tz, 0.35F, wayColor);
                // Shift-queued orders: the rest of the route, fainter, stop by stop.
                float px = tx, py = ty, pz = tz;
                for (BlockPos next : npc.queuedTargets()) {
                    float nx = (float) (next.getX() + 0.5 - cam.x);
                    float ny = (float) (next.getY() - cam.y) + LIFT;
                    float nz = (float) (next.getZ() + 0.5 - cam.z);
                    dashedLine(vc, m, px, py, pz, nx, ny, nz, QUEUE_COLOR);
                    frame(vc, m, nx, ny, nz, 0.3F, QUEUE_COLOR);
                    px = nx;
                    py = ny;
                    pz = nz;
                }
            }
        }

        long now = Util.getMillis();
        pings.removeIf(p -> now - p.start >= PING_MILLIS);
        for (Ping p : pings) {
            float t = (now - p.start) / (float) PING_MILLIS;
            float half = Mth.lerp(t, 0.9F, 0.25F);
            int alpha = (int) ((1.0F - t) * 230.0F);
            frame(vc, m, (float) (p.pos.x - cam.x), (float) (p.pos.y - cam.y) + LIFT, (float) (p.pos.z - cam.z),
                    half, (alpha << 24) | p.color);
        }
        // The unit an attack click would hit: a red frame under its feet.
        if (ControlAttack.hoveredTarget >= 0 && mc.level != null
                && mc.level.getEntity(ControlAttack.hoveredTarget) instanceof net.minecraft.world.entity.LivingEntity target) {
            float tx = (float) (Mth.lerp(partialTick, target.xo, target.getX()) - cam.x);
            float ty = (float) (Mth.lerp(partialTick, target.yo, target.getY()) - cam.y) + LIFT;
            float tz = (float) (Mth.lerp(partialTick, target.zo, target.getZ()) - cam.z);
            frame(vc, m, tx, ty, tz, target.getBbWidth() / 2.0F + 0.3F, ATTACK_COLOR);
        }

        buffers.endBatch(RenderType.debugQuads());

        // Dig sites from the server (faint red; the one under the cursor brighter), then the
        // transient marks: vein preview (orange), dragged box and hovered block (bright red).
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        for (WorkSites.SyncPayload.Site site : ClientWorkSites.sites()) {
            boolean hot = site.id().equals(ControlDigMarks.hoveredSite);
            float alpha = hot ? 0.95F : 0.45F;
            boolean build = site.kind() == WorkSite.Kind.BUILD; // build sites blue, dig sites red
            float r = build ? 0.3F : 1.0F, gr = build ? 0.65F : 0.3F, b = build ? 1.0F : 0.25F;
            if (build && site.building().isPresent() && !hot) {
                continue; // building sites show as ghost blocks; outlines only when pointed at
            }
            if (site.blocks().size() <= PER_BLOCK_OUTLINE_LIMIT) {
                for (BlockPos pos : site.blocks()) {
                    LevelRenderer.renderLineBox(poseStack, lines, digBox(BoundingBox.fromCorners(pos, pos), cam, build ? -0.06 : 0.004),
                            r, gr, b, alpha);
                }
            } else {
                BoundingBox box = BoundingBox.encapsulatingPositions(site.blocks()).orElse(null);
                if (box != null) {
                    LevelRenderer.renderLineBox(poseStack, lines, digBox(box, cam, 0.004), r, gr, b, alpha);
                }
            }
        }
        // Hovered building: outline in the colour of what a right-click would do; a just-ordered one flashes.
        var hovered = ControlBuildingHover.building;
        if (hovered != null && !ControlSelection.isBuildingSelected(hovered.id())) {
            int c = ControlBuildingHover.action.color;
            LevelRenderer.renderLineBox(poseStack, lines, digBox(hovered.bounds(), cam, 0.05),
                    ((c >> 16) & 0xFF) / 255.0F, ((c >> 8) & 0xFF) / 255.0F, (c & 0xFF) / 255.0F, 0.9F);
        }
        var flash = ControlBuildingHover.flashing();
        if (flash != null) {
            float t = ControlBuildingHover.flashProgress();
            LevelRenderer.renderLineBox(poseStack, lines, digBox(flash.bounds(), cam, 0.05 + t * 0.6), 0.55F, 0.9F, 0.55F, 1.0F - t);
        }
        // Selected buildings: their outline in the selection colour.
        for (var v : ControlSelection.buildingViews()) {
            LevelRenderer.renderLineBox(poseStack, lines, digBox(v.bounds(), cam, 0.03), 0.39F, 0.82F, 1.0F, 1.0F);
        }
        // Quick-build preview: cells that will be filled (blue) and occupied ones that are skipped (grey).
        if (mc.level != null) {
            for (BlockPos pos : ControlBuild.preview) {
                boolean free = mc.level.getBlockState(pos).canBeReplaced();
                LevelRenderer.renderLineBox(poseStack, lines, digBox(BoundingBox.fromCorners(pos, pos), cam, free ? -0.04 : 0.01),
                        free ? 0.35F : 0.6F, free ? 0.75F : 0.6F, free ? 1.0F : 0.6F, free ? 1.0F : 0.5F);
            }
        }
        if (ControlBuild.placeBox != null) {
            boolean ok = ControlBuild.placeValid;
            LevelRenderer.renderLineBox(poseStack, lines, digBox(ControlBuild.placeBox, cam, 0.02),
                    ok ? 0.35F : 1.0F, ok ? 0.8F : 0.3F, ok ? 1.0F : 0.25F, 1.0F);
        }
        for (BlockPos pos : ControlDigMarks.vein) {
            LevelRenderer.renderLineBox(poseStack, lines, digBox(BoundingBox.fromCorners(pos, pos), cam, 0.008), 1.0F, 0.65F, 0.2F, 1.0F);
        }
        if (ControlDigMarks.dragging != null) {
            LevelRenderer.renderLineBox(poseStack, lines, digBox(ControlDigMarks.dragging, cam, 0.01), 1.0F, 0.35F, 0.3F, 1.0F);
        }
        if (ControlDigMarks.hovered != null) {
            LevelRenderer.renderLineBox(poseStack, lines,
                    digBox(BoundingBox.fromCorners(ControlDigMarks.hovered, ControlDigMarks.hovered), cam, 0.01), 1.0F, 0.35F, 0.3F, 1.0F);
        }
        buffers.endBatch(RenderType.lines());

        // The same marks again, faint and through terrain, so boxes that reach underground stay
        // readable; a dig box also shows each of its layers as a flat outline.
        VertexConsumer xray = buffers.getBuffer(XrayRenderTypes.LINES);
        if (ControlDigMarks.dragging != null) {
            BoundingBox box = ControlDigMarks.dragging;
            LevelRenderer.renderLineBox(poseStack, xray, digBox(box, cam, 0.01), 1.0F, 0.35F, 0.3F, 0.45F);
            if (box.getYSpan() > 1 && box.getYSpan() <= 64) {
                for (int y = box.minY() + 1; y <= box.maxY(); y++) {
                    AABB layer = new AABB(box.minX(), y, box.minZ(), box.maxX() + 1, y, box.maxZ() + 1).move(-cam.x, -cam.y, -cam.z);
                    LevelRenderer.renderLineBox(poseStack, xray, layer, 1.0F, 0.55F, 0.45F, 0.3F);
                }
            }
        }
        if (ControlDigMarks.hovered != null) {
            LevelRenderer.renderLineBox(poseStack, xray,
                    digBox(BoundingBox.fromCorners(ControlDigMarks.hovered, ControlDigMarks.hovered), cam, 0.01), 1.0F, 0.35F, 0.3F, 0.45F);
        }
        for (BlockPos pos : ControlDigMarks.vein) {
            LevelRenderer.renderLineBox(poseStack, xray, digBox(BoundingBox.fromCorners(pos, pos), cam, 0.008), 1.0F, 0.65F, 0.2F, 0.35F);
        }
        buffers.endBatch(XrayRenderTypes.LINES);
    }

    /**
     * Flat dashed ribbon from one point to another; the dashes march toward the destination.
     * Height is interpolated along the way.
     */
    private static void dashedLine(VertexConsumer vc, Matrix4f m, float x0, float y0, float z0,
                                   float x1, float y1, float z1, int color) {
        float dx = x1 - x0, dz = z1 - z0;
        float length = Mth.sqrt(dx * dx + dz * dz);
        if (length < 0.5F) {
            return;
        }
        float ux = dx / length, uz = dz / length;
        float px = -uz * WAYPOINT_WIDTH / 2.0F, pz = ux * WAYPOINT_WIDTH / 2.0F;
        float offset = (Util.getMillis() % 1000L) / 1000.0F * DASH_PERIOD;
        for (float s = offset - DASH_PERIOD; s < length; s += DASH_PERIOD) {
            float a = Math.max(s, 0.0F);
            float b = Math.min(s + DASH_LENGTH, length);
            if (b <= a) {
                continue;
            }
            float ya = Mth.lerp(a / length, y0, y1), yb = Mth.lerp(b / length, y0, y1);
            float ax = x0 + ux * a, az = z0 + uz * a;
            float bx = x0 + ux * b, bz = z0 + uz * b;
            vc.addVertex(m, ax - px, ya, az - pz).setColor(color);
            vc.addVertex(m, ax + px, ya, az + pz).setColor(color);
            vc.addVertex(m, bx + px, yb, bz + pz).setColor(color);
            vc.addVertex(m, bx - px, yb, bz - pz).setColor(color);
        }
    }

    private static AABB digBox(BoundingBox box, Vec3 cam, double grow) {
        return new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1)
                .move(-cam.x, -cam.y, -cam.z).inflate(grow);
    }

    /** Flat square outline lying on the ground, centered on (x, z). */
    private static void frame(VertexConsumer vc, Matrix4f m, float x, float y, float z, float half, int color) {
        float x0 = x - half, x1 = x + half, z0 = z - half, z1 = z + half;
        quad(vc, m, x0, z0, x1, z0 + LINE, y, color);
        quad(vc, m, x0, z1 - LINE, x1, z1, y, color);
        quad(vc, m, x0, z0 + LINE, x0 + LINE, z1 - LINE, y, color);
        quad(vc, m, x1 - LINE, z0 + LINE, x1, z1 - LINE, y, color);
    }

    private static void quad(VertexConsumer vc, Matrix4f m, float x0, float z0, float x1, float z1, float y, int color) {
        vc.addVertex(m, x0, y, z0).setColor(color);
        vc.addVertex(m, x0, y, z1).setColor(color);
        vc.addVertex(m, x1, y, z1).setColor(color);
        vc.addVertex(m, x1, y, z0).setColor(color);
    }
}
