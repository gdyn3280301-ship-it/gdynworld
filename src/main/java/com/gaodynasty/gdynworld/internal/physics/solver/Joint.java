package com.gaodynasty.gdynworld.internal.physics.solver;

/** 两个物体之间的连接。子类决定锁死哪些方向；放开的方向各有一个 {@link Drive}。 */
public abstract class Joint {
    /** 修正错位的速度上限。力臂很长又被卡住时，不封顶会越修越歪直到炸开。 */
    static final float PULL = 5F;
    /**
     * 错开超过一格、歪过一弧度，说明有别的东西跟它对着干，怎么拉都拉不回去。这时攒着的冲量只会越攒越多，
     * 等方向一转就全变成速度，轻的那头会被甩飞；所以每小步漏掉一些。
     */
    static final float TORN = 1, LEAK = 0.7F;
    final int a, b;
    final float[] la = new float[3], lb = new float[3], fa = new float[4], fb = new float[4];
    boolean collide, removed;
    /** 锁死的方向受力超过就断（0 = 不会断）。单位：质量·格/秒²，和乘以格。 */
    public float breakForce, breakTorque;
    public boolean broken;

    float dx, dy, dz, rate, ms, is, h;
    int color;

    Joint(int a, int b) {
        this.a = a;
        this.b = b;
    }

    /** 上一子步锁死的那几个方向的力和力矩（不含马达、弹簧）。 */
    public abstract float force();

    public abstract float torque();

    abstract void warm(World w);

    abstract void solve(World w, float invH, boolean bias);

    /**
     * 一个放开的方向：可选限位、恒速马达、弹簧。转的单位是弧度，滑的是格。
     */
    public abstract static class Drive {
        public boolean limited, motor, spring;
        /** {@code most} 是马达和弹簧的最大力（转的是力矩）。 */
        public float lower, upper, speed, most, target, hertz = 2, damping = 0.7F;
        /** 弹簧改按刚度和阻尼算（力 ÷ 位移、力 ÷ 速度），不看 hertz 和 damping。 */
        public boolean direct;
        public float stiffness, drag;
        /** 力随位置变的曲线：{@code from} 到 {@code to} 之间均匀取样，两头以外按端点算。有它就不看 target 和 stiffness。 */
        public float[] curve;
        public float from, to;
        private float jm, js, jl, ju, soft, mass, keep;

        /** 1/有效质量。 */
        abstract float weight(World w);

        abstract float rate(float[] v);

        abstract float at();

        abstract void push(World w, float j);

        final boolean on() {
            return limited || motor || spring;
        }

        final float sum() {
            return jm + js + jl - ju;
        }

        /** 顶在限位上的冲量：硬掰过头也会断。 */
        final float stop() {
            return jl - ju;
        }

        private float previousH,lastLower,lastUpper;
        void prepare(float h) {
            if (previousH > 0 && previousH != h) {
                float ratio = h / previousH;
                jm *= ratio; js *= ratio; jl *= ratio; ju *= ratio;
            }
            previousH = h;
            if (spring && !direct) {
                double om = 2 * Math.PI * hertz, a1 = 2 * damping + h * om, a2 = h * om * a1, a3 = 1 / (1 + a2);
                soft = a1>0 ? (float) (om / a1) : 0;
                mass = (float) (a2 * a3);
                keep = (float) a3;
            }
            // A live drive can reduce its force budget or move its stops between ticks.
            // Constrain warm-start impulses before the first velocity iteration.
            float cap=Math.max(0,h*most);
            js=spring ? clamp(js,cap) : 0;
            jm=motor ? clamp(jm,cap) : 0;
            if(!limited) jl=ju=0;
            else {
                if(lower!=lastLower) jl=0;
                if(upper!=lastUpper) ju=0;
                lastLower=lower;
                lastUpper=upper;
            }
        }

        final void solve(Joint j, World w, float invH, boolean bias) {
            float k = weight(w), m = k > 0 ? 1 / k : 0, h = j.h, at = limited || spring ? at() : 0;
            float[] v = w.vel;
            if (spring && curve != null) {
                float x = (at - from) / (to - from) * (curve.length - 1);
                int i = Math.clamp((int) x, 0, curve.length - 2);
                boolean in = x > 0 && x < curve.length - 1;
                float slope = curve[i] - curve[i + 1], f = curve[i] - slope * Math.clamp(x - i, 0, 1);
                // 往回拉的那一段隐式算，多硬都稳；往外推的（翻过死点）按现在的力
                float s = drag + h * (in ? Math.max(0, slope * (curve.length - 1) / (to - from)) : 0);
                float old = js;
                js = clamp(h * (f - s * (rate(v) - k * old)) / (1 + h * s * k), h * most);
                push(w, js - old);
            } else if (spring) {
                if (direct) {
                    float s = drag + h * stiffness, g = h * s * k;
                    soft = s > 0 ? stiffness / s : 0;
                    keep = 1 / (1 + g);
                    mass = g * keep;
                }
                float old = js;
                js = clamp(old - mass * m * (rate(v) + soft * (at - target)) - keep * old, h * most);
                push(w, js - old);
            }
            if (motor) {
                float old = jm;
                jm = clamp(old - m * (rate(v) - speed), h * most);
                push(w, jm - old);
            }
            if (limited) {
                float old = jl;
                jl = Math.max(0, old - limit(j, m, at - lower, rate(v), old, invH, bias));
                push(w, jl - old);
                old = ju;
                ju = Math.max(0, old - limit(j, m, upper - at, -rate(v), old, invH, bias));
                push(w, old - ju);
            }
        }

        private static float limit(Joint j, float m, float c, float cd, float old, float invH, boolean bias) {
            if (c > 0) return m * (cd + c * invH);
            if (bias) return j.ms * m * (cd + Math.max(j.rate * c, -PULL * 4)) + j.is * old;
            return m * cd;
        }
    }

    void rescale(float ratio) {}

    void prepare(World w, float h) {
        if (this.h > 0 && this.h != h) rescale(h / this.h);
        this.h = h;
        apart(w);
        double om = 2 * Math.PI * 0.5 / h, a1 = 2 * 2 + h * om, a2 = h * om * a1, a3 = 1 / (1 + a2);
        rate = (float) (om / a1);
        ms = (float) (a2 * a3);
        is = (float) a3;
    }

    /** 两个质心在步子开始时的距离。 */
    final void apart(World w) {
        dx = (float) (w.pos[b * 3] - w.pos[a * 3]);
        dy = (float) (w.pos[b * 3 + 1] - w.pos[a * 3 + 1]);
        dz = (float) (w.pos[b * 3 + 2] - w.pos[a * 3 + 2]);
    }

    // 当前姿态下的量：两头的力臂，A 头的三根轴
    float rax, ray, raz, rbx, rby, rbz, ux, uy, uz, vx, vy, vz, wx, wy, wz;
    final float[] qa = new float[4], qb = new float[4];
    private final float[] tmp = new float[3];

    static void mul(float[] q, int o, float[] f, float[] out) {
        float x = q[o], y = q[o + 1], z = q[o + 2], w = q[o + 3], a = f[0], b = f[1], c = f[2], d = f[3];
        out[0] = w * a + x * d + y * c - z * b;
        out[1] = w * b - x * c + y * d + z * a;
        out[2] = w * c + x * b - y * a + z * d;
        out[3] = w * d - x * a - y * b - z * c;
    }

    void frame(World w) {
        float[] q = w.q;
        float[] t = tmp;
        World.rotate(q, a * 4, la, t);
        rax = t[0]; ray = t[1]; raz = t[2];
        World.rotate(q, b * 4, lb, t);
        rbx = t[0]; rby = t[1]; rbz = t[2];
        mul(q, a * 4, fa, qa);
        mul(q, b * 4, fb, qb);
        float x = qa[0], y = qa[1], z = qa[2], s = qa[3];
        ux = 1 - 2 * (y * y + z * z); uy = 2 * (x * y + s * z); uz = 2 * (x * z - s * y);
        vx = 2 * (x * y - s * z); vy = 1 - 2 * (x * x + z * z); vz = 2 * (y * z + s * x);
        wx = 2 * (x * z + s * y); wy = 2 * (y * z - s * x); wz = 1 - 2 * (x * x + y * y);
    }

    void apply(World w, float x, float y, float z, float tx, float ty, float tz, float ax, float ay, float az) {
        float[] v = w.vel, i = w.invI;
        int o = a * 8, k = a * 6;
        float m = w.invM[a];
        v[o] -= m * x; v[o + 1] -= m * y; v[o + 2] -= m * z;
        v[o + 3] -= i[k] * ax + i[k + 3] * ay + i[k + 4] * az;
        v[o + 4] -= i[k + 3] * ax + i[k + 1] * ay + i[k + 5] * az;
        v[o + 5] -= i[k + 4] * ax + i[k + 5] * ay + i[k + 2] * az;
        o = b * 8;
        k = b * 6;
        m = w.invM[b];
        v[o] += m * x; v[o + 1] += m * y; v[o + 2] += m * z;
        v[o + 3] += i[k] * tx + i[k + 3] * ty + i[k + 4] * tz;
        v[o + 4] += i[k + 3] * tx + i[k + 1] * ty + i[k + 5] * tz;
        v[o + 5] += i[k + 4] * tx + i[k + 5] * ty + i[k + 2] * tz;
    }

    /** x·(IA+IB)·y */
    static float quad(float[] i, int ka, int kb, float x, float y, float z, float a, float b, float c) {
        float xx = i[ka] + i[kb], yy = i[ka + 1] + i[kb + 1], zz = i[ka + 2] + i[kb + 2], xy = i[ka + 3] + i[kb + 3], xz = i[ka + 4] + i[kb + 4], yz = i[ka + 5] + i[kb + 5];
        return x * (xx * a + xy * b + xz * c) + y * (xy * a + yy * b + yz * c) + z * (xz * a + yz * b + zz * c);
    }

    static float clamp(float v, float m) {
        return Math.max(-m, Math.min(m, v));
    }

    private float pulled, twisted;
    /** 有人在看受力（会断的本来就算）。 */
    public boolean watched;
    /** 上次取走以后每一步平均受力里最大的，取的人自己清零。 */
    public float peakForce, peakTorque;

    /** 每个小步末尾。撞击可能只落在其中一个小步里，断没断按整步的平均受力算，和分几个小步无关。 */
    final void tally(int substeps) {
        pulled += force() / substeps;
        twisted += torque() / substeps;
    }

    final void finish() {
        if (breakForce > 0 && pulled > breakForce || breakTorque > 0 && twisted > breakTorque) broken = true;
        peakForce = Math.max(peakForce, pulled);
        peakTorque = Math.max(peakTorque, twisted);
        pulled = twisted = 0;
    }
}
