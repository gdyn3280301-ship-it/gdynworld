package com.gaodynasty.gdynworld.internal.portal;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 门开在墙上、地上：门洞后面那几格对站在门正面的东西不算墙，不然身子还没过去就被挡住。
 * 门是单面的，从背面来的照旧撞墙。
 */
public final class Holes {
    /** 往后挖多深，够一个站着的人整个探进去。 */
    private static final double DEEP = 4;
    /** 客户端那边的门，由客户端自己填。 */
    public static Supplier<List<Door>> client = List::of;

    private Holes() {}

    private static List<Door> doors(Entity e) {
        return e.level() instanceof ServerLevel s ? Doors.some ? Doors.all(s) : List.of() : client.get();
    }

    private static Vec3 center(Entity e) {
        return e.position().add(0, Doors.height(e, e instanceof Player), 0);
    }

    /** 这个实体在这个范围里碰得到的门洞，没有是 null。 */
    public static @Nullable List<Door> of(@Nullable Entity e, AABB box) {
        if (e == null) return null;
        List<Door> all = doors(e), out = null;
        for (Door d : all) {
            if (d.to() == 0 || d.front(center(e)) < -0.1 + Math.min(0, e.getDeltaMovement().dot(d.normal())) * 1.5 || !d.bounds(DEEP, 0.5).intersects(box)) continue;
            if (out == null) out = new ArrayList<>(1);
            out.add(d);
        }
        return out;
    }

    /** 方块的碰撞去掉门洞里的那一块。门顺着格子就精确地挖，歪的、不是方的按整格算。 */
    public static VoxelShape carve(List<Door> holes, VoxelShape shape, BlockPos at) {
        for (Door d : holes) {
            if (shape.isEmpty()) return shape;
            if (d.rect() && d.straight()) {
                AABB hole = d.bounds(DEEP, 0).move(-at.getX(), -at.getY(), -at.getZ());
                if (hole.intersects(0, 0, 0, 1, 1, 1)) shape = Shapes.join(shape, Shapes.create(hole.intersect(new AABB(-1, -1, -1, 2, 2, 2))), BooleanOp.ONLY_FIRST);
            } else {
                Vec3 c = Vec3.atCenterOf(at);
                double f = d.front(c);
                if (f < 0.1 && f > -DEEP && d.within(c, 0.35)) shape = Shapes.empty();
            }
        }
        return shape;
    }

    /** 一个穿着门的物体（占着 {@code bounds}），这个实体在门背后，碰到的是藏起来的那半截。{@code center} 是它的正中间，分身给 null。 */
    public static boolean hides(Entity e, AABB bounds, @Nullable Vec3 center) {
        Vec3 at = null;
        for (Door d : doors(e)) {
            if (d.to() == 0 || !d.bounds(0.02, 0).intersects(bounds) || center != null && d.front(center) < 0) continue;
            if (at == null) at = e.getBoundingBox().getCenter();
            if (d.front(at) < 0 && d.within(at, 0.5)) return true;
        }
        return false;
    }

    /** 眼睛正凑在门口：门框里的墙不闷人，也不糊在眼前。 */
    public static boolean clear(Entity e) {
        Vec3 eye = e.getEyePosition();
        for (Door d : doors(e)) {
            double f = d.to() == 0 ? 9 : d.front(eye);
            if (f < 1 && f > -0.5 && d.within(eye, 0.4)) return true;
        }
        return false;
    }
}
