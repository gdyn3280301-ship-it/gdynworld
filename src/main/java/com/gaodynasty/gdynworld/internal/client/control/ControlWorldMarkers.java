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
 * 控制模式下的世界标记。选中 NPC 的脚下显示平面方框，通向目的地的路径以虚线标示，移动指令落点显示逐渐缩小的方框。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ControlWorldMarkers {
    private static final int SELECTION_COLOR = 0xE664D2FF;
    private static final int SELECTION_FILL = 0x2864D2FF;
    private static final int PING_COLOR = 0x0064FF8C; // 每个框架应用的α
    private static final float LINE = 0.07F;
    private static final float LIFT = 0.03F;
    private static final long PING_MILLIS = 600;
    /** 剩余方块的站点以一个盒子而不是每个方块来绘制。 */
    private static final int PER_BLOCK_OUTLINE_LIMIT = 512;
    private static final int WAYPOINT_COLOR = 0xB464FF8C;
    private static final int QUEUE_COLOR = 0x7864D2FF;

    /** 活动类型的路径点颜色，{@code alpha} 是 0～255 的透明度。 */
    static int colorOf(int activityOrdinal, int alpha) {
        var activity = com.gaodynasty.gdynworld.internal.npc.task.NpcActivity.byId((byte) activityOrdinal);
        int rgb = switch (activity) {
            case ATTACKING -> ATTACK_COLOR;
            case CLEARING -> CLEARING_COLOR;
            case DIGGING -> 0xFFFF8A3D;
            case BUILDING -> 0xFF4DA3FF;
            default -> WAYPOINT_COLOR;
        };
        return (alpha << 24) | (rgb & 0xFFFFFF);
    }
    private static final float WAYPOINT_WIDTH = 0.08F;
    private static final float DASH_LENGTH = 0.5F;
    private static final float DASH_PERIOD = 0.9F;

    private record Ping(Vec3 pos, long start, int color, com.gaodynasty.gdynworld.api.script.client.ClientInputs.MarkerShape shape) {}

    private static final List<Ping> pings = new ArrayList<>();

    private ControlWorldMarkers() {}

    static void ping(Vec3 pos) {
        add(pos, PING_COLOR);
    }

    /** 确认闪烁：样式按上一个命令带的修饰（客户端脚本登记的），没有就是这个颜色的方框。 */
    private static void add(Vec3 pos, int rgb) {
        var style = com.gaodynasty.gdynworld.api.script.client.ClientInputs.markerFor(ControlCommands.lastMods);
        int color = style != null && style.rgb() != 0 ? style.rgb() & 0xFFFFFF : rgb;
        pings.add(new Ping(pos, Util.getMillis(), color, style != null ? style.shape() : com.gaodynasty.gdynworld.api.script.client.ClientInputs.MarkerShape.SQUARE));
    }

    /** 一步路点的颜色和形状：带了登记过的修饰就按它的样式。 */
    private static int styled(java.util.Set<String> marks, int color) {
        var style = com.gaodynasty.gdynworld.api.script.client.ClientInputs.markerFor(marks);
        return style != null && style.rgb() != 0 ? (color & 0xFF000000) | (style.rgb() & 0xFFFFFF) : color;
    }

    private static com.gaodynasty.gdynworld.api.script.client.ClientInputs.MarkerShape shapeOf(java.util.Set<String> marks) {
        var style = com.gaodynasty.gdynworld.api.script.client.ClientInputs.markerFor(marks);
        return style != null ? style.shape() : com.gaodynasty.gdynworld.api.script.client.ClientInputs.MarkerShape.SQUARE;
    }


    /** 红色的指标是发出攻击指令的地方。 */
    static void attackPing(Vec3 pos) {
        add(pos, ATTACK_COLOR & 0x00FFFFFF);
    }

    private static final int ATTACK_COLOR = 0xD2FF453A;
    /** 清除移动( dig / bridgethrough):琥珀。 */
    private static final int CLEARING_COLOR = 0xD2FFB020;

    static void clearingPing(Vec3 pos) {
        add(pos, CLEARING_COLOR & 0x00FFFFFF);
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

        var others = new java.util.ArrayList<net.minecraft.world.entity.LivingEntity>(ControlSelection.players());
        others.addAll(ControlSelection.mobs());   // 玩家和原版生物：同样的方框
        for (var p : others) {
            float x = (float) (Mth.lerp(partialTick, p.xo, p.getX()) - cam.x);
            float y = (float) (Mth.lerp(partialTick, p.yo, p.getY()) - cam.y) + LIFT;
            float z = (float) (Mth.lerp(partialTick, p.zo, p.getZ()) - cam.z);
            float half = p.getBbWidth() / 2.0F + 0.3F;
            quad(vc, m, x - half + LINE, z - half + LINE, x + half - LINE, z + half - LINE, y, SELECTION_FILL);
            frame(vc, m, x, y, z, half, SELECTION_COLOR);
        }
        for (GdynNpc npc : ControlSelection.npcs()) {
            float x = (float) (Mth.lerp(partialTick, npc.xo, npc.getX()) - cam.x);
            float y = (float) (Mth.lerp(partialTick, npc.yo, npc.getY()) - cam.y) + LIFT;
            float z = (float) (Mth.lerp(partialTick, npc.zo, npc.getZ()) - cam.z);
            float half = npc.getBbWidth() / 2.0F + 0.3F;
            quad(vc, m, x - half + LINE, z - half + LINE, x + half - LINE, z + half - LINE, y, SELECTION_FILL);
            frame(vc, m, x, y, z, half, SELECTION_COLOR);

            BlockPos target = npc.taskTarget();
            List<GdynNpc.QueueStep> queued = npc.queueSteps();
            if (target != null || !queued.isEmpty()) {
                // 当前这一步：有位置就画到那；没有位置（待命、进食、无目标技能）就从 NPC 自己出发画后面的。
                float px = x, py = y, pz = z;
                if (target != null) {
                    float tx = (float) (target.getX() + 0.5 - cam.x);
                    float ty = (float) (footY(target) - cam.y) + LIFT;
                    float tz = (float) (target.getZ() + 0.5 - cam.z);
                    int wayColor = npc.taskColor() != 0 ? (0xD2 << 24) | (npc.taskColor() & 0xFFFFFF)
                            : colorOf(npc.activity().ordinal(), 0xD2);
                    var marks = npc.taskMarks();
                    wayColor = styled(marks, wayColor);
                    dashedLine(vc, m, x, y, z, tx, ty, tz, wayColor);
                    mark(vc, m, tx, ty, tz, 0.35F, wayColor, shapeOf(marks));
                    px = tx;
                    py = ty;
                    pz = tz;
                }
                // 排队的命令：路线的其余部分，每一步用它自己的颜色（淡一些）。
                for (GdynNpc.QueueStep step : queued) {
                    BlockPos next = step.pos();
                    if (next == null) {
                        continue; // 原地的一步：路线不动（编号牌叠在上一站，见 UnitTags）
                    }
                    int c = step.color();
                    int stepColor = (c & 0xFF000000) != 0 ? (0x8C << 24) | (c & 0xFFFFFF) : colorOf(c, 0x8C); // 带透明度的是 ARGB（可能是负数），否则是活动类型序号
                    stepColor = styled(step.marks(), stepColor);
                    float nx = (float) (next.getX() + 0.5 - cam.x);
                    float ny = (float) (footY(next) - cam.y) + LIFT;
                    float nz = (float) (next.getZ() + 0.5 - cam.z);
                    dashedLine(vc, m, px, py, pz, nx, ny, nz, stepColor);
                    mark(vc, m, nx, ny, nz, 0.3F, stepColor, shapeOf(step.marks()));
                    px = nx;
                    py = ny;
                    pz = nz;
                }
            }
        }

        // 瞄准有施法距离的技能：离光标最近的施法者脚下画一圈范围（技能的颜色）。
        GdynNpc caster = ControlTargeting.rangeCaster(ControlTargeting.cursorGround);
        if (caster != null) {
            float cx = (float) (Mth.lerp(partialTick, caster.xo, caster.getX()) - cam.x);
            float cy = (float) (Mth.lerp(partialTick, caster.yo, caster.getY()) - cam.y) + LIFT;
            float cz = (float) (Mth.lerp(partialTick, caster.zo, caster.getZ()) - cam.z);
            float r = (float) ControlTargeting.range;
            int segments = Mth.clamp((int) (r * 6), 24, 192);
            int ringColor = (0xC8 << 24) | (ControlTargeting.color & 0xFFFFFF);
            for (int i = 0; i < segments; i++) {
                double a0 = Math.PI * 2 * i / segments, a1 = Math.PI * 2 * (i + 1) / segments;
                dashedLine(vc, m, cx + (float) Math.cos(a0) * r, cy, cz + (float) Math.sin(a0) * r,
                        cx + (float) Math.cos(a1) * r, cy, cz + (float) Math.sin(a1) * r, ringColor);
            }
        }

        // 技能落点（选择树的 ReleaseMarkers）：每帧按选好的参数算，跟着单位走
        for (SelectionSession.Marker mk : SelectionSession.markers(partialTick)) {
            float mx = (float) (mk.pos().x - cam.x), my = (float) (mk.pos().y - cam.y) + LIFT, mz = (float) (mk.pos().z - cam.z);
            float r = mk.radius();
            int segments = Mth.clamp((int) (r * 8), 16, 128);
            for (int i = 0; i < segments; i++) {
                double a0 = Math.PI * 2 * i / segments, a1 = Math.PI * 2 * (i + 1) / segments;
                dashedLine(vc, m, mx + (float) Math.cos(a0) * r, my, mz + (float) Math.sin(a0) * r,
                        mx + (float) Math.cos(a1) * r, my, mz + (float) Math.sin(a1) * r, mk.color());
            }
            mark(vc, m, mx, my, mz, 0.25F, mk.color(), com.gaodynasty.gdynworld.api.script.client.ClientInputs.MarkerShape.CIRCLE);
        }

        long now = Util.getMillis();
        pings.removeIf(p -> now - p.start >= PING_MILLIS);
        for (Ping p : pings) {
            float t = (now - p.start) / (float) PING_MILLIS;
            float half = Mth.lerp(t, 0.9F, 0.25F);
            int alpha = (int) ((1.0F - t) * 230.0F);
            mark(vc, m, (float) (p.pos.x - cam.x), (float) (p.pos.y - cam.y) + LIFT, (float) (p.pos.z - cam.z),
                    half, (alpha << 24) | p.color, p.shape);
        }
        // 一个单元的攻击点击会击中：
        if (ControlAttack.hoveredTarget >= 0 && mc.level != null
                && mc.level.getEntity(ControlAttack.hoveredTarget) instanceof net.minecraft.world.entity.LivingEntity target) {
            float tx = (float) (Mth.lerp(partialTick, target.xo, target.getX()) - cam.x);
            float ty = (float) (Mth.lerp(partialTick, target.yo, target.getY()) - cam.y) + LIFT;
            float tz = (float) (Mth.lerp(partialTick, target.zo, target.getZ()) - cam.z);
            frame(vc, m, tx, ty, tz, target.getBbWidth() / 2.0F + 0.3F, ATTACK_COLOR);
        }

        buffers.endBatch(RenderType.debugQuads());

        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        // 工地（挖掘红框、快速建造的蓝框）由内置客户端脚本 core:BasicCommands 画。
        // 侧式建筑：右键点击的颜色的轮廓。刚刚排列的闪光。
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
        // 部分建筑：它们以选择颜色的轮廓。
        for (var v : ControlSelection.buildingViews()) {
            LevelRenderer.renderLineBox(poseStack, lines, digBox(v.bounds(), cam, 0.03), 0.39F, 0.82F, 1.0F, 1.0F);
        }
        // 快速建造预览。蓝色是将放置方块的格位，灰色是已占用而跳过的格位。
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
        buffers.endBatch(RenderType.lines());
    }

    /**
     * 平滑的丝带从一个点到另一个点。破折线向着目的地前进。高度沿途被内插。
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

    /** 平面方形轮廓坐落在地面上，以(x,z)为中心。 */
    private static void frame(VertexConsumer vc, Matrix4f m, float x, float y, float z, float half, int color) {
        float x0 = x - half, x1 = x + half, z0 = z - half, z1 = z + half;
        quad(vc, m, x0, z0, x1, z0 + LINE, y, color);
        quad(vc, m, x0, z1 - LINE, x1, z1, y, color);
        quad(vc, m, x0, z0 + LINE, x0 + LINE, z1 - LINE, y, color);
        quad(vc, m, x1 - LINE, z0 + LINE, x1, z1 - LINE, y, color);
    }

    /** 按形状画空心标记（方框、三角、菱形、圆）。 */
    private static void mark(VertexConsumer vc, Matrix4f m, float x, float y, float z, float half, int color, com.gaodynasty.gdynworld.api.script.client.ClientInputs.MarkerShape shape) {
        switch (shape) {
            case SQUARE -> frame(vc, m, x, y, z, half, color);
            case TRIANGLE -> {   // 尖朝前（北）的等边三角
                float r = half * 1.25F;
                polygon(vc, m, x, y, z, r, 3, (float) (-Math.PI / 2), color);
            }
            case DIAMOND -> polygon(vc, m, x, y, z, half * 1.3F, 4, 0.0F, color);
            case CIRCLE -> polygon(vc, m, x, y, z, half * 1.1F, 20, 0.0F, color);
        }
    }

    /** 正多边形的边（每条边是一条有宽度的带子）。 */
    private static void polygon(VertexConsumer vc, Matrix4f m, float x, float y, float z, float r, int sides, float start, int color) {
        for (int i = 0; i < sides; i++) {
            double a0 = start + Math.PI * 2 * i / sides, a1 = start + Math.PI * 2 * (i + 1) / sides;
            segment(vc, m, x + (float) Math.cos(a0) * r, z + (float) Math.sin(a0) * r,
                    x + (float) Math.cos(a1) * r, z + (float) Math.sin(a1) * r, y, color);
        }
    }

    /** 地面上一条宽 {@link #LINE} 的线段（向内偏，外缘就是顶点连线）。 */
    private static void segment(VertexConsumer vc, Matrix4f m, float x0, float z0, float x1, float z1, float y, int color) {
        float dx = x1 - x0, dz = z1 - z0;
        float len = (float) Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4F) {
            return;
        }
        float nx = -dz / len * LINE, nz = dx / len * LINE;   // 逆时针排的顶点：左法线朝里
        vc.addVertex(m, x0, y, z0).setColor(color);
        vc.addVertex(m, x0 + nx, y, z0 + nz).setColor(color);
        vc.addVertex(m, x1 + nx, y, z1 + nz).setColor(color);
        vc.addVertex(m, x1, y, z1).setColor(color);
    }

    private static void quad(VertexConsumer vc, Matrix4f m, float x0, float z0, float x1, float z1, float y, int color) {
        vc.addVertex(m, x0, y, z0).setColor(color);
        vc.addVertex(m, x0, y, z1).setColor(color);
        vc.addVertex(m, x1, y, z1).setColor(color);
        vc.addVertex(m, x1, y, z0).setColor(color);
    }

    /**
     * 目标格的实际踏面高度：目标点落在不完整方块（土径、半砖、耕地）上时，同步来的格子就是这个方块本身，标记要画在它的碰撞顶面上，
     * 不是格子底；整格方块上面的空气格没有碰撞，就用格子高度。
     */
    static double footY(BlockPos p) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        double top = level != null ? com.gaodynasty.gdynworld.api.script.Footing.top(level, p) : Double.NaN;
        return Double.isNaN(top) ? p.getY() : top;
    }
}
