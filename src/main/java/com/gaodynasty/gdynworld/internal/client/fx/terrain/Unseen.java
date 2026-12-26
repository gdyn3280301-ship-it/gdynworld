package com.gaodynasty.gdynworld.internal.client.fx.terrain;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** 整个被实心方块挡住的生物和物品不画。从镜头往它的九个点各走一条线，一条通就算看得见；看得见的隔 0.15 秒再查，挡住的隔 0.04 秒。 */
public final class Unseen {
    private static final Int2LongOpenHashMap NEXT = new Int2LongOpenHashMap();
    private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap BLOCKS = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
    private static int blockBudget;
    private static Vec3 blockEye;
    private static final BlockPos.MutableBlockPos AT = new BlockPos.MutableBlockPos();
    private static final long SEEN = 150_000_000, HIDDEN = 40_000_000;
    private static ClientLevel where;
    private static int hidden, skipped;

    private Unseen() {}

    /** 上一刻里少画了多少次。 */
    public static int skipped() { return skipped; }

    public static void changed(net.minecraft.world.level.Level level, BlockPos pos) {
        if (level == where && Minecraft.getInstance().isSameThread()) { OcclusionQueue.changed(pos); DepthHierarchy.invalidate(); }
    }

    public static void tick() {
        var level = Minecraft.getInstance().level;
        ensureLevel(level);
        OcclusionQueue.tick(level, level != null && GdynClientConfig.cullHidden() && GdynClientConfig.asyncOcclusion());
        blockBudget = 48;
        if (BLOCKS.size() > 8192) BLOCKS.clear();
        skipped = hidden;
        hidden = 0;
        if (NEXT.size() > 4096) NEXT.clear();
    }

    public static boolean hides(Entity e, Vec3 eye) {
        if (!GdynClientConfig.cullHidden() || !RenderMode.custom() || ControlCamera.isActive()) return false;
        if (e.noCulling || e instanceof Display || e instanceof net.minecraft.world.entity.player.Player || e.isCurrentlyGlowing() || e.hasCustomName() && e.isCustomNameVisible()
                || e.isMultipartEntity() || e.isVehicle() || e instanceof Leashable l && l.isLeashed() || e instanceof net.minecraft.world.entity.monster.Guardian) return false;
        return blocked(e.getId(), e.getBoundingBoxForCulling(), eye);
    }

    /** 物理物体：{@code key} 用负数，和实体的编号错开。从门里往外看的那几遍不查。 */
    public static boolean hides(int key, AABB box, Vec3 eye) {
        if (!GdynClientConfig.cullHidden() || !RenderMode.custom() || ControlCamera.isActive() || com.gaodynasty.gdynworld.internal.client.fx.WorldView.drawing()) return false;
        return blocked(key, box, eye);
    }

    private static void ensureLevel(ClientLevel level) {
        if (level != where) {
            DepthHierarchy.invalidate();
            OcclusionQueue.clear();
            where = level;
            NEXT.clear();
            BLOCKS.clear();
            blockEye = null;
        }
    }

    /** 只查有界的原版装饰，保留自定义渲染器、近景和特殊视角。预算耗尽时照常画。 */
    public static boolean hidesBlock(net.minecraft.world.level.block.entity.BlockEntity block, Vec3 eye) {
        if (!GdynClientConfig.cullHidden() || !RenderMode.custom() || ControlCamera.isActive()
                || com.gaodynasty.gdynworld.internal.client.fx.WorldView.drawing()
                || com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.active()) return false;
        var mc = Minecraft.getInstance();
        if (mc.level == null || block.getLevel() != mc.level) return false;
        BlockPos pos = block.getBlockPos();
        if (pos.distToCenterSqr(eye) < 64) return false;
        var renderer = mc.getBlockEntityRenderDispatcher().getRenderer(block);
        if (renderer == null) return false;
        Class<?> type = renderer.getClass();
        if (type != net.minecraft.client.renderer.blockentity.ChestRenderer.class
                && type != net.minecraft.client.renderer.blockentity.SignRenderer.class
                && type != net.minecraft.client.renderer.blockentity.BannerRenderer.class
                && type != net.minecraft.client.renderer.blockentity.ShulkerBoxRenderer.class
                && type != net.minecraft.client.renderer.blockentity.DecoratedPotRenderer.class) return false;
        ensureLevel(mc.level);
        if (blockEye == null || eye.distanceToSqr(blockEye) > 1) {
            BLOCKS.clear();
            blockEye = eye;
        }
        double margin = type == net.minecraft.client.renderer.blockentity.ChestRenderer.class ? 1.05 : 0.55;
        if (DepthHierarchy.available() && DepthHierarchy.hidden(eye, new AABB(pos).inflate(margin))) { hidden++; return true; }
        if (GdynClientConfig.asyncOcclusion()) {
            boolean hide = OcclusionQueue.hidden(true, pos.asLong(), eye, new AABB(pos).inflate(margin));
            if (hide) hidden++;
            return hide;
        }
        long key = pos.asLong(), now = System.nanoTime(), last = BLOCKS.get(key);
        if (last == 0 || now - last >= 0) {
            if (blockBudget <= 0) return false;
            blockBudget--;
            boolean hide = behind(mc.level, eye, new AABB(pos).inflate(margin));
            last = ((now + (hide ? HIDDEN : SEEN)) & ~1L) | (hide ? 1 : 0);
            BLOCKS.put(key, last);
        }
        if ((last & 1) == 0) return false;
        hidden++;
        return true;
    }

    private static boolean blocked(int key, AABB box, Vec3 eye) {
        var level = Minecraft.getInstance().level;
        ensureLevel(level);
        if (DepthHierarchy.available() && DepthHierarchy.hidden(eye, box.inflate(.4))) { hidden++; return true; }
        if (GdynClientConfig.asyncOcclusion()) {
            boolean hide = OcclusionQueue.hidden(false, key, eye, box.inflate(0.4));
            if (hide) hidden++;
            return hide;
        }
        long now = System.nanoTime(), last = NEXT.get(key);
        boolean was = (last & 1) != 0;
        if (last == 0 || now - last >= 0) {
            was = behind(level, eye, box.inflate(0.4));
            // 错开一点，免得一群同时查
            NEXT.put(key, now + (was ? HIDDEN : SEEN + (key & 15) * 4_000_000L) & ~1L | (was ? 1 : 0));
        }
        if (was) hidden++;
        return was;
    }

    interface Mask { boolean solid(int x, int y, int z); }

    static boolean behind(ClientLevel level, Vec3 eye, AABB box) {
        return behind((x, y, z) -> solid(level, x, y, z), eye, box);
    }

    static boolean behind(Mask level, Vec3 eye, AABB box) {
        if (box.getSize() > 8 || box.contains(eye) || level.solid((int) Math.floor(eye.x), (int) Math.floor(eye.y), (int) Math.floor(eye.z))) return false;
        if (open(level, eye, (box.minX + box.maxX) / 2, (box.minY + box.maxY) / 2, (box.minZ + box.maxZ) / 2)) return false;
        for (int i = 0; i < 8; i++) if (open(level, eye, (i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY, (i & 4) == 0 ? box.minZ : box.maxZ)) return false;
        return true;
    }

    private static boolean solid(ClientLevel level, int x, int y, int z) {
        AT.set(x, y, z);
        return level.getBlockState(AT).isSolidRender(level, AT);
    }

    /** 一格一格走到那一点，终点那格不算挡。 */
    private static boolean open(Mask level, Vec3 from, double tx, double ty, double tz) {
        int x = (int) Math.floor(from.x), y = (int) Math.floor(from.y), z = (int) Math.floor(from.z);
        int ex = (int) Math.floor(tx), ey = (int) Math.floor(ty), ez = (int) Math.floor(tz);
        double dx = tx - from.x, dy = ty - from.y, dz = tz - from.z;
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        double ax = dx == 0 ? 9 : Math.abs(1 / dx), ay = dy == 0 ? 9 : Math.abs(1 / dy), az = dz == 0 ? 9 : Math.abs(1 / dz);
        double nx = dx == 0 ? 9 : (dx > 0 ? x + 1 - from.x : from.x - x) * ax, ny = dy == 0 ? 9 : (dy > 0 ? y + 1 - from.y : from.y - y) * ay, nz = dz == 0 ? 9 : (dz > 0 ? z + 1 - from.z : from.z - z) * az;
        for (int i = 0; i < 400; i++) {
            if (nx < ny && nx < nz) {
                if (nx > 1) return true;
                x += sx;
                nx += ax;
            } else if (ny < nz) {
                if (ny > 1) return true;
                y += sy;
                ny += ay;
            } else {
                if (nz > 1) return true;
                z += sz;
                nz += az;
            }
            if (x == ex && y == ey && z == ez) return true;
            if (level.solid(x, y, z)) return false;
        }
        return true;
    }
}
