package com.gaodynasty.gdynworld.internal.physics.solver;

/**
 * 六个方向各管各的连接：沿三根轴滑（0～2）、绕三根轴转（3～5）。每个方向要么锁死，要么放开并可以带限位、马达、弹簧。
 * 滑轨、球头、万向节、圆柱副都是它的特例。锁死的方向按组一起解，链条才拉不长。
 */
public class SixAxis extends Joint {
    /** 锁死的方向，位 0～5。 */
    private int locked = 63;
    private final Drive[] drives = new Drive[6];
    private final float[] p = new float[6];
    /** 三根轴，和它们各自对 A、B 的力臂叉积。 */
    private final float[] ax = new float[9], tx = new float[9], sa = new float[9], sb = new float[9];
    // ax 是滑的轴；tx 是转的轴：歪着的时候绕 B 自己的轴转不能算进「歪了多少」里
    /** 六个方向各走了多少。 */
    private final float[] at = new float[6];
    private final float[] k = new float[9], r = new float[3], out = new float[3];

    SixAxis(int a, int b) {
        super(a, b);
    }

    /** 放开一个方向，返回它的限位、马达、弹簧设置。 */
    public Drive free(int axis) {
        locked &= ~(1 << axis);
        if (drives[axis] == null) drives[axis] = axis < 3 ? slide(axis) : turn(axis - 3);
        return drives[axis];
    }

    public void lock(int axis) {
        locked |= 1 << axis;
        drives[axis] = null;
        p[axis] = 0;
    }

    /** 每个方向现在走了多少（格、弧度），装上的时候都是 0。 */
    public void values(World w, double[] to) {
        apart(w);
        frame(w);
        for (int i = 0; i < 6; i++) to[i] = at[i];
    }

    private Drive slide(int i) {
        return new Drive() {
            @Override float weight(World w) {
                return mix(w, i, i);
            }

            @Override float rate(float[] v) {
                return slip(v, i);
            }

            @Override float at() {
                return i == 0 ? at[0] + reach() : at[i];
            }

            @Override void push(World w, float j) {
                shove(w, i, j);
            }
        };
    }

    private Drive turn(int i) {
        return new Drive() {
            @Override float weight(World w) {
                return bend(w, i, i);
            }

            @Override float rate(float[] v) {
                return spin(v, i);
            }

            @Override float at() {
                return at[3 + i];
            }

            @Override void push(World w, float j) {
                twist(w, i, j);
            }
        };
    }

    @Override public float force() {
        return carried(0);
    }

    @Override public float torque() {
        return carried(3);
    }

    private float carried(int from) {
        float sum = 0;
        for (int i = from; i < from + 3; i++) {
            float j = drives[i] == null ? p[i] : drives[i].stop();
            sum += j * j;
        }
        return h == 0 ? 0 : (float) Math.sqrt(sum) / h;
    }

    @Override void frame(World w) {
        super.frame(w);
        ax[0] = ux; ax[1] = uy; ax[2] = uz; ax[3] = vx; ax[4] = vy; ax[5] = vz; ax[6] = wx; ax[7] = wy; ax[8] = wz;
        float[] d = w.dlt;
        int oa = a * 8, ob = b * 8;
        float ex = dx + d[ob] - d[oa] + rbx - rax, ey = dy + d[ob + 1] - d[oa + 1] + rby - ray, ez = dz + d[ob + 2] - d[oa + 2] + rbz - raz;
        float px = rax + ex, py = ray + ey, pz = raz + ez;
        for (int i = 0; i < 3; i++) {
            int o = i * 3;
            float x = ax[o], y = ax[o + 1], z = ax[o + 2];
            at[i] = ex * x + ey * y + ez * z;
            sa[o] = py * z - pz * y; sa[o + 1] = pz * x - px * z; sa[o + 2] = px * y - py * x;
            sb[o] = rby * z - rbz * y; sb[o + 1] = rbz * x - rbx * z; sb[o + 2] = rbx * y - rby * x;
        }
        // 相对转动拆成绕第一根轴的扭转，和另外两根轴上的偏
        float x = -qa[0], y = -qa[1], z = -qa[2], s = qa[3], a1 = qb[0], b1 = qb[1], c1 = qb[2], d1 = qb[3];
        float rx = s * a1 + x * d1 + y * c1 - z * b1, ry = s * b1 - x * c1 + y * d1 + z * a1, rz = s * c1 + x * b1 - y * a1 + z * d1, rw = s * d1 - x * a1 - y * b1 - z * c1;
        if (rw < 0) { rx = -rx; ry = -ry; rz = -rz; rw = -rw; }
        float n = (float) Math.sqrt(rx * rx + rw * rw), tn = n > 1e-6F ? rx / n : 0, tw = n > 1e-6F ? rw / n : 1;
        at[3] = 2 * (float) Math.atan2(tn, tw);
        at[4] = 2 * (float) Math.atan2(ry * tw - rz * tn, n);
        at[5] = 2 * (float) Math.atan2(rz * tw + ry * tn, n);
        x = qb[0]; y = qb[1]; z = qb[2]; s = qb[3];
        float bx = 1 - 2 * (y * y + z * z), by = 2 * (x * y + s * z), bz = 2 * (x * z - s * y), c = ux * bx + uy * by + uz * bz;
        if (c < 0.5F && (locked & 48) == 48) {   // 本来锁死却被硬掰歪了一大截：下面的轴会缩成零，解出来的力没有边
            System.arraycopy(ax, 0, tx, 0, 9);
            return;
        }
        c = 1 / Math.max(0.2F, 1 + c);
        tx[0] = (ux + bx) * c; tx[1] = (uy + by) * c; tx[2] = (uz + bz) * c;
        for (int o = 3; o < 9; o += 3) {
            float in = ax[o] * bx + ax[o + 1] * by + ax[o + 2] * bz;
            tx[o] = ax[o] - in * bx; tx[o + 1] = ax[o + 1] - in * by; tx[o + 2] = ax[o + 2] - in * bz;
        }
    }

    /** 第一根轴的零点在哪：轨道上是已经走了多远。 */
    float reach() {
        return 0;
    }

    void shove(World w, int i, float j) {
        int o = i * 3;
        apply(w, ax[o] * j, ax[o + 1] * j, ax[o + 2] * j, sb[o] * j, sb[o + 1] * j, sb[o + 2] * j, sa[o] * j, sa[o + 1] * j, sa[o + 2] * j);
    }

    private void twist(World w, int i, float j) {
        int o = i * 3;
        float x = tx[o] * j, y = tx[o + 1] * j, z = tx[o + 2] * j;
        apply(w, 0, 0, 0, x, y, z, x, y, z);
    }

    float slip(float[] v, int i) {
        int o = i * 3, s = a * 8, q = b * 8;
        return (v[q] - v[s]) * ax[o] + (v[q + 1] - v[s + 1]) * ax[o + 1] + (v[q + 2] - v[s + 2]) * ax[o + 2]
                + sb[o] * v[q + 3] + sb[o + 1] * v[q + 4] + sb[o + 2] * v[q + 5] - sa[o] * v[s + 3] - sa[o + 1] * v[s + 4] - sa[o + 2] * v[s + 5];
    }

    private float spin(float[] v, int i) {
        int o = i * 3, s = a * 8 + 3, q = b * 8 + 3;
        return (v[q] - v[s]) * tx[o] + (v[q + 1] - v[s + 1]) * tx[o + 1] + (v[q + 2] - v[s + 2]) * tx[o + 2];
    }

    float mix(World w, int i, int j) {
        return (i == j ? w.invM[a] + w.invM[b] : 0) + one(w.invI, a * 6, sa, i * 3, j * 3) + one(w.invI, b * 6, sb, i * 3, j * 3);
    }

    private float bend(World w, int i, int j) {
        return one(w.invI, a * 6, tx, i * 3, j * 3) + one(w.invI, b * 6, tx, i * 3, j * 3);
    }

    static float one(float[] i, int k, float[] s, int o, int p) {
        float x = s[p], y = s[p + 1], z = s[p + 2];
        return s[o] * (i[k] * x + i[k + 3] * y + i[k + 4] * z) + s[o + 1] * (i[k + 3] * x + i[k + 1] * y + i[k + 5] * z) + s[o + 2] * (i[k + 4] * x + i[k + 5] * y + i[k + 2] * z);
    }

    @Override void prepare(World w, float h) {
        super.prepare(w, h);
        for (Drive d : drives) if (d != null) d.prepare(h);
    }

    @Override void rescale(float r) { for (int i = 0; i < p.length; i++) p[i] *= r; }

    @Override void warm(World w) {
        frame(w);
        for (int f = 0; f < 6; f += 3) {
            float off = 0;
            for (int i = f; i < f + 3; i++) if ((locked >> i & 1) != 0) off += at[i] * at[i];
            if (off > TORN * TORN) for (int i = f; i < f + 3; i++) p[i] *= LEAK;
        }
        for (int i = 0; i < 6; i++) {
            float j = drives[i] != null ? drives[i].sum() : p[i];
            if (j == 0) continue;
            if (i < 3) shove(w, i, j);
            else twist(w, i - 3, j);
        }
    }

    @Override void solve(World w, float invH, boolean bias) {
        frame(w);
        for (Drive d : drives) if (d != null && d.on()) d.solve(this, w, invH, bias);
        if ((locked & 56) != 0) group(w, 3, bias);
        if ((locked & 7) != 0) group(w, 0, bias);
    }

    /** 三个转动或三个滑动里锁死的那几个一起解。 */
    private void group(World w, int from, boolean bias) {
        float m = bias ? ms : 1, soft = bias ? is : 0;
        for (int i = 0; i < 3; i++) {
            boolean on = (locked >> from + i & 1) != 0;
            r[i] = !on ? 0 : (from == 0 ? slip(w.vel, i) : spin(w.vel, i)) + (bias ? clamp(rate * at[from + i], PULL) : 0);
            for (int j = i; j < 3; j++) {
                boolean both = on && (locked >> from + j & 1) != 0;
                k[i * 3 + j] = both ? from == 0 ? mix(w, i, j) : bend(w, i, j) : i == j ? 1 : 0;
            }
        }
        float a11 = k[4] * k[8] - k[5] * k[5], a12 = k[2] * k[5] - k[1] * k[8], a13 = k[1] * k[5] - k[2] * k[4], det = k[0] * a11 + k[1] * a12 + k[2] * a13;
        det = det > 0 ? 1 / det : 0;
        float a22 = k[0] * k[8] - k[2] * k[2], a23 = k[1] * k[2] - k[0] * k[5], a33 = k[0] * k[4] - k[1] * k[1];
        out[0] = det * (a11 * r[0] + a12 * r[1] + a13 * r[2]);
        out[1] = det * (a12 * r[0] + a22 * r[1] + a23 * r[2]);
        out[2] = det * (a13 * r[0] + a23 * r[1] + a33 * r[2]);
        for (int i = 0; i < 3; i++) {
            if ((locked >> from + i & 1) == 0) continue;
            float j = -m * out[i] - soft * p[from + i];
            p[from + i] += j;
            if (from == 0) shove(w, i, j);
            else twist(w, i, j);
        }
    }
}
