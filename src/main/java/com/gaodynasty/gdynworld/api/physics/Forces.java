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

    /** 加速度（格/秒²）。 */
    void accel(double x, double y, double z);

    default void accel(Vec3 a) {
        accel(a.x, a.y, a.z);
    }
}
