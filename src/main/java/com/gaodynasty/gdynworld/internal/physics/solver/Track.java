package com.gaodynasty.gdynworld.internal.physics.solver;

/**
 * 沿一条曲线滑：A 是轨道（世界或另一个物体），B 是车。就是一根滑轨，只是每个小步都把轨道那头挪到车现在的位置、转到那里的方向。
 */
public final class Track extends SixAxis {
    final Route curve;
    /** 曲线的原点相对 A 质心在哪。 */
    public double ox, oy, oz;
    public double s;
    /** 从头上滑出去了：1 是终点，-1 是起点。 */
    public int left;
    /** 同一辆车有几处扣在轨道上，补速度时平分。 */
    private int share = 1;
    private boolean fresh = true;
    private final double[] p = new double[3], at = new double[3];
    private final float[] ahead = {1, 0, 0};
    private final float[] c = new float[4], v3 = new float[3], o3 = new float[3];

    Track(int a, int b, Route curve) {
        super(a, b);
        this.curve = curve;
        free(0);
    }

    /** 车那头现在在曲线自己坐标的哪里。 */
    private void local(World w) {
        float[] d = w.dlt, q = w.q;
        int oa = a * 8, ob = b * 8;
        for (int k = 0; k < 3; k++) c[k] = -q[a * 4 + k];
        c[3] = q[a * 4 + 3];
        World.rotate(q, b * 4, lb, o3);
        v3[0] = dx + d[ob] - d[oa] + o3[0];
        v3[1] = dy + d[ob + 1] - d[oa + 1] + o3[1];
        v3[2] = dz + d[ob + 2] - d[oa + 2] + o3[2];
        World.rotate(c, 0, v3, o3);
        p[0] = o3[0] - ox;
        p[1] = o3[1] - oy;
        p[2] = o3[2] - oz;
    }

    /** 轨道那头挪到车旁边。 */
    private void seat(World w) {
        local(w);
        s = curve.follow(p, s);
        curve.at(s, at);
        curve.turn(s, fa);
        if (!curve.loop()) {
            World.rotate(fa, 0, ahead, o3);
            double over = (p[0] - at[0]) * o3[0] + (p[1] - at[1]) * o3[1] + (p[2] - at[2]) * o3[2];
            if (s >= curve.length() - 1e-6 && over > 0.02) left = 1;
            else if (s <= 1e-6 && over < -0.02) left = -1;
        }
        la[0] = (float) (at[0] + ox);
        la[1] = (float) (at[1] + oy);
        la[2] = (float) (at[2] + oz);
        frame(w);
    }

    /** 装上时，{@code near} 是大概在哪。 */
    void start(World w, double near) {
        apart(w);
        s = near;
        seat(w);
        left = 0;
    }

    @Override public void values(World w, double[] to) {
        apart(w);
        seat(w);
        super.values(w, to);
        to[0] += s;
        to[6] = slip(w.vel, 0);
    }

    @Override float reach() {
        return (float) s;
    }

    @Override void prepare(World w, float h) {
        super.prepare(w, h);
        share = 0;
        for (Joint j : w.joints) if (j instanceof Track t && t.b == b) share++;
    }

    @Override void warm(World w) {
        if (left != 0) return;
        frame(w);
        float was = slip(w.vel, 0);
        seat(w);
        if (left != 0) {
            broken = true;
            return;
        }
        // 弯道上每一小步方向都转一点，投影到新方向会白白慢下来，补回去
        if (!fresh) push(w, (was - slip(w.vel, 0)) / mix(w, 0, 0) / share);
        fresh = false;
        super.warm(w);
    }

    private void push(World w, float j) {
        shove(w, 0, j);
    }

    @Override void solve(World w, float invH, boolean bias) {
        if (left == 0) super.solve(w, invH, bias);
    }
}
