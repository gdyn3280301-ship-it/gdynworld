package com.gaodynasty.gdynworld.internal.physics.solver;

/** 铰链：两个物体共用一个点和一根轴，只能绕轴转。 */
public final class Hinge extends Joint {
    private float jx, jy, jz, p1, p2;
    /** 绕轴转的那个方向，装上的时候是 0，范围 -π～π。 */
    public final Drive turn = new Drive() {
        @Override float weight(World w) {
            return quad(w.invI, a * 6, b * 6, ux, uy, uz, ux, uy, uz);
        }

        @Override float rate(float[] v) {
            return spin(v, a * 8, b * 8, ux, uy, uz);
        }

        @Override float at() {
            return angle();
        }

        @Override void push(World w, float j) {
            turn(w, ux * j, uy * j, uz * j);
        }
    };

    Hinge(int a, int b) {
        super(a, b);
    }

    @Override public float force() {
        return h == 0 ? 0 : (float) Math.sqrt(jx * jx + jy * jy + jz * jz) / h;
    }

    @Override public float torque() {
        float s = turn.stop();
        return h == 0 ? 0 : (float) Math.sqrt(p1 * p1 + p2 * p2 + s * s) / h;
    }

    /** 当前角度（弧度，-π～π）。 */
    public float angle(World w) {
        mul(w.q, a * 4, fa, qa);
        mul(w.q, b * 4, fb, qb);
        return angle();
    }

    private float angle() {
        float x = -qa[0], y = -qa[1], z = -qa[2], s = qa[3];
        float rx = s * qb[0] + x * qb[3] + y * qb[2] - z * qb[1], rw = s * qb[3] - x * qb[0] - y * qb[1] - z * qb[2];
        if (rw < 0) { rx = -rx; rw = -rw; }
        return 2 * (float) Math.atan2(rx, rw);
    }

    private void turn(World w, float x, float y, float z) {
        apply(w, 0, 0, 0, x, y, z, x, y, z);
    }

    private void push(World w, float x, float y, float z) {
        apply(w, x, y, z, rby * z - rbz * y, rbz * x - rbx * z, rbx * y - rby * x, ray * z - raz * y, raz * x - rax * z, rax * y - ray * x);
    }

    @Override void rescale(float r) { jx *= r; jy *= r; jz *= r; p1 *= r; p2 *= r; }

    @Override void warm(World w) {
        frame(w);
        float[] d = w.dlt;
        int oa = a * 8, ob = b * 8;
        float ex = dx + d[ob] - d[oa] + rbx - rax, ey = dy + d[ob + 1] - d[oa + 1] + rby - ray, ez = dz + d[ob + 2] - d[oa + 2] + rbz - raz;
        if (ex * ex + ey * ey + ez * ez > TORN * TORN) {
            jx *= LEAK;
            jy *= LEAK;
            jz *= LEAK;
        }
        push(w, jx, jy, jz);
        float s = turn.sum();
        turn(w, ux * s + vx * p1 + wx * p2, uy * s + vy * p1 + wy * p2, uz * s + vz * p1 + wz * p2);
    }

    @Override void prepare(World w, float h) {
        super.prepare(w, h);
        turn.prepare(h);
    }

    @Override void solve(World w, float invH, boolean bias) {
        frame(w);
        if (turn.on()) turn.solve(this, w, invH, bias);
        float[] v = w.vel, d = w.dlt, ii = w.invI;
        int oa = a * 8, ob = b * 8, ka = a * 6, kb = b * 6;
        // 两根轴对齐
        {
            float x = qb[0], y = qb[1], z = qb[2], s = qb[3];
            float bx = 1 - 2 * (y * y + z * z), by = 2 * (x * y + s * z), bz = 2 * (x * z - s * y);
            float ex = uy * bz - uz * by, ey = uz * bx - ux * bz, ez = ux * by - uy * bx;
            float c1 = 0, c2 = 0, m = 1, i = 0;
            if (bias) {
                c1 = clamp(rate * (ex * vx + ey * vy + ez * vz), PULL);
                c2 = clamp(rate * (ex * wx + ey * wy + ez * wz), PULL);
                m = ms;
                i = is;
            }
            float k11 = quad(ii, ka, kb, vx, vy, vz, vx, vy, vz), k22 = quad(ii, ka, kb, wx, wy, wz, wx, wy, wz), k12 = quad(ii, ka, kb, vx, vy, vz, wx, wy, wz);
            float det = k11 * k22 - k12 * k12;
            det = det > 0 ? 1 / det : 0;
            float r1 = spin(v, oa, ob, vx, vy, vz) + c1, r2 = spin(v, oa, ob, wx, wy, wz) + c2;
            float j1 = -m * det * (k22 * r1 - k12 * r2) - i * p1, j2 = -m * det * (k11 * r2 - k12 * r1) - i * p2;
            p1 += j1;
            p2 += j2;
            turn(w, vx * j1 + wx * j2, vy * j1 + wy * j2, vz * j1 + wz * j2);
        }
        // 共点
        float cx = v[ob] + v[ob + 4] * rbz - v[ob + 5] * rby - v[oa] - v[oa + 4] * raz + v[oa + 5] * ray;
        float cy = v[ob + 1] + v[ob + 5] * rbx - v[ob + 3] * rbz - v[oa + 1] - v[oa + 5] * rax + v[oa + 3] * raz;
        float cz = v[ob + 2] + v[ob + 3] * rby - v[ob + 4] * rbx - v[oa + 2] - v[oa + 3] * ray + v[oa + 4] * rax;
        float m = 1, i = 0;
        if (bias) {
            cx += clamp(rate * (dx + d[ob] - d[oa] + rbx - rax), PULL);
            cy += clamp(rate * (dy + d[ob + 1] - d[oa + 1] + rby - ray), PULL);
            cz += clamp(rate * (dz + d[ob + 2] - d[oa + 2] + rbz - raz), PULL);
            m = ms;
            i = is;
        }
        float mm = w.invM[a] + w.invM[b];
        float[] k = kk;
        k[0] = k[4] = k[8] = mm;
        k[1] = k[2] = k[5] = 0;
        point(ii, ka, rax, ray, raz, k);
        point(ii, kb, rbx, rby, rbz, k);
        float a11 = k[4] * k[8] - k[5] * k[5], a12 = k[2] * k[5] - k[1] * k[8], a13 = k[1] * k[5] - k[2] * k[4];
        float det = k[0] * a11 + k[1] * a12 + k[2] * a13;
        det = det > 0 ? 1 / det : 0;
        float a22 = k[0] * k[8] - k[2] * k[2], a23 = k[1] * k[2] - k[0] * k[5], a33 = k[0] * k[4] - k[1] * k[1];
        float x = -m * det * (a11 * cx + a12 * cy + a13 * cz) - i * jx, y = -m * det * (a12 * cx + a22 * cy + a23 * cz) - i * jy,
                z = -m * det * (a13 * cx + a23 * cy + a33 * cz) - i * jz;
        jx += x;
        jy += y;
        jz += z;
        push(w, x, y, z);
    }

    private final float[] kk = new float[9];

    /** K += -[r] I [r]（对称，存上三角 0 1 2 4 5 8）。 */
    private static void point(float[] i, int k, float x, float y, float z, float[] o) {
        float xx = i[k], yy = i[k + 1], zz = i[k + 2], xy = i[k + 3], xz = i[k + 4], yz = i[k + 5];
        o[0] += yy * z * z - 2 * yz * y * z + zz * y * y;
        o[1] += -xy * z * z + yz * x * z + xz * y * z - zz * x * y;
        o[2] += xy * y * z - xz * y * y - yy * x * z + yz * x * y;
        o[4] += xx * z * z - 2 * xz * x * z + zz * x * x;
        o[5] += -xx * y * z + xy * x * z + xz * x * y - yz * x * x;
        o[8] += xx * y * y - 2 * xy * x * y + yy * x * x;
    }

    private static float spin(float[] v, int oa, int ob, float x, float y, float z) {
        return (v[ob + 3] - v[oa + 3]) * x + (v[ob + 4] - v[oa + 4]) * y + (v[ob + 5] - v[oa + 5]) * z;
    }
}
