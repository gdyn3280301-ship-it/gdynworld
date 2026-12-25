package com.gaodynasty.gdynworld.internal.physics.solver;

/**
 * 一扇门把物体切成两半：门面后面的那半不在这里，碰不到东西。
 * {@code whole} 是分身用的，门面后面全不算；本体只有正对着门洞的那一截不算，露在门洞外面的照样撞墙。
 */
public final class Cut {
    /** 门正中间，和门的三根轴（单位长）：正面、右、上。 */
    final double x, y, z;
    final float nx, ny, nz, sx, sy, sz, ux, uy, uz, wide, tall;
    /** 轮廓：x、y 交替，-0.5 到 0.5。 */
    final float[] shape;
    final boolean whole;
    /** 贴着墙开的门离墙面就差一点点。 */
    static final float FLUSH = 0.005F;

    public Cut(double[] at, double[] normal, double[] side, double[] up, double wide, double tall, float[] shape, boolean whole) {
        x = at[0]; y = at[1]; z = at[2];
        nx = (float) normal[0]; ny = (float) normal[1]; nz = (float) normal[2];
        sx = (float) side[0]; sy = (float) side[1]; sz = (float) side[2];
        ux = (float) up[0]; uy = (float) up[1]; uz = (float) up[2];
        this.wide = (float) wide;
        this.tall = (float) tall;
        this.shape = shape;
        this.whole = whole;
    }

    /** 门框：沿着轮廓往外一圈看不见的薄板，坐标相对门正中间。过不去的东西卡在这上面，门立在空地上也一样。 */
    Shape frame() {
        var out = Shape.compound();
        int n = shape.length / 2, step = Math.max(1, n / 32);
        double area = 0;
        for (int i = 0, k = n - 1; i < n; k = i++) area += shape[k * 2] * shape[i * 2 + 1] - shape[i * 2] * shape[k * 2 + 1];
        for (int i = 0; i < n; i += step) {
            int k = i + step >= n ? 0 : i + step;
            double ax = shape[i * 2] * wide, ay = shape[i * 2 + 1] * tall, dx = shape[k * 2] * wide - ax, dy = shape[k * 2 + 1] * tall - ay, l = Math.hypot(dx, dy);
            if (l < 1e-4) continue;
            dx /= l;
            dy /= l;
            double ox = area > 0 ? dy : -dy, oy = area > 0 ? -dx : dx, far = GAP + BROAD / 2;   // 往外
            double cx = ax + dx * l / 2 + ox * far, cy = ay + dy * l / 2 + oy * far;
            float ex = (float) (sx * dx + ux * dy), ey = (float) (sy * dx + uy * dy), ez = (float) (sz * dx + uz * dy);
            float fx = (float) (sx * ox + ux * oy), fy = (float) (sy * ox + uy * oy), fz = (float) (sz * ox + uz * oy);
            // 三根轴要成右手系
            float hx = ey * fz - ez * fy, hy = ez * fx - ex * fz, hz = ex * fy - ey * fx;
            out.add(sx * cx + ux * cy, sy * cx + uy * cy, sz * cx + uz * cy, l / 2, BROAD / 2, THICK / 2, new float[]{ex, fx, hx, ey, fy, hy, ez, fz, hz}, 1);
        }
        return out.seal();
    }

    /** 门框离门洞边一点点，贴着地的门槛不绊东西；多宽、多厚。 */
    private static final double GAP = 0.02, BROAD = 0.6, THICK = 0.1;

    /** 相对门中间的一点在门面前多远。 */
    float front(float x, float y, float z) {
        return x * nx + y * ny + z * nz;
    }

    /** 正对着门洞。 */
    boolean within(float x, float y, float z) {
        if (whole) return true;
        float a = (x * sx + y * sy + z * sz) / wide, b = (x * ux + y * uy + z * uz) / tall;
        if (Math.abs(a) > 0.5F || Math.abs(b) > 0.5F) return false;
        boolean in = false;
        for (int i = 0, k = shape.length - 2; i < shape.length; k = i, i += 2)
            if (shape[i + 1] > b != shape[k + 1] > b && a < (shape[k] - shape[i]) * (b - shape[i + 1]) / (shape[k + 1] - shape[i + 1]) + shape[i]) in = !in;
        return in;
    }
}
