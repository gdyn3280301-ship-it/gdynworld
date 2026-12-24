package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.world.phys.Vec3;

/**
 * 一个来源这一步给物体的贡献。可以调多次，都相加。力除质量，加速度不除（重力场给加速度：真空里重的不会落得更快）。
 * 非有限数（NaN、无穷大）整次拒收，记在 {@link Physics#stats} 里，不影响别的来源。
 */
public interface Forces {
    /** 力（质量单位 × 格/秒²）。 */
    void force(double x, double y, double z);

    default void force(Vec3 f) {
        force(f.x, f.y, f.z);
    }

    /**
     * 力作用在世界坐标的一点，偏离质心就会转，也会算进结构受力和零件的连接里：推进器、拉手、绑在船头的绳子都用这个。
     * 只写 {@link #force(Vec3)} 的力是均匀加在整个物体上的，像风和重力，不会把它扯开。对原版实体和 {@link #force(Vec3)} 一样。
     */
    default void force(Vec3 at, Vec3 f) {
        force(f);
    }

    /** 力矩（世界方向）。对原版实体没有作用。 */
    default void torque(Vec3 t) {}

    /** 加速度（格/秒²）。 */
    void accel(double x, double y, double z);

    default void accel(Vec3 a) {
        accel(a.x, a.y, a.z);
    }
}
