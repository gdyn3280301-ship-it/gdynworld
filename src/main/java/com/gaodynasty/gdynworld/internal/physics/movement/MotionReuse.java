package com.gaodynasty.gdynworld.internal.physics.movement;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Per-NPC, immutable geometry only. Never cache terrain, collisions or an entity query result. */
public final class MotionReuse {
    private AABB source, sweep, feet, deflateSource, inset, eyes;
    private double dx, dy, dz, margin, ex, ey, ez, width, height, depth;
    private Vec3 horizontal;

    public AABB sweep(AABB box, Vec3 v) {
        if (source == box && dx == v.x && dy == v.y && dz == v.z) return sweep;
        sweep = box.expandTowards(v);
        source = box;
        dx = v.x;
        dy = v.y;
        dz = v.z;
        return sweep;
    }

    public AABB support(double x, double y, double z, double x1, double y1, double z1) {
        if (feet == null || feet.minX != x || feet.minY != y || feet.minZ != z
                || feet.maxX != x1 || feet.maxY != y1 || feet.maxZ != z1)
            feet = new AABB(x, y, z, x1, y1, z1);
        return feet;
    }

    public AABB inset(AABB box, double amount) {
        if (deflateSource == box && margin == amount) return inset;
        inset = box.deflate(amount);
        deflateSource = box;
        margin = amount;
        return inset;
    }

    public AABB eyes(Vec3 p, double w, double h, double d) {
        if (eyes != null && ex == p.x && ey == p.y && ez == p.z && width == w && height == h && depth == d)
            return eyes;
        eyes = AABB.ofSize(p, w, h, d);
        ex = p.x;
        ey = p.y;
        ez = p.z;
        width = w;
        height = h;
        depth = d;
        return eyes;
    }

    public Vec3 horizontal(Vec3 v) {
        if (horizontal == null || !same(horizontal.x, v.x) || !same(horizontal.z, v.z))
            horizontal = new Vec3(v.x, 0, v.z);
        return horizontal;
    }

    public static boolean same(double a, double b) {
        return Double.doubleToRawLongBits(a) == Double.doubleToRawLongBits(b);
    }
}
