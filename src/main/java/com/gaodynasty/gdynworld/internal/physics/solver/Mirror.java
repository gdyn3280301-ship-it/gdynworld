package com.gaodynasty.gdynworld.internal.physics.solver;

/**
 * 一个物体隔着门在两处各有一份，质量各占一半：B 的运动永远是 A 的运动转过 {@link #turn}。
 * 两份一样重、惯量一样，所以把两边的速度换到同一个方向取平均就是精确解，不用攒冲量。
 */
public final class Mirror extends Joint {
    /** A 那边的方向到 B 那边，3×3。 */
    private final float[] turn = new float[9];

    Mirror(int a, int b) {
        super(a, b);
        fa[3] = fb[3] = 1;
    }

    /** 四元数 x y z w，A 那边到 B 那边。 */
    public void turn(double x, double y, double z, double w) {
        turn[0] = (float) (1 - 2 * (y * y + z * z)); turn[1] = (float) (2 * (x * y - w * z)); turn[2] = (float) (2 * (x * z + w * y));
        turn[3] = (float) (2 * (x * y + w * z)); turn[4] = (float) (1 - 2 * (x * x + z * z)); turn[5] = (float) (2 * (y * z - w * x));
        turn[6] = (float) (2 * (x * z - w * y)); turn[7] = (float) (2 * (y * z + w * x)); turn[8] = (float) (1 - 2 * (x * x + y * y));
    }

    public int a() { return a; }

    public int b() { return b; }

    @Override public float force() { return 0; }

    @Override public float torque() { return 0; }

    @Override void frame(World w) {}

    @Override void warm(World w) {
        join(w);
    }

    @Override void solve(World w, float invH, boolean bias) {
        join(w);
    }

    void join(World w) {
        float[] v = w.vel, r = turn;
        for (int k = 0; k < 6; k += 3) {
            int p = a * 8 + k, q = b * 8 + k;
            float x = v[q], y = v[q + 1], z = v[q + 2];
            float ax = (v[p] + r[0] * x + r[3] * y + r[6] * z) * 0.5F;
            float ay = (v[p + 1] + r[1] * x + r[4] * y + r[7] * z) * 0.5F;
            float az = (v[p + 2] + r[2] * x + r[5] * y + r[8] * z) * 0.5F;
            v[p] = ax; v[p + 1] = ay; v[p + 2] = az;
            v[q] = r[0] * ax + r[1] * ay + r[2] * az;
            v[q + 1] = r[3] * ax + r[4] * ay + r[5] * az;
            v[q + 2] = r[6] * ax + r[7] * ay + r[8] * az;
        }
    }
}
