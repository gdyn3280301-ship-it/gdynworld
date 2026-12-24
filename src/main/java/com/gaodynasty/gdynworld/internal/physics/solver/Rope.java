package com.gaodynasty.gdynworld.internal.physics.solver;

/** 两点之间的距离：只限最长是绳子，上下限一样是杆，挂弹簧是弹簧，挂马达是绞盘。 */
public final class Rope extends Joint {
    private float nx, ny, nz, len;
    private final float[] s = new float[6];

    public final Drive length = new Drive() {
        @Override float weight(World w) {
            return w.invM[a] + w.invM[b] + SixAxis.one(w.invI, a * 6, s, 0, 0) + SixAxis.one(w.invI, b * 6, s, 3, 3);
        }

        @Override float rate(float[] v) {
            int p = a * 8, q = b * 8;
            return (v[q] - v[p]) * nx + (v[q + 1] - v[p + 1]) * ny + (v[q + 2] - v[p + 2]) * nz
                    + s[3] * v[q + 3] + s[4] * v[q + 4] + s[5] * v[q + 5] - s[0] * v[p + 3] - s[1] * v[p + 4] - s[2] * v[p + 5];
        }

        @Override float at() {
            return len;
        }

        @Override void push(World w, float j) {
            apply(w, nx * j, ny * j, nz * j, s[3] * j, s[4] * j, s[5] * j, s[0] * j, s[1] * j, s[2] * j);
        }
    };

    Rope(int a, int b) {
        super(a, b);
        collide = true;
    }

    @Override public float force() {
        return h == 0 ? 0 : Math.abs(length.sum()) / h;
    }

    @Override public float torque() {
        return 0;
    }

    public float length(World w) {
        apart(w);
        frame(w);
        return len;
    }

    @Override void frame(World w) {
        super.frame(w);
        float[] d = w.dlt;
        int oa = a * 8, ob = b * 8;
        float x = dx + d[ob] - d[oa] + rbx - rax, y = dy + d[ob + 1] - d[oa + 1] + rby - ray, z = dz + d[ob + 2] - d[oa + 2] + rbz - raz;
        len = (float) Math.sqrt(x * x + y * y + z * z);
        if (len > 1e-4F) { nx = x / len; ny = y / len; nz = z / len; }
        else { nx = nz = 0; ny = 1; }
        s[0] = ray * nz - raz * ny; s[1] = raz * nx - rax * nz; s[2] = rax * ny - ray * nx;
        s[3] = rby * nz - rbz * ny; s[4] = rbz * nx - rbx * nz; s[5] = rbx * ny - rby * nx;
    }

    @Override void prepare(World w, float h) {
        super.prepare(w, h);
        length.prepare(h);
    }

    @Override void warm(World w) {
        frame(w);
        length.push(w, length.sum());
    }

    @Override void solve(World w, float invH, boolean bias) {
        frame(w);
        if (length.on()) length.solve(this, w, invH, bias);
    }
}
