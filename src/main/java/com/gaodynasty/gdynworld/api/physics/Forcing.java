package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.world.phys.Vec3;

/**
 * 核心算好、还没加上去的一份力，订阅的脚本可以改：{@link Bodies#AIR_FORCE}、{@link Bodies#WATER_FORCE}。
 * 改小了，结构里传的力也跟着小。每个物体每刻一次，别留着这个对象。
 */
public final class Forcing {
    private final RigidBody body;
    private final double[] v;

    public Forcing(RigidBody body, double[] v) {
        this.body = body;
        this.v = v;
    }

    public RigidBody body() {
        return body;
    }

    /** 合力，世界方向。 */
    public Vec3 force() {
        return new Vec3(v[0], v[1], v[2]);
    }

    /** 绕质心的力矩，世界方向。 */
    public Vec3 torque() {
        return new Vec3(v[3], v[4], v[5]);
    }

    public void set(Vec3 force, Vec3 torque) {
        if (!Double.isFinite(force.lengthSqr() + torque.lengthSqr())) throw new IllegalArgumentException("Invalid force");
        v[0] = force.x;
        v[1] = force.y;
        v[2] = force.z;
        v[3] = torque.x;
        v[4] = torque.y;
        v[5] = torque.z;
    }

    /** 整份乘几倍，0 是取消。 */
    public void scale(double times) {
        set(force().scale(times), torque().scale(times));
    }
}
