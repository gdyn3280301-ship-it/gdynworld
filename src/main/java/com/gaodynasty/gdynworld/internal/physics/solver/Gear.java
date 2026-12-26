package com.gaodynasty.gdynworld.internal.physics.solver;

/**
 * 把两个物体的运动按比例绑在一起：{@code A 的速度 × ratioA + B 的速度 × ratioB = 0}，每头可以是绕轴转（弧度/秒）或沿轴走（格/秒）。
 * 两头都转是齿轮，一头转一头走是齿条。轴跟着各自的物体。打滑过的会追回来，不会越差越多。
 */
public final class Gear extends Joint {
    final boolean slideA, slideB;
    public float ratioA, ratioB;
    /** 最多传多大的力（0 = 不限），超过就打滑。 */
    public float most;
    private float phase, last;
    private final float[] s = new float[6];
    private float ax, ay, az, bx, by, bz, j;

    Gear(int a, int b, boolean slideA, boolean slideB) {
        super(a, b);
        this.slideA = slideA;
        this.slideB = slideB;
    }

    @Override public float force() {
        return h == 0 ? 0 : Math.abs(j) / h;
    }

    @Override public float torque() {
        return 0;
    }

    @Override void frame(World w) {
        float[] t = s;
        World.rotate(w.q, a * 4, la, t);
        ax = t[0]; ay = t[1]; az = t[2];
        World.rotate(w.q, b * 4, lb, t);
        bx = t[0]; by = t[1]; bz = t[2];
    }

    private float rate(float[] v) {
        int p = a * 8 + (slideA ? 0 : 3), q = b * 8 + (slideB ? 0 : 3);
        return ratioA * (v[p] * ax + v[p + 1] * ay + v[p + 2] * az) + ratioB * (v[q] * bx + v[q + 1] * by + v[q + 2] * bz);
    }

    private void push(World w, float j) {
        side(w, a, slideA, ax, ay, az, j * ratioA);
        side(w, b, slideB, bx, by, bz, j * ratioB);
    }

    private static void side(World w, int i, boolean slide, float x, float y, float z, float j) {
        float[] v = w.vel, n = w.invI;
        int o = i * 8, k = i * 6;
        x *= j; y *= j; z *= j;
        if (slide) {
            float m = w.invM[i];
            v[o] += m * x; v[o + 1] += m * y; v[o + 2] += m * z;
        } else {
            v[o + 3] += n[k] * x + n[k + 3] * y + n[k + 4] * z;
            v[o + 4] += n[k + 3] * x + n[k + 1] * y + n[k + 5] * z;
            v[o + 5] += n[k + 4] * x + n[k + 5] * y + n[k + 2] * z;
        }
    }

    private float weight(World w, int i, boolean slide, float x, float y, float z, float r) {
        s[0] = x; s[1] = y; s[2] = z;
        return r * r * (slide ? w.invM[i] : SixAxis.one(w.invI, i * 6, s, 0, 0));
    }

    @Override void rescale(float r) { j *= r; }

    @Override void warm(World w) {
        frame(w);
        phase += h * last;
        push(w, j);
    }

    @Override void solve(World w, float invH, boolean bias) {
        frame(w);
        float k = weight(w, a, slideA, ax, ay, az, ratioA) + weight(w, b, slideB, bx, by, bz, ratioB), m = k > 0 ? 1 / k : 0, old = j, cd = rate(w.vel);
        j = bias ? old - ms * m * (cd + clamp(rate * phase, PULL)) - is * old : old - m * cd;
        if (most > 0) {
            float full = j;
            j = clamp(j, h * most);
            if (j != full) phase = 0;   // 打滑了就从现在的位置重新咬合
        }
        push(w, j - old);
        last = rate(w.vel);
    }
}
