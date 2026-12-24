package com.gaodynasty.gdynworld.internal.physics.solver;

/** 两个形状各摆在一个位置，碰没碰着。不用放进世界。一个线程一份。 */
public final class Touch {
    private final World.Out o = new World.Out();
    /** 上一次 {@link #gap} 最深的接触点（世界坐标）和法线（A 指向 B）。 */
    public final double[] point = new double[3], normal = new double[3];

    /** 隔多远，负数是陷进去多深；{@code margin} 以外返回 {@link Float#MAX_VALUE}。位置是质心，朝向行优先 3×3。 */
    public float gap(Shape a, double[] at, float[] ra, Shape b, double[] bt, float[] rb, float margin) {
        var c = o.c;
        c.begin();
        World.shapes(null, o, a, at, ra, b, bt, rb, margin);
        float best = Float.MAX_VALUE;
        for (int g = 0; g < c.groups; g++) for (int i = 0; i < c.count[g]; i++) {
            int q = (g * Collide.CAP + i) * 4;
            if (c.gp[q + 3] >= best) continue;
            best = c.gp[q + 3];
            for (int k = 0; k < 3; k++) {
                point[k] = at[k] + c.gp[q + k];
                normal[k] = c.gn[g * 3 + k];
            }
        }
        return best;
    }
}
