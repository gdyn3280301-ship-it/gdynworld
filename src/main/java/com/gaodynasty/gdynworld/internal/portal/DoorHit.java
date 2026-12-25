package com.gaodynasty.gdynworld.internal.portal;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** 隔着传送门点中的：落点、方块坐标都是门那边真正的，另外记着射线是怎么过去的。 */
public final class DoorHit extends BlockHitResult {
    public record Leg(Vec3 from, Vec3 to) {}

    private final boolean miss;
    /** 依次穿过哪几扇门；负数是「物体有一半从这扇门过来了」，要反着走回去才到物体那边。 */
    public final int[] path;
    /** 射线一段一段的，每段是自己那边的坐标。 */
    public final List<Leg> legs;
    /** 点中的是物体从门里露出来的那截。 */
    public final @Nullable Fold fold;
    /** 落点在物体自己那边的坐标，换算到船的格子里用。 */
    public final Vec3 own;

    private DoorHit(boolean miss, Vec3 at, Direction face, BlockPos cell, boolean inside, int[] path, List<Leg> legs, @Nullable Fold fold, Vec3 own) {
        super(at, face, cell, inside);
        this.miss = miss;
        this.path = path;
        this.legs = legs;
        this.fold = fold;
        this.own = own;
    }

    /** 点中了从门里露出来的那截。 */
    public static DoorHit folded(Vec3 from, Vec3 at, Direction face, BlockPos cell, boolean inside, Fold fold) {
        return new DoorHit(false, at, face, cell, inside, new int[]{-fold.in().id()}, List.of(new Leg(from, at)), fold, fold.back().rigid(at));
    }

    /** 从 {@code from} 走到门上的 {@code at}，过去以后是 {@code then}，那一段从 {@code start} 开始。 */
    static DoorHit through(Vec3 from, Vec3 at, int door, Vec3 start, BlockHitResult then) {
        var legs = new ArrayList<Leg>();
        legs.add(new Leg(from, at));
        int[] path = {door};
        boolean miss = then.getType() == Type.MISS;
        if (!(then instanceof DoorHit d)) {
            legs.add(new Leg(start, then.getLocation()));
            return new DoorHit(miss, then.getLocation(), then.getDirection(), then.getBlockPos(), then.isInside(), path, legs, null, then.getLocation());
        }
        legs.addAll(d.legs);
        path = new int[d.path.length + 1];
        path[0] = door;
        System.arraycopy(d.path, 0, path, 1, d.path.length);
        return new DoorHit(miss, d.getLocation(), d.getDirection(), d.getBlockPos(), d.isInside(), path, legs, d.fold, d.own);
    }

    @Override public Type getType() {
        return miss ? Type.MISS : Type.BLOCK;
    }
}
