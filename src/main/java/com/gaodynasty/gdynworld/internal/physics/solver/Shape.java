package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.Arrays;

/**
 * 一个物体的碰撞形状：一组散盒子（模型零件、半砖楼梯），加上任意几张方块位图（各自摆在物体的哪里、转成什么样）。
 * 用建形状时的坐标往里加，{@link #seal} 以后换成相对质心的，朝向按物体自己的轴。
 */
public final class Shape {
    private static final Part[] NONE = {};

    /** 物体上的一片方块。 */
    static final class Part {
        final Grid grid;
        /** 第 (0,0,0) 格的角在哪（建形状时的坐标）。 */
        final double[] at;
        /** 行优先 3×3，null = 和物体对齐。 */
        final float[] rot;
        int version;

        Part(Grid grid, double[] at, float[] rot) {
            this.grid = grid;
            this.at = at;
            this.rot = rot;
        }
    }

    /** 前 {@code solo} 个是散盒子，后面是各片方块合并出来的。 */
    int n, solo;
    float[] center = new float[3], half = new float[3];
    /** 每个盒子自己的旋转（9 个数），null = 都和物体对齐。 */
    float[] rot;
    /** 不是盒子的散件，没有是 null；{@code half} 是它的包围盒。 */
    Form[] forms;
    /** 散件各面的材质，都没写是 null。 */
    private Skin[] skins;
    /** 圆的东西滚起来的阻力臂，0 = 没有圆的。 */
    float roll;
    /** 每个盒子哪几面被方块盖住，没有方块片是 null。 */
    int[] covered;
    Part[] parts = NONE;
    /** 质心在建形状时的坐标里的位置。 */
    final double[] com = new double[3];
    double mass;
    public final double[] inertia = new double[6];
    float thin, radius, sweepThin;
    /** 物体坐标里的包围盒。 */
    final float[] lo = new float[3], hi = new float[3];

    // 散盒子的原始数据：中心，和绕原点的质量矩
    private double[] raw = new double[3];
    private double looseMass;
    private final double[] looseMoment = new double[3], looseInertia = new double[6];

    public static Shape box(double hx, double hy, double hz, double mass) {
        return new Shape().add(0, 0, 0, hx, hy, hz, null, mass).seal();
    }

    public static Shape compound() {
        return new Shape();
    }

    public static Shape grid(Grid g) {
        return new Shape().grid(g, 0, 0, 0, null).seal();
    }

    /** 加一个盒子（{@code rot} 行优先 3×3，可空）。加完调 {@link #seal}。 */
    public Shape add(double x, double y, double z, double hx, double hy, double hz, float[] rot, double m) {
        room(n + 1, rot != null);
        if (this.rot != null) turn(n, rot);
        raw[n * 3] = x; raw[n * 3 + 1] = y; raw[n * 3 + 2] = z;
        half[n * 3] = (float) hx; half[n * 3 + 1] = (float) hy; half[n * 3 + 2] = (float) hz;
        // 惯量先绕原点累加，seal 时移到质心
        double[] own = {m / 3 * (hy * hy + hz * hz), m / 3 * (hx * hx + hz * hz), m / 3 * (hx * hx + hy * hy), 0, 0, 0};
        gather(looseInertia, looseMoment, own, rot, m, x, y, z);
        looseMass += m;
        solo = ++n;
        return this;
    }

    /** 加一个球、胶囊或凸包，(x,y,z) 是它自己的原点（包围盒中心）。 */
    public Shape add(double x, double y, double z, Form f, float[] rot, double m) {
        room(n + 1, rot != null);
        if (this.rot != null) turn(n, rot);
        if (forms == null) forms = new Form[4];
        if (forms.length <= n) forms = Arrays.copyOf(forms, n * 2);
        forms[n] = f;
        raw[n * 3] = x; raw[n * 3 + 1] = y; raw[n * 3 + 2] = z;
        System.arraycopy(f.half, 0, half, n * 3, 3);
        double[] own = f.inertia.clone(), c = f.middle;
        for (int k = 0; k < 6; k++) own[k] *= m;
        double cx = c[0], cy = c[1], cz = c[2];
        if (rot != null) {
            cx = rot[0] * c[0] + rot[1] * c[1] + rot[2] * c[2];
            cy = rot[3] * c[0] + rot[4] * c[1] + rot[5] * c[2];
            cz = rot[6] * c[0] + rot[7] * c[1] + rot[8] * c[2];
        }
        gather(looseInertia, looseMoment, own, rot, m, x + cx, y + cy, z + cz);
        looseMass += m;
        solo = ++n;
        roll = Math.max(roll, f.round);
        return this;
    }

    /** 刚加进来的那一个散件各面的材质，null = 用整个物体的。 */
    public Shape skin(Skin s) {
        if (s == null) return this;
        if (skins == null) skins = new Skin[solo + 4];
        if (skins.length < solo) skins = Arrays.copyOf(skins, solo * 2);
        skins[solo - 1] = s;
        return this;
    }

    /** 有没有哪一块的材质和整个物体不一样。 */
    boolean surfaced() {
        if (skins != null) return true;
        for (Part p : parts) if (p.grid.surfaced) return true;
        return false;
    }

    /**
     * 表面上这一点（相对质心，物体的轴）是什么材质，n 朝外。写进 out：摩擦、弹性，-1 = 用整个物体的。
     */
    void touch(float x, float y, float z, float nx, float ny, float nz, float[] out) {
        out[0] = out[1] = -1;
        double px = x - nx * IN + com[0], py = y - ny * IN + com[1], pz = z - nz * IN + com[2];
        for (Part p : parts) {
            if (!p.grid.surfaced) continue;
            double a = px - p.at[0], b = py - p.at[1], c = pz - p.at[2];
            float[] r = p.rot;
            double u = r == null ? a : r[0] * a + r[3] * b + r[6] * c, v = r == null ? b : r[1] * a + r[4] * b + r[7] * c, w = r == null ? c : r[2] * a + r[5] * b + r[8] * c;
            // 接触点多半正好在角上，取整会取到外面那一格，往八个方向各挪一点找
            for (int k = -1; k < 8; k++) {
                int gx = (int) Math.floor(k < 0 ? u : u + ((k & 1) == 0 ? IN : -IN)), gy = (int) Math.floor(k < 0 ? v : v + ((k & 2) == 0 ? IN : -IN)), gz = (int) Math.floor(k < 0 ? w : w + ((k & 4) == 0 ? IN : -IN));
                if (!p.grid.solid(gx, gy, gz)) continue;
                out[0] = p.grid.friction(gx, gy, gz);
                out[1] = p.grid.bounce(gx, gy, gz);
                return;
            }
        }
        if (skins == null) return;
        int best = -1, side = 0;
        float near = 0.1F;   // 比这还远的是碰在方块片上
        for (int i = 0; i < solo; i++) {
            float a = (float) (px - raw[i * 3]), b = (float) (py - raw[i * 3 + 1]), c = (float) (pz - raw[i * 3 + 2]), u = nx, v = ny, w = nz;
            if (rot != null) {
                int o = i * 9;
                float s = a, t = b;
                a = rot[o] * s + rot[o + 3] * t + rot[o + 6] * c;
                b = rot[o + 1] * s + rot[o + 4] * t + rot[o + 7] * c;
                c = rot[o + 2] * s + rot[o + 5] * t + rot[o + 8] * c;
                u = rot[o] * nx + rot[o + 3] * ny + rot[o + 6] * nz;
                v = rot[o + 1] * nx + rot[o + 4] * ny + rot[o + 7] * nz;
                w = rot[o + 2] * nx + rot[o + 5] * ny + rot[o + 8] * nz;
            }
            float d = Math.max(Math.abs(a) - half[i * 3], Math.max(Math.abs(b) - half[i * 3 + 1], Math.abs(c) - half[i * 3 + 2]));
            if (d >= near) continue;
            near = d;
            best = i;
            float au = Math.abs(u), av = Math.abs(v), aw = Math.abs(w);
            side = au >= av && au >= aw ? u < 0 ? 0 : 1 : av >= aw ? v < 0 ? 2 : 3 : w < 0 ? 4 : 5;
        }
        if (best < 0 || best >= skins.length || skins[best] == null) return;
        out[0] = skins[best].friction(side);
        out[1] = skins[best].bounce();
    }

    /** Probe a body-local contact against the occupied cells, including corner contacts. */
    void press(Pressure pressure, int first, int second, int offset, int point, int manifold,
               float x, float y, float z, float nx, float ny, float nz) {
        double px = x - nx * IN + com[0], py = y - ny * IN + com[1], pz = z - nz * IN + com[2];
        for (Part p : parts) {
            if (p.grid.owner == null) continue;
            double a = px - p.at[0], b = py - p.at[1], c = pz - p.at[2];
            float[] r = p.rot;
            double u = r == null ? a : r[0] * a + r[3] * b + r[6] * c, v = r == null ? b : r[1] * a + r[4] * b + r[7] * c, w = r == null ? c : r[2] * a + r[5] * b + r[8] * c;
            // 接触点多半正好在角上，取整会取到外面那一格，往八个方向各挪一点找
            for (int k = -1; k < 8; k++) {
                int gx = (int) Math.floor(k < 0 ? u : u + ((k & 1) == 0 ? IN : -IN)), gy = (int) Math.floor(k < 0 ? v : v + ((k & 2) == 0 ? IN : -IN)), gz = (int) Math.floor(k < 0 ? w : w + ((k & 4) == 0 ? IN : -IN));
                if (!p.grid.solid(gx, gy, gz)) continue;
                pressure.pair(p.grid,gx,gy,gz,first,second,offset,point,manifold);
                return;
            }
        }
    }

    /** 往里探多深去认是哪一块；地毯只有 0.06 厚，不能探穿。 */
    private static final float IN = 0.03F;

    Form form(int i) {
        return forms == null || i >= forms.length || i >= solo ? null : forms[i];
    }

    /** 加一片方块。位图以后改了，下一步开始时自己重算。 */
    public Shape grid(Grid g, double x, double y, double z, float[] rot) {
        parts = Arrays.copyOf(parts, parts.length + 1);
        parts[parts.length - 1] = new Part(g, new double[]{x, y, z}, rot);
        return this;
    }

    private void room(int count, boolean turned) {
        if (raw.length < count * 3) raw = Arrays.copyOf(raw, Math.max(count, n * 2) * 3);
        if (center.length < count * 3) {
            center = Arrays.copyOf(center, Math.max(count, n * 2) * 3);
            half = Arrays.copyOf(half, center.length);
        }
        if (rot == null && !turned) return;
        int had = rot == null ? 0 : n;
        if (rot == null) rot = new float[center.length * 3];
        else if (rot.length < count * 9) rot = Arrays.copyOf(rot, center.length * 3);
        for (int i = had; i < n; i++) turn(i, null);
    }

    private void turn(int i, float[] r) {
        if (r != null) System.arraycopy(r, 0, rot, i * 9, 9);
        else {
            Arrays.fill(rot, i * 9, i * 9 + 9, 0);
            rot[i * 9] = rot[i * 9 + 4] = rot[i * 9 + 8] = 1;
        }
    }

    /** 把一块（绕自己质心的惯量 own、朝向 rot、质量、质心位置）累加到绕原点的总和里。 */
    private static void gather(double[] inertia, double[] moment, double[] own, float[] r, double m, double x, double y, double z) {
        if (r == null) for (int k = 0; k < 6; k++) inertia[k] += own[k];
        else {
            double[] t = {own[0], own[3], own[4], own[3], own[1], own[5], own[4], own[5], own[2]};
            int[] row = {0, 1, 2, 0, 0, 1}, col = {0, 1, 2, 1, 2, 2};
            for (int k = 0; k < 6; k++) {
                double sum = 0;
                for (int a = 0; a < 3; a++) for (int b = 0; b < 3; b++) sum += (double) r[row[k] * 3 + a] * t[a * 3 + b] * r[col[k] * 3 + b];
                inertia[k] += sum;
            }
        }
        inertia[0] += m * (y * y + z * z); inertia[1] += m * (x * x + z * z); inertia[2] += m * (x * x + y * y);
        inertia[3] -= m * x * y; inertia[4] -= m * x * z; inertia[5] -= m * y * z;
        moment[0] += m * x; moment[1] += m * y; moment[2] += m * z;
    }

    public Shape seal() {
        for (Part p : parts) {
            p.version = p.grid.version;
            p.grid.merge();
        }
        mass = looseMass;
        System.arraycopy(looseMoment, 0, com, 0, 3);
        System.arraycopy(looseInertia, 0, inertia, 0, 6);
        double[] c = new double[3], own = new double[6];
        for (Part p : parts) {
            double m = p.grid.mass();
            if (!(m > 0)) continue;
            p.grid.massData(c, own);
            double[] w = place(p, c[0], c[1], c[2]);
            gather(inertia, com, own, p.rot, m, w[0], w[1], w[2]);
            mass += m;
        }
        double x = com[0] /= mass, y = com[1] /= mass, z = com[2] /= mass;
        inertia[0] -= mass * (y * y + z * z); inertia[1] -= mass * (x * x + z * z); inertia[2] -= mass * (x * x + y * y);
        inertia[3] += mass * x * y; inertia[4] += mass * x * z; inertia[5] += mass * y * z;

        n = solo;
        for (int i = 0; i < n * 3; i++) center[i] = (float) (raw[i] - com[i % 3]);
        if (parts.length > 0) {
            int k = n;
            boolean turned = false;
            for (Part p : parts) {
                turned |= p.rot != null;
                for (Grid.Section s : p.grid.parts()) k += s.covered.length;
            }
            room(k, turned);
            if (covered == null || covered.length < k) covered = new int[k + k / 4 + 1];
            Arrays.fill(covered, 0, n, 0);
            for (Part p : parts) for (Grid.Section s : p.grid.parts()) for (int i = 0; i < s.covered.length; i++) {
                if (s.covered[i] == 63) continue;   // 整个埋在里面的不参与碰撞
                int o = i * 6;
                double[] w = place(p, (s.boxes[o] + s.boxes[o + 3]) * 0.5, (s.boxes[o + 1] + s.boxes[o + 4]) * 0.5, (s.boxes[o + 2] + s.boxes[o + 5]) * 0.5);
                for (int d = 0; d < 3; d++) {
                    center[n * 3 + d] = (float) (w[d] - com[d]);
                    half[n * 3 + d] = (s.boxes[o + 3 + d] - s.boxes[o + d]) * 0.5F;
                }
                if (rot != null) turn(n, p.rot);
                covered[n++] = s.covered[i];
            }
        }
        measure();
        return this;
    }

    /** 片里的坐标换成建形状时的坐标。 */
    private static double[] place(Part p, double x, double y, double z) {
        float[] r = p.rot;
        if (r == null) return new double[]{p.at[0] + x, p.at[1] + y, p.at[2] + z};
        return new double[]{p.at[0] + r[0] * x + r[1] * y + r[2] * z, p.at[1] + r[3] * x + r[4] * y + r[5] * z, p.at[2] + r[6] * x + r[7] * y + r[8] * z};
    }

    /** 质心相对建形状时的原点（方块船是格子坐标）。 */
    public double[] centerOfMass() {
        return com.clone();
    }

    public double mass() {
        return mass;
    }

    /** 方块改过以后重取盒子和质量，返回有没有变。 */
    boolean refresh() {
        for (Part p : parts) if (p.version != p.grid.version) {
            seal();
            return true;
        }
        return false;
    }

    private void measure() {
        thin = Float.MAX_VALUE;
        radius = 0;
        Arrays.fill(lo, Float.MAX_VALUE);
        Arrays.fill(hi, -Float.MAX_VALUE);
        for (int i = 0; i < n; i++) {
            Form f = form(i);
            float a = half[i * 3], b = half[i * 3 + 1], c = half[i * 3 + 2];
            if (i < solo) thin = Math.min(thin, Math.min(a, Math.min(b, c)));
            for (int d = 0; d < 3; d++) {
                float e = half[i * 3 + d];
                if (rot != null) e = Math.abs(rot[i * 9 + d * 3]) * a + Math.abs(rot[i * 9 + d * 3 + 1]) * b + Math.abs(rot[i * 9 + d * 3 + 2]) * c;
                lo[d] = Math.min(lo[d], center[i * 3 + d] - e);
                hi[d] = Math.max(hi[d], center[i * 3 + d] + e);
            }
            float x = Math.abs(center[i * 3]), y = Math.abs(center[i * 3 + 1]), z = Math.abs(center[i * 3 + 2]), h = f != null && f.v.length == 3 ? f.round : (float) Math.sqrt(a * a + b * b + c * c);
            radius = Math.max(radius, rot == null ? (float) Math.sqrt((x + a) * (x + a) + (y + b) * (y + b) + (z + c) * (z + c))
                    : (float) Math.sqrt(x * x + y * y + z * z) + h);
        }
        // 有方块的按半格算，甲板上一张地毯不该让整艘船变成薄片
        // Block grids keep their coarse margin. An explicitly authored thin blade on a grid
        // must still participate in narrow-phase CCD at its own thickness.
        sweepThin=Math.max(.00025F,Math.min(thin,parts.length>0 ? .5F : Float.MAX_VALUE));
        if (parts.length > 0) thin = Math.max(0.1F, Math.min(0.5F, thin));
    }
}
