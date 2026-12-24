package com.gaodynasty.gdynworld.internal.physics.solver;

/** 求解器眼里的一条曲线：用从起点走了多少格来说位置。 */
public interface Route {
    double length();

    boolean loop();

    /** 位置（3 个数）。 */
    void at(double s, double[] out);

    /** 朝向（四元数），X 朝前、Y 朝上。 */
    void turn(double s, float[] out);

    /** 知道大概在 {@code s}，找离 {@code p} 最近的地方。 */
    double follow(double[] p, double s);
}
