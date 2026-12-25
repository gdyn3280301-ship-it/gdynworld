package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.internal.portal.Fold;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** 隐藏世界里归某个物体的一片：船上的方块，或者一个模型零件（{@link PartCell}）。{@link FarZone} 靠它在真世界和船的格子之间换算。 */
public interface Ship {
    /** 方块真正所在的隐藏世界。 */
    Level space();

    /** 第 (0,0,0) 格在隐藏世界的位置。 */
    BlockPos base();

    /** 格子坐标在真世界里的位置和朝向。 */
    Pose pose();

    /** 所在物体的中心和半径，粗筛用。 */
    Vec3 middle();

    double radius();

    /** 所在物体的网络编号。 */
    int owner();

    /** 受力弯成什么样，没弯是 null。真世界和格子之间的换算都算上它。 */
    default @org.jetbrains.annotations.Nullable Bender bender() {
        return null;
    }

    /** 有一半在传送门那边是怎么过去的，没有是 null。{@link #pose} 是还没过门的样子。 */
    default @org.jetbrains.annotations.Nullable Fold fold() {
        return null;
    }

    /** 隐藏世界里的一点真正在哪：从传送门露出去的那截算在那边。往外送声音、掉落物都用它。 */
    default Vec3 shown(Vec3 at) {
        Fold f = fold();
        Vec3 r = real(at);
        return f == null ? r : f.shown(r);
    }

    /** {@code at} 处的方向真正朝哪。 */
    default Vec3 turned(Vec3 at, Vec3 direction) {
        Fold f = fold();
        Vec3 d = turn(direction);
        return f == null ? d : f.turned(real(at), d);
    }

    /** {@link #shown} 反过来，还没换到格子里。 */
    default Vec3 seen(Vec3 real) {
        Fold f = fold();
        return f == null ? real : f.seen(real, middle());
    }

    /** 现在碰得到、点得到。 */
    boolean there();

    default Vec3 real(Vec3 at) {
        BlockPos b = base();
        Vec3 p = at.subtract(b.getX(), b.getY(), b.getZ());
        Bender bend = bender();
        return pose().world(bend == null ? p : p.add(bend.at(p)));
    }

    default Vec3 inside(Vec3 real) {
        BlockPos b = base();
        Vec3 p = pose().local(real);
        Bender bend = bender();
        return (bend == null ? p : bend.back(p)).add(b.getX(), b.getY(), b.getZ());
    }

    /** 真世界的实体在隐藏世界里占的地方：中心换算过去，大小不变，不跟着船歪。正在船上动手的那个已经在这边了。 */
    default net.minecraft.world.phys.AABB box(net.minecraft.world.entity.Entity e) {
        var b = e.getBoundingBox();
        return FarZone.far(b.minX, b.minZ) ? b : net.minecraft.world.phys.AABB.ofSize(inside(seen(b.getCenter())), b.getXsize(), b.getYsize(), b.getZsize());
    }

    /** 量够不够得着：这一格离 {@code real} 最近的点（真世界坐标）。 */
    default Vec3 nearest(BlockPos cell, Vec3 real) {
        Vec3 p = inside(real);
        return real(new Vec3(Math.clamp(p.x, cell.getX(), cell.getX() + 1.0), Math.clamp(p.y, cell.getY(), cell.getY() + 1.0), Math.clamp(p.z, cell.getZ(), cell.getZ() + 1.0)));
    }

    /** 这一点（真世界坐标）跟着物体动得多快，格/秒。 */
    default Vec3 velocityAt(Vec3 real) {
        return Vec3.ZERO;
    }

    default Vec3 turn(Vec3 direction) {
        return pose().rotate(direction);
    }

    /** 射线碰到哪一格、离起点多远；没碰到是 null。弯了的船把射线反着掰弯，一小段一小段走原版的。 */
    default @org.jetbrains.annotations.Nullable Trace trace(Vec3 from, Vec3 way, double length, java.util.function.BiFunction<Vec3, Vec3, net.minecraft.world.phys.BlockHitResult> clip) {
        Bender bend = bender();
        if (bend == null) {
            Vec3 a = inside(from);
            return hit(clip.apply(a, inside(from.add(way.scale(length)))), a, 0, 1);
        }
        BlockPos b = base();
        Pose pose = pose();
        Vec3 o = pose.local(from).add(b.getX(), b.getY(), b.getZ()), d = pose.local(pose.position().add(way)), c = middle().subtract(from);
        // 只有靠近船的那一截会弯
        double along = c.dot(way), r = radius() + 1, near = Math.clamp(along - r, 0, length), far = Math.clamp(along + r, 0, length);
        double start = 0;
        Vec3 a = o, shift = Vec3.ZERO;
        for (double t = near; ; t = Math.min(far, t + 0.5)) {
            Vec3 p = o.add(d.scale(t)), local = p.subtract(b.getX(), b.getY(), b.getZ()), s = bend.back(local).subtract(local);
            boolean end = t >= far;
            if (s.distanceToSqr(shift) > 1e-6 || end) {   // 挪得一样的几段并成一段
                double was = Math.max(start, t - 0.5);
                Vec3 q = o.add(d.scale(was)).add(shift);
                if (was > start) {
                    Trace h = hit(clip.apply(a, q), a, start, (was - start) / Math.max(1e-9, q.distanceTo(a)));
                    if (h != null) return h;
                    a = q;
                    start = was;
                }
                q = p.add(s);
                if (t > start) {
                    Trace h = hit(clip.apply(a, q), a, start, (t - start) / Math.max(1e-9, q.distanceTo(a)));
                    if (h != null) return h;
                }
                a = q;
                start = t;
                shift = s;
            }
            if (end) break;
        }
        return null;
    }

    private @org.jetbrains.annotations.Nullable Trace hit(net.minecraft.world.phys.BlockHitResult h, Vec3 a, double start, double scale) {
        if (h.getType() == net.minecraft.world.phys.HitResult.Type.MISS || HullBlock.is(space().getBlockState(h.getBlockPos()))) return null;
        return new Trace(h, start + h.getLocation().distanceTo(a) * scale);
    }

    record Trace(net.minecraft.world.phys.BlockHitResult hit, double distance) {}
}
