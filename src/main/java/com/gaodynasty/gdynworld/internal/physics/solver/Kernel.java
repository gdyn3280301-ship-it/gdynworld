package com.gaodynasty.gdynworld.internal.physics.solver;

/**
 * 接触求解的内层循环，8 组一块。同一块里没有两组共用同一个会动的物体。
 * 这是普通写法；{@link WideKernel} 用 SIMD，运算顺序一样，结果逐位相同。
 */
class Kernel {
    static final int W = 8;
    // 每块的字段（每个占 8 格）
    static final int N = 0, T1 = 3, T2 = 6, MA = 9, MB = 10, MU = 11, RATE = 12, MS = 13, IS = 14;
    /** 每点 16 个字段：rA×n rB×n IA(rA×n) IB(rB×n) 间距 有效质量 冲量 上限。 */
    static final int P = 15, PS = 16, S0 = 12, EM = 13, JN = 14, LIMIT = 15;
    /** 两个切向各 14 个字段。 */
    static final int F = P + 4 * PS, FS = 14, EMT = 12, JT = 13;
    /** 绕法线的扭转摩擦：IA·n IB·n 有效质量 冲量 四个力臂。 */
    static final int TW = F + 2 * FS, EMW = TW + 6, JW = TW + 7, ARM = TW + 8;
    static final int FIELDS = ARM + 4, SIZE = FIELDS * W;
    static final float PUSH = 3F;

    static final Kernel INSTANCE = pick();

    private static Kernel pick() {
        if (!Boolean.getBoolean("lordera.physics.scalar") && ModuleLayer.boot().findModule("jdk.incubator.vector").isPresent()) {
            try {
                return (Kernel) Class.forName("com.gaodynasty.gdynworld.internal.physics.solver.WideKernel").getDeclaredConstructor().newInstance();
            } catch (Throwable t) {
                System.getLogger("lordera.physics").log(System.Logger.Level.WARNING, "SIMD physics kernel unavailable", t);
            }
        }
        return new Kernel();
    }

    boolean wide() {
        return false;
    }

    /** 编译好了没有，没好之前用普通写法。 */
    boolean ready() {
        return true;
    }

    /** 把上一步留下的冲量先加上。 */
    void warm(float[] c, int[] body, int block, float[] vel) {
        int base = block * SIZE;
        for (int l = 0; l < W; l++) {
            int o = base + l, a = body[block * 16 + l] * 8, b = body[block * 16 + 8 + l] * 8;
            float x = 0, y = 0, z = 0, ax = 0, ay = 0, az = 0, bx = 0, by = 0, bz = 0, sum = 0;
            for (int k = 0; k < 4; k++) {
                int q = o + (P + k * PS) * W;
                float j = c[q + JN * W];
                sum += j;
                ax += j * c[q + 6 * W]; ay += j * c[q + 7 * W]; az += j * c[q + 8 * W];
                bx += j * c[q + 9 * W]; by += j * c[q + 10 * W]; bz += j * c[q + 11 * W];
            }
            x = sum * c[o]; y = sum * c[o + W]; z = sum * c[o + 2 * W];
            for (int k = 0; k < 2; k++) {
                int q = o + (F + k * FS) * W, t = o + (T1 + k * 3) * W;
                float j = c[q + JT * W];
                x += j * c[t]; y += j * c[t + W]; z += j * c[t + 2 * W];
                ax += j * c[q + 6 * W]; ay += j * c[q + 7 * W]; az += j * c[q + 8 * W];
                bx += j * c[q + 9 * W]; by += j * c[q + 10 * W]; bz += j * c[q + 11 * W];
            }
            float w = c[o + JW * W];
            ax += w * c[o + TW * W]; ay += w * c[o + (TW + 1) * W]; az += w * c[o + (TW + 2) * W];
            bx += w * c[o + (TW + 3) * W]; by += w * c[o + (TW + 4) * W]; bz += w * c[o + (TW + 5) * W];
            float ma = c[o + MA * W], mb = c[o + MB * W];
            vel[a] -= ma * x; vel[a + 1] -= ma * y; vel[a + 2] -= ma * z;
            vel[a + 3] -= ax; vel[a + 4] -= ay; vel[a + 5] -= az;
            if (b == 0) continue;
            vel[b] += mb * x; vel[b + 1] += mb * y; vel[b + 2] += mb * z;
            vel[b + 3] += bx; vel[b + 4] += by; vel[b + 5] += bz;
        }
    }

    /** 一遍求解：先摩擦、再不穿透。{@code bias} 时连同穿透修正（软约束），否则只去掉多余的速度。 */
    void solve(float[] c, int[] body, int block, float[] vel, float[] dlt, float invH, boolean bias) {
        int base = block * SIZE;
        for (int l = 0; l < W; l++) {
            int o = base + l, a = body[block * 16 + l] * 8, b = body[block * 16 + 8 + l] * 8;
            float vax = vel[a], vay = vel[a + 1], vaz = vel[a + 2], wax = vel[a + 3], way = vel[a + 4], waz = vel[a + 5];
            float vbx = vel[b], vby = vel[b + 1], vbz = vel[b + 2], wbx = vel[b + 3], wby = vel[b + 4], wbz = vel[b + 5];
            float ma = c[o + MA * W], mb = c[o + MB * W], total = 0, arm = 0;
            for (int k = 0; k < 4; k++) {
                float j = c[o + (P + k * PS + JN) * W];
                total += j;
                arm += j * c[o + (ARM + k) * W];
            }
            float mu = c[o + MU * W], lim = mu * total, twist = mu * arm;
            {
                float nx = c[o], ny = c[o + W], nz = c[o + 2 * W];
                float cd = (wbx - wax) * nx + (wby - way) * ny + (wbz - waz) * nz;
                float old = c[o + JW * W], j = Math.max(-twist, Math.min(twist, old - c[o + EMW * W] * cd)), d = j - old;
                c[o + JW * W] = j;
                wax -= d * c[o + TW * W]; way -= d * c[o + (TW + 1) * W]; waz -= d * c[o + (TW + 2) * W];
                wbx += d * c[o + (TW + 3) * W]; wby += d * c[o + (TW + 4) * W]; wbz += d * c[o + (TW + 5) * W];
            }
            // 两个切向一起算、合起来不超过上限：各限各的话，斜着滑的摩擦会大四成
            float d1 = 0, d2 = 0;
            {
                int q = o + F * W, t = o + T1 * W;
                float x = c[t], y = c[t + W], z = c[t + 2 * W];
                float cd = (vbx - vax) * x + (vby - vay) * y + (vbz - vaz) * z + (wbx * c[q + 3 * W] + wby * c[q + 4 * W] + wbz * c[q + 5 * W])
                        - (wax * c[q] + way * c[q + W] + waz * c[q + 2 * W]);
                float o1 = c[q + JT * W], j1 = o1 - c[q + EMT * W] * cd;
                int r = o + (F + FS) * W;
                x = c[o + T2 * W]; y = c[o + (T2 + 1) * W]; z = c[o + (T2 + 2) * W];
                cd = (vbx - vax) * x + (vby - vay) * y + (vbz - vaz) * z + (wbx * c[r + 3 * W] + wby * c[r + 4 * W] + wbz * c[r + 5 * W])
                        - (wax * c[r] + way * c[r + W] + waz * c[r + 2 * W]);
                float o2 = c[r + JT * W], j2 = o2 - c[r + EMT * W] * cd;
                float len = j1 * j1 + j2 * j2, cut = len > lim * lim ? lim / (float) Math.sqrt(len) : 1;
                j1 *= cut;
                j2 *= cut;
                c[q + JT * W] = j1;
                c[r + JT * W] = j2;
                d1 = j1 - o1;
                d2 = j2 - o2;
            }
            for (int k = 0; k < 2; k++) {
                int q = o + (F + k * FS) * W, t = o + (T1 + k * 3) * W;
                float x = c[t], y = c[t + W], z = c[t + 2 * W], d = k == 0 ? d1 : d2;
                float da = d * ma, db = d * mb;
                vax -= da * x; vay -= da * y; vaz -= da * z;
                vbx += db * x; vby += db * y; vbz += db * z;
                wax -= d * c[q + 6 * W]; way -= d * c[q + 7 * W]; waz -= d * c[q + 8 * W];
                wbx += d * c[q + 9 * W]; wby += d * c[q + 10 * W]; wbz += d * c[q + 11 * W];
            }
            float nx = c[o], ny = c[o + W], nz = c[o + 2 * W];
            float px = dlt[b] - dlt[a], py = dlt[b + 1] - dlt[a + 1], pz = dlt[b + 2] - dlt[a + 2];
            float dn = px * nx + py * ny + pz * nz;
            float qax = dlt[a + 3], qay = dlt[a + 4], qaz = dlt[a + 5], qbx = dlt[b + 3], qby = dlt[b + 4], qbz = dlt[b + 5];
            float rate = c[o + RATE * W], ms = c[o + MS * W], is = c[o + IS * W];
            for (int k = 0; k < 4; k++) {
                int q = o + (P + k * PS) * W;
                float x1 = c[q], y1 = c[q + W], z1 = c[q + 2 * W], x2 = c[q + 3 * W], y2 = c[q + 4 * W], z2 = c[q + 5 * W];
                float s = c[q + S0 * W] + dn + (qbx * x2 + qby * y2 + qbz * z2) - (qax * x1 + qay * y1 + qaz * z1);
                float bi, m, i;
                if (s > 0) { bi = s * invH; m = 1; i = 0; }
                else if (bias) { bi = Math.max(rate * s, -PUSH); m = ms; i = is; }
                else { bi = 0; m = 1; i = 0; }
                float vn = (vbx - vax) * nx + (vby - vay) * ny + (vbz - vaz) * nz + (wbx * x2 + wby * y2 + wbz * z2) - (wax * x1 + way * y1 + waz * z1);
                float old = c[q + JN * W], j = Math.min(c[q + LIMIT * W], Math.max(old - c[q + EM * W] * m * (vn + bi) - i * old, 0F)), d = j - old;
                c[q + JN * W] = j;
                float da = d * ma, db = d * mb;
                vax -= da * nx; vay -= da * ny; vaz -= da * nz;
                vbx += db * nx; vby += db * ny; vbz += db * nz;
                wax -= d * c[q + 6 * W]; way -= d * c[q + 7 * W]; waz -= d * c[q + 8 * W];
                wbx += d * c[q + 9 * W]; wby += d * c[q + 10 * W]; wbz += d * c[q + 11 * W];
            }
            vel[a] = vax; vel[a + 1] = vay; vel[a + 2] = vaz; vel[a + 3] = wax; vel[a + 4] = way; vel[a + 5] = waz;
            if (b != 0) { vel[b] = vbx; vel[b + 1] = vby; vel[b + 2] = vbz; vel[b + 3] = wbx; vel[b + 4] = wby; vel[b + 5] = wbz; }   // 0 是地形，不写，免得几个线程抢同一行缓存
        }
    }
}
