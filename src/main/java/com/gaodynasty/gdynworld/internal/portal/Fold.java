package com.gaodynasty.gdynworld.internal.portal;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 一半在传送门那边的物体：姿态记的是还没过门的样子，门面后面那截其实在 {@code way.out} 跟前。
 * 射线、放方块、声音、掉落物都从这里问「这一点真正在哪」。
 *
 * @param way 从物体这边到那边
 * @param back 反过来
 */
public record Fold(Way way, Way back) {
    public Fold(Door in, Door out) {
        this(new Way(in, out), new Way(out, in));
    }

    public Door in() { return way.in; }

    /** 射线在门面前（或者后）的是哪一段，全不在是 null。 */
    public double @Nullable [] span(Vec3 from, Vec3 way, double length, boolean ahead) {
        double at = in().front(from), step = way.dot(in().normal());
        if (!ahead) {
            at = -at;
            step = -step;
        }
        double a = 0, b = length;
        if (step > 1e-12) a = Math.max(a, -at / step);
        else if (step < -1e-12) b = Math.min(b, -at / step);
        else if (at < 0) return null;
        return a < b ? new double[]{a, b} : null;
    }

    /** 物体坐标系算出来的一点，真正在哪：过了门面的换到那边。 */
    public Vec3 shown(Vec3 body) {
        return in().front(body) >= 0 ? body : way.rigid(body);
    }

    /** {@code at} 处的方向，真正朝哪。 */
    public Vec3 turned(Vec3 at, Vec3 direction) {
        return in().front(at) >= 0 ? direction : way.rotate(direction);
    }

    /** {@link #shown} 反过来：世界里的一点对应物体身边的哪一点。两边都说得通时取离物体近的。 */
    public Vec3 seen(Vec3 real, Vec3 middle) {
        Vec3 there = back.rigid(real);
        if (in().front(there) > 0) return real;
        return in().front(real) >= 0 && real.distanceToSqr(middle) <= there.distanceToSqr(middle) ? real : there;
    }

    /** 世界里摆着的一个东西，换到物体的坐标里去比；{@code there} 说的是跟露出来的那截比。对不上是 null。 */
    public Colliders.@Nullable Pose near(Colliders.Pose at, boolean there) {
        if (!there) return in().front(at.position()) >= 0 ? at : null;
        var p = back.rigid(at);
        return in().front(p.position()) < 0 ? p : null;
    }
}
