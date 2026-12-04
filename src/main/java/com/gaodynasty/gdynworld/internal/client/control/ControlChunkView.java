package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.territory.ChunkMapPayloads;
import com.gaodynasty.gdynworld.internal.territory.Territory;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.ChunkPos;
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
 * 控制模式（N）的区块视图：镜头周围的区块平铺在地面上方，按实际阵营色填充。
 * 公共边只画一次：同一归属的内部边不画，两个归属的交界画横跨边线的渐变色带，野地之间是细虚线网格。
 * 点击区块选中，详情在区块窗口里。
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

        // 一层平面地图，漂在地面上方，不做深度测试，像战略地图；贴地画会被树、墙、坡切碎。
        if (Double.isNaN(planeY)) {
            planeY = ControlCamera.focus().y + 1.5;
        }
        float y = (float) (planeY - cam.y);
        VertexConsumer vc = buffers.getBuffer(XrayRenderTypes.QUADS);
        // 填充：每块一张半透明的阵营色表，野地不填
        for (int cx = center.x - RADIUS; cx <= center.x + RADIUS; cx++) {
            for (int cz = center.z - RADIUS; cz <= center.z + RADIUS; cz++) {
                if (!mc.level.getChunkSource().hasChunk(cx, cz)) {
                    continue; // 雾：没加载的不画
                }
                ChunkMapPayloads.Entry e = data.get(ChunkPos.asLong(cx, cz));
                Territory.Status s = e != null ? e.statusEnum() : Territory.Status.WILD;
                boolean isSelected = selected != null && selected.x == cx && selected.z == cz;
                float x0 = (float) ((cx << 4) - cam.x), z0 = (float) ((cz << 4) - cam.z);
                int fillAlpha = isSelected ? 0x40 : s == Territory.Status.WILD ? 0 : s == Territory.Status.MINE ? 0x30 : 0x24;
                if (fillAlpha > 0) {
                    quad(vc, m, x0, z0, x0 + 16, z0 + 16, y, (fillAlpha << 24) | (isSelected ? 0xFFFFFF : rgbOf(e)));
                }
            }
        }
        // 边：每块只管自己的北边和西边，范围多走一格补上最南、最东的边，这样每条公共边只画一次
        for (int cx = center.x - RADIUS; cx <= center.x + RADIUS + 1; cx++) {
            for (int cz = center.z - RADIUS; cz <= center.z + RADIUS + 1; cz++) {
                float x0 = (float) ((cx << 4) - cam.x), z0 = (float) ((cz << 4) - cam.z);
                boolean here = inView(mc, center, cx, cz);
                ChunkMapPayloads.Entry e = here ? data.get(ChunkPos.asLong(cx, cz)) : null;
                if (cx <= center.x + RADIUS) {   // 北边：和 (cx, cz-1) 之间
                    boolean there = inView(mc, center, cx, cz - 1);
                    if (here || there) {
                        edge(vc, m, y, x0, z0, true, here, e, there, there ? data.get(ChunkPos.asLong(cx, cz - 1)) : null);
                    }
                }
                if (cz <= center.z + RADIUS) {   // 西边：和 (cx-1, cz) 之间
                    boolean there = inView(mc, center, cx - 1, cz);
                    if (here || there) {
                        edge(vc, m, y, x0, z0, false, here, e, there, there ? data.get(ChunkPos.asLong(cx - 1, cz)) : null);
                    }
                }
            }
        }
        // 选中的块：白框画在最上面
        if (selected != null) {
            float x0 = (float) ((selected.x << 4) - cam.x), z0 = (float) ((selected.z << 4) - cam.z), w = 0.6F;
            int white = 0xE0FFFFFF;
            quad(vc, m, x0, z0, x0 + 16, z0 + w, y, white);
            quad(vc, m, x0, z0 + 16 - w, x0 + 16, z0 + 16, y, white);
            quad(vc, m, x0, z0, x0 + w, z0 + 16, y, white);
            quad(vc, m, x0 + 16 - w, z0, x0 + 16, z0 + 16, y, white);
        }
        buffers.endBatch(XrayRenderTypes.QUADS);
    }

    /** 地图层的高度：慢慢跟着镜头看着的地面，免得每个小坡都跳。 */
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

    private static boolean inView(Minecraft mc, ChunkPos center, int cx, int cz) {
        return Math.abs(cx - center.x) <= RADIUS && Math.abs(cz - center.z) <= RADIUS
                && mc.level.getChunkSource().hasChunk(cx, cz);
    }

    /** 一块的显示色：同步来的阵营色，没有就按状态。 */
    private static int rgbOf(@Nullable ChunkMapPayloads.Entry e) {
        Territory.Status s = e != null ? e.statusEnum() : Territory.Status.WILD;
        return e != null && e.color() >= 0 ? e.color() : color(s);
    }

    /** 归属键：同键的相邻块之间不画边。野地是 -1，没加载是 MIN_VALUE。 */
    private static long ownerKey(boolean loaded, @Nullable ChunkMapPayloads.Entry e) {
        if (!loaded) {
            return Long.MIN_VALUE;
        }
        Territory.Status s = e != null ? e.statusEnum() : Territory.Status.WILD;
        return s == Territory.Status.WILD ? -1L : ((long) s.ordinal() << 32) | (rgbOf(e) & 0xFFFFFFFFL);
    }

    private static boolean owned(long key) {
        return key != -1L && key != Long.MIN_VALUE;
    }

    /**
     * 一条公共边。{@code north}：边在 (x0, z0)–(x0+16, z0)，「这边」在南；否则边在 (x0, z0)–(x0, z0+16)，「这边」在东。
     */
    private static void edge(VertexConsumer vc, Matrix4f m, float y, float x0, float z0, boolean north,
                             boolean here, @Nullable ChunkMapPayloads.Entry a, boolean there, @Nullable ChunkMapPayloads.Entry b) {
        long ka = ownerKey(here, a), kb = ownerKey(there, b);
        if (ka == kb && owned(ka)) {
            return;   // 同一归属的内部边
        }
        if (!owned(ka) && !owned(kb)) {
            if (here && there) {   // 野地之间：细虚线网格，跨边线居中
                int grid = 0x55000000 | color(Territory.Status.WILD);
                float w = 0.08F;
                for (int i = 0; i < 16; i += 4) {
                    if (north) {
                        quad(vc, m, x0 + i, z0 - w, x0 + i + 2, z0 + w, y, grid);
                    } else {
                        quad(vc, m, x0 - w, z0 + i, x0 + w, z0 + i + 2, y, grid);
                    }
                }
            }
            return;
        }
        // 有主的一侧宽、不透明；野地 / 没加载的一侧窄，用对面的颜色渐隐
        float wa = owned(ka) ? 0.7F : 0.25F, wb = owned(kb) ? 0.7F : 0.25F;
        int ca = owned(ka) ? 0xD0000000 | rgbOf(a) : rgbOf(b) & 0xFFFFFF;
        int cb = owned(kb) ? 0xD0000000 | rgbOf(b) : rgbOf(a) & 0xFFFFFF;
        int mid = blend(ca, cb);
        if (north) {   // 那边（北）z 小，这边（南）z 大
            gradient(vc, m, y, x0, z0 - wb, x0 + 16, z0, cb, mid, true);
            gradient(vc, m, y, x0, z0, x0 + 16, z0 + wa, mid, ca, true);
        } else {       // 那边（西）x 小，这边（东）x 大
            gradient(vc, m, y, x0 - wb, z0, x0, z0 + 16, cb, mid, false);
            gradient(vc, m, y, x0, z0, x0 + wa, z0 + 16, mid, ca, false);
        }
    }

    private static int blend(int a, int b) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            out |= ((ca + cb) / 2) << shift;
        }
        return out;
    }

    /** 渐变的一块：{@code alongZ} 时颜色从 z0 变到 z1，否则从 x0 变到 x1。 */
    private static void gradient(VertexConsumer vc, Matrix4f m, float y, float x0, float z0, float x1, float z1,
                                 int from, int to, boolean alongZ) {
        if (alongZ) {
            vc.addVertex(m, x0, y, z0).setColor(from);
            vc.addVertex(m, x0, y, z1).setColor(to);
            vc.addVertex(m, x1, y, z1).setColor(to);
            vc.addVertex(m, x1, y, z0).setColor(from);
        } else {
            vc.addVertex(m, x0, y, z0).setColor(from);
            vc.addVertex(m, x0, y, z1).setColor(from);
            vc.addVertex(m, x1, y, z1).setColor(to);
            vc.addVertex(m, x1, y, z0).setColor(to);
        }
    }

    private static void quad(VertexConsumer vc, Matrix4f m, float x0, float z0, float x1, float z1, float y, int argb) {
        vc.addVertex(m, x0, y, z0).setColor(argb);
        vc.addVertex(m, x0, y, z1).setColor(argb);
        vc.addVertex(m, x1, y, z1).setColor(argb);
        vc.addVertex(m, x1, y, z0).setColor(argb);
    }
}
