package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.internal.physics.backend.PartDig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 模型零件的一个盒子在隐藏世界里占的那一格，两端各有一种实现。整个盒子不管多大多歪都对应一整格，
 * 所以原版眼里它就是一个普通方块：准星、挖掘、裂纹、中键、射线都照常。
 */
public abstract class PartCell implements Ship {
    /** 所有零件共用这块地，隔一格放一个。 */
    static final int LAND = 1023;
    /** 客户端先放一遍、服务端还没开出来的那一片，两端都不拿它放别的。 */
    public static final int DRAFT = 1022;
    private static final int SIDE = 64;

    private final BlockPos at;

    protected PartCell(LevelHeightAccessor level, int index) {
        at = at(level, index);
    }

    public static BlockPos at(LevelHeightAccessor level, int i) {
        return SpaceChunks.base(level, LAND).offset(i % SIDE * 2, i / (SIDE * SIDE) * 2, i / SIDE % SIDE * 2);
    }

    /** 在零件共用的那块地里。 */
    public static boolean here(BlockPos p) {
        return SpaceChunks.land(p) == LAND;
    }

    /** 不是零件的那一格返回 -1。 */
    public static int index(LevelHeightAccessor level, BlockPos p) {
        if (!here(p)) return -1;
        BlockPos d = p.subtract(SpaceChunks.base(level, LAND));
        if (((d.getX() | d.getY() | d.getZ()) & 1) != 0 || d.getX() < 0 || d.getY() < 0 || d.getZ() < 0 || d.getX() >= SIDE * 2 || d.getZ() >= SIDE * 2) return -1;
        return d.getX() / 2 + d.getZ() / 2 * SIDE + d.getY() / 2 * SIDE * SIDE;
    }

    protected abstract Pose body();

    public abstract Colliders.Box box();

    /** 挖不动的是 null。 */
    public abstract @Nullable PartDig dig();

    /** 点了要告诉脚本。 */
    public abstract boolean feels();

    /** 贴的是哪种方块的外观，模型是 null。 */
    protected abstract @Nullable BlockState look();

    /** 看着、听着像什么做的；说不上来（模型）是 null，按铁的算。 */
    public final @Nullable BlockState made() {
        return dig() != null ? dig().like() : look();
    }

    /** 射线打在盒子的哪一面。 */
    public final Direction face(Vec3 normal) {
        Vec3 n = box().local().local(box().local().position().add(body().local(body().position().add(normal))));
        return Direction.getNearest(n.x, n.y, n.z);
    }

    @Override public BlockPos base() {
        return at;
    }

    @Override public Pose pose() {
        return body().then(box().local());
    }

    @Override public Vec3 middle() {
        return pose().position();
    }

    @Override public double radius() {
        return box().size().length() / 2;
    }

    // 一格拉伸成整个盒子
    @Override public Vec3 real(Vec3 p) {
        Vec3 s = box().size();
        return pose().world(new Vec3((p.x - at.getX() - 0.5) * s.x, (p.y - at.getY() - 0.5) * s.y, (p.z - at.getZ() - 0.5) * s.z));
    }

    @Override public Vec3 inside(Vec3 real) {
        Vec3 s = box().size(), q = pose().local(real);
        return new Vec3(at.getX() + Math.clamp(q.x / s.x + 0.5, 0, 1), at.getY() + Math.clamp(q.y / s.y + 0.5, 0, 1), at.getZ() + Math.clamp(q.z / s.z + 0.5, 0, 1));
    }

    @Override public Vec3 nearest(BlockPos cell, Vec3 real) {
        var transform=pose();
        return transform.world(box().nearestLocal(transform.local(real)));
    }
}
