package com.gaodynasty.gdynworld.internal.physics.solver;

/**
 * 窄相：盒子对盒子、盒子对方块位图。每个线程一份，全部用单精度的相对坐标算。
 * 结果按法线归组，每组最多留 4 个点（{@link #groups}）。法线从 A 指向 B，点相对 A 的质心、朝向按世界轴。
 */
final class Collide {
    static final int MAX_GROUPS = 6, CAP = 48;
    /** 选面时偏向面接触，避免面和棱来回跳。 */
    private static final float PREFER = 0.008F;

    // ---- 输出 ----
    int groups;
    final boolean[] medium = new boolean[MAX_GROUPS];
    private boolean emittingMedium;
    final int[] count = new int[MAX_GROUPS];
    final float[] gn = new float[MAX_GROUPS * 3];
    final float[] gp = new float[MAX_GROUPS * CAP * 4];   // x y z 间距

    // ---- 一次盒对盒的输入：A 在 B 的坐标系里 ----
    private final float[] r = new float[9], ha = new float[3], hb = new float[3], t = new float[3];
    private int coveredA, coveredB;
    private float margin;
    // 一次盒对盒的输出（B 的坐标系）
    private int points;
    private static final int MOST = 64;
    private final float[] p = new float[MOST * 4], n = new float[3];
    private boolean faceOfB;
    float deepest;
    float skipYieldForce;
    private float[] poly = new float[(Form.MAX_POINTS * 2 + 8) * 3], clip = new float[poly.length];
    private final long[] rows = new long[66 * 66];

    void begin() {
        groups = 0;
        deepest = Float.MAX_VALUE;
        skipYieldForce = 0;
    }

    /** B 坐标系里的方向 n（A→B）能不能用：两边朝向对方的那几面都得露在外面。 */
    private boolean allowed(float x, float y, float z) {
        if (coveredB != 0) {
            if (x > 0.02F && (coveredB & 1) != 0 || x < -0.02F && (coveredB & 2) != 0) return false;
            if (y > 0.02F && (coveredB & 4) != 0 || y < -0.02F && (coveredB & 8) != 0) return false;
            if (z > 0.02F && (coveredB & 16) != 0 || z < -0.02F && (coveredB & 32) != 0) return false;
        }
        if (coveredA != 0) {
            for (int j = 0; j < 3; j++) {
                float m = r[j] * x + r[3 + j] * y + r[6 + j] * z;
                if (m < -0.02F && (coveredA >> j * 2 & 1) != 0 || m > 0.02F && (coveredA >> j * 2 & 2) != 0) return false;
            }
        }
        return true;
    }

    private float bx, by, bz, best;

    private void axis(float x, float y, float z) {
        float ra = ha[0] * Math.abs(r[0] * x + r[3] * y + r[6] * z) + ha[1] * Math.abs(r[1] * x + r[4] * y + r[7] * z)
                + ha[2] * Math.abs(r[2] * x + r[5] * y + r[8] * z);
        float rb = hb[0] * Math.abs(x) + hb[1] * Math.abs(y) + hb[2] * Math.abs(z);
        float d = -(t[0] * x + t[1] * y + t[2] * z);
        separated |= Math.abs(d) - ra - rb > margin;
        float s = d - ra - rb;
        if (s > best && allowed(x, y, z)) {
            best = s; bx = x; by = y; bz = z;
        }
        s = -d - ra - rb;
        if (s > best && allowed(-x, -y, -z)) {
            best = s; bx = -x; by = -y; bz = -z;
        }
    }

    private boolean separated;

    /** 分离轴加裁剪。输入在 r、ha、hb、t 里，输出 points、p、n。 */
    private void boxBox() {
        points = 0;
        separated = false;
        best = -Float.MAX_VALUE;
        axis(1, 0, 0);
        axis(0, 1, 0);
        axis(0, 0, 1);
        if (separated) return;
        float sb = best, nbx = bx, nby = by, nbz = bz;
        best = -Float.MAX_VALUE;
        for (int j = 0; j < 3; j++) axis(r[j], r[3 + j], r[6 + j]);
        if (separated) return;
        float sa = best, nax = bx, nay = by, naz = bz;
        best = -Float.MAX_VALUE;
        int ei = -1, ej = -1;
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
            float ax = r[j], ay = r[3 + j], az = r[6 + j], x, y, z;
            if (i == 0) { x = 0; y = -az; z = ay; }
            else if (i == 1) { x = az; y = 0; z = -ax; }
            else { x = -ay; y = ax; z = 0; }
            float l = x * x + y * y + z * z;
            if (l < 1e-4F) continue;
            l = 1 / (float) Math.sqrt(l);
            float before = best;
            axis(x * l, y * l, z * l);
            if (separated) return;
            if (best > before) { ei = i; ej = j; }
        }
        float face = Math.max(sa, sb);
        if (ei >= 0 && best > face + PREFER) {
            edge(ei, ej);
            return;
        }
        if (face == -Float.MAX_VALUE) return;
        faceOfB = sb + PREFER >= sa;
        if (faceOfB) {
            n[0] = nbx; n[1] = nby; n[2] = nbz;
            faceB();
        } else {
            n[0] = nax; n[1] = nay; n[2] = naz;
            faceA();
        }
    }

    private void edge(int i, int j) {
        faceOfB = false;
        n[0] = bx; n[1] = by; n[2] = bz;
        float px = t[0], py = t[1], pz = t[2];
        for (int k = 0; k < 3; k++) if (k != j) {
            float d = r[k] * bx + r[3 + k] * by + r[6 + k] * bz, s = d > 0 ? ha[k] : -ha[k];
            px += r[k] * s; py += r[3 + k] * s; pz += r[6 + k] * s;
        }
        float qx = i == 0 ? 0 : bx > 0 ? -hb[0] : hb[0], qy = i == 1 ? 0 : by > 0 ? -hb[1] : hb[1], qz = i == 2 ? 0 : bz > 0 ? -hb[2] : hb[2];
        float ux = r[j], uy = r[3 + j], uz = r[6 + j];
        float wx = px - qx, wy = py - qy, wz = pz - qz;
        float b = i == 0 ? ux : i == 1 ? uy : uz, d = ux * wx + uy * wy + uz * wz, e = i == 0 ? wx : i == 1 ? wy : wz, den = 1 - b * b;
        float s = Math.max(-ha[j], Math.min(ha[j], (b * e - d) / den)), v = Math.max(-hb[i], Math.min(hb[i], (e - b * d) / den));
        px += ux * s; py += uy * s; pz += uz * s;
        if (i == 0) qx += v; else if (i == 1) qy += v; else qz += v;
        put((px + qx) * 0.5F, (py + qy) * 0.5F, (pz + qz) * 0.5F, best);
    }

    private void put(float x, float y, float z, float s) {
        if (points == MOST) return;
        int o = points++ * 4;
        p[o] = x; p[o + 1] = y; p[o + 2] = z; p[o + 3] = s;
    }

    /** B 的面当参考面，裁 A 上最正对的面。 */
    private void faceB() {
        int k = Math.abs(n[0]) > 0.5F ? 0 : Math.abs(n[1]) > 0.5F ? 1 : 2;
        int inc = 0;
        float bd = 0;
        for (int j = 0; j < 3; j++) {
            float d = r[j] * n[0] + r[3 + j] * n[1] + r[6 + j] * n[2];
            if (Math.abs(d) > Math.abs(bd)) { bd = d; inc = j; }
        }
        float sg = bd > 0 ? 1 : -1;   // A 朝着 B 的那一面
        int u = (inc + 1) % 3, v = (inc + 2) % 3;
        for (int c = 0; c < 4; c++) {
            float su = c == 0 || c == 3 ? ha[u] : -ha[u], sv = c < 2 ? ha[v] : -ha[v];
            for (int d = 0; d < 3; d++) poly[c * 3 + d] = t[d] + r[d * 3 + inc] * sg * ha[inc] + r[d * 3 + u] * su + r[d * 3 + v] * sv;
        }
        int m = 4, a = (k + 1) % 3, b = (k + 2) % 3;
        m = cut(m, a, hb[a], 1);
        m = cut(m, a, hb[a], -1);
        m = cut(m, b, hb[b], 1);
        m = cut(m, b, hb[b], -1);
        for (int i = 0; i < m; i++) {
            float x = poly[i * 3], y = poly[i * 3 + 1], z = poly[i * 3 + 2];
            float s = -(x * n[0] + y * n[1] + z * n[2]) - hb[k];
            if (s <= margin) put(x + n[0] * s * 0.5F, y + n[1] * s * 0.5F, z + n[2] * s * 0.5F, s);
        }
    }

    /** 用轴向平面 sign*x[a] <= h 裁多边形。 */
    private int cut(int m, int a, float h, float sign) {
        int o = 0;
        for (int i = 0; i < m; i++) {
            int j = i + 1 == m ? 0 : i + 1;
            float di = sign * poly[i * 3 + a] - h, dj = sign * poly[j * 3 + a] - h;
            if (di <= 0) {
                clip[o * 3] = poly[i * 3]; clip[o * 3 + 1] = poly[i * 3 + 1]; clip[o++ * 3 + 2] = poly[i * 3 + 2];
            }
            if (di < 0 && dj > 0 || di > 0 && dj < 0) {
                float f = di / (di - dj);
                for (int d = 0; d < 3; d++) clip[o * 3 + d] = poly[i * 3 + d] + (poly[j * 3 + d] - poly[i * 3 + d]) * f;
                o++;
            }
        }
        float[] s = poly;
        poly = clip;
        clip = s;
        return o;
    }

    /** A 的面当参考面：换到 A 的坐标系里裁 B 的面，再换回来。 */
    private void faceA() {
        float lx = r[0] * n[0] + r[3] * n[1] + r[6] * n[2], ly = r[1] * n[0] + r[4] * n[1] + r[7] * n[2], lz = r[2] * n[0] + r[5] * n[1] + r[8] * n[2];
        int k = Math.abs(lx) > 0.5F ? 0 : Math.abs(ly) > 0.5F ? 1 : 2;
        int inc = Math.abs(n[0]) >= Math.abs(n[1]) ? Math.abs(n[0]) >= Math.abs(n[2]) ? 0 : 2 : Math.abs(n[1]) >= Math.abs(n[2]) ? 1 : 2;
        float sg = n[inc] > 0 ? -1 : 1;
        int u = (inc + 1) % 3, v = (inc + 2) % 3;
        for (int c = 0; c < 4; c++) {
            float[] q = q3;
            q[inc] = sg * hb[inc] - t[inc];
            q[u] = (c == 0 || c == 3 ? hb[u] : -hb[u]) - t[u];
            q[v] = (c < 2 ? hb[v] : -hb[v]) - t[v];
            for (int j = 0; j < 3; j++) poly[c * 3 + j] = r[j] * q[0] + r[3 + j] * q[1] + r[6 + j] * q[2];
        }
        int m = 4, a = (k + 1) % 3, b = (k + 2) % 3;
        m = cut(m, a, ha[a], 1);
        m = cut(m, a, ha[a], -1);
        m = cut(m, b, ha[b], 1);
        m = cut(m, b, ha[b], -1);
        for (int i = 0; i < m; i++) {
            float x = poly[i * 3], y = poly[i * 3 + 1], z = poly[i * 3 + 2];
            float s = x * lx + y * ly + z * lz - ha[k];
            if (s > margin) continue;
            x -= lx * s * 0.5F; y -= ly * s * 0.5F; z -= lz * s * 0.5F;
            put(t[0] + r[0] * x + r[1] * y + r[2] * z, t[1] + r[3] * x + r[4] * y + r[5] * z, t[2] + r[6] * x + r[7] * y + r[8] * z, s);
        }
    }

    private final float[] q3 = new float[3];

    /** 把这次的点（B 坐标系，原点在 (ox,oy,oz) 相对 A 质心）按世界轴归进组。 */
    private void emit(float[] wb, float ox, float oy, float oz) {
        if (points == 0) return;
        float x = wb[0] * n[0] + wb[1] * n[1] + wb[2] * n[2], y = wb[3] * n[0] + wb[4] * n[1] + wb[5] * n[2], z = wb[6] * n[0] + wb[7] * n[1] + wb[8] * n[2];
        int g = -1;
        float near = -2;
        for (int i = 0; i < groups; i++) {
            if (medium[i] != emittingMedium) continue;
            float d = gn[i * 3] * x + gn[i * 3 + 1] * y + gn[i * 3 + 2] * z;
            if (d > near) { near = d; g = i; }
        }
        if (near < 0.98F && groups < MAX_GROUPS) {
            g = groups++;
            medium[g] = emittingMedium;
            count[g] = 0;
            gn[g * 3] = x; gn[g * 3 + 1] = y; gn[g * 3 + 2] = z;
        }
        if (g < 0 && !emittingMedium) {
            // Rigid support wins if the manifold budget is exhausted.
            g = groups - 1;
            medium[g] = false;
            count[g] = 0;
            gn[g*3] = x; gn[g*3+1] = y; gn[g*3+2] = z;
        }
        if (g < 0 || near < 0.7F && g < groups - 1) return;   // 组满了又差太远
        for (int i = 0; i < points; i++) {
            int o = i * 4;
            float a = p[o], b = p[o + 1], c = p[o + 2];
            float gx = wb[0] * a + wb[1] * b + wb[2] * c + ox, gy = wb[3] * a + wb[4] * b + wb[5] * c + oy, gz = wb[6] * a + wb[7] * b + wb[8] * c + oz;
            if (halved && hide(g, gx, gy, gz, p[o + 3])) continue;
            if (count[g] == CAP) reduce(g);
            int q = (g * CAP + count[g]++) * 4;
            gp[q] = gx;
            gp[q + 1] = gy;
            gp[q + 2] = gz;
            gp[q + 3] = p[o + 3];
            deepest = Math.min(deepest, p[o + 3]);
        }
    }

    // ---- 隔着门的一半 ----

    private boolean halved;
    private final Cut[] cuts = new Cut[2];
    /** 门中间相对 A 质心。 */
    private final float[] mid = new float[6];
    /** 门面后面的点：位置、间距、哪一组、被哪扇门藏起来的。 */
    private final float[] lost = new float[64 * 6];
    private int losts;

    void cut(Cut a, Cut b, double[] at) {
        halved = a != null || b != null;
        if (!halved) return;
        cuts[0] = a;
        cuts[1] = b;
        losts = 0;
        for (int k = 0; k < 2; k++) if (cuts[k] != null) {
            mid[k * 3] = (float) (cuts[k].x - at[0]);
            mid[k * 3 + 1] = (float) (cuts[k].y - at[1]);
            mid[k * 3 + 2] = (float) (cuts[k].z - at[2]);
        }
    }

    /** 点或者它压着的那个面在门后面，就不算碰着。 */
    private boolean hide(int g, float x, float y, float z, float gap) {
        for (int k = 0; k < 2; k++) {
            Cut c = cuts[k];
            if (c == null) continue;
            float a = x - mid[k * 3], b = y - mid[k * 3 + 1], d = z - mid[k * 3 + 2];
            float lean = Math.abs(gn[g * 3] * c.nx + gn[g * 3 + 1] * c.ny + gn[g * 3 + 2] * c.nz) * Math.abs(gap);
            if (c.front(a, b, d) - lean >= Cut.FLUSH || !c.within(a, b, d)) continue;
            if (losts < 64) {
                int o = losts++ * 6;
                lost[o] = x; lost[o + 1] = y; lost[o + 2] = z; lost[o + 3] = gap; lost[o + 4] = g; lost[o + 5] = k;
            }
            return true;
        }
        return false;
    }

    /** 接触面被门面切开：从前面的点走到后面的点，正好在门面上的地方补一个，不然半截搭在地上的会以为门槛那头悬空。 */
    private void sill() {
        for (int g = 0; g < groups; g++) {
            int own = count[g];
            for (int i = 0; i < losts; i++) {
                int o = i * 6, k = (int) lost[o + 5] * 3;
                if ((int) lost[o + 4] != g) continue;
                Cut c = cuts[k / 3];
                float behind = c.front(lost[o] - mid[k], lost[o + 1] - mid[k + 1], lost[o + 2] - mid[k + 2]);
                if (behind >= 0) continue;
                for (int j = 0; j < own && count[g] < CAP; j++) {
                    int v = (g * CAP + j) * 4;
                    float ahead = c.front(gp[v] - mid[k], gp[v + 1] - mid[k + 1], gp[v + 2] - mid[k + 2]);
                    if (ahead <= Cut.FLUSH) continue;
                    float t = ahead / (ahead - behind);
                    int w = (g * CAP + count[g]++) * 4;
                    for (int d = 0; d < 4; d++) gp[w + d] = gp[v + d] + (lost[o + d] - gp[v + d]) * t;
                }
            }
        }
    }

    void finish() {
        if (halved && losts > 0) sill();
        for (int g = 0; g < groups; g++) if (count[g] > 4) reduce(g);
    }

    /** 留 4 个：最深的（差不多深时取固定方向最靠边的，免得来回换）、离它最远的、离这条线最远的、另一侧最远的。 */
    private void reduce(int g) {
        int base = g * CAP * 4, c = count[g];
        float nx = gn[g * 3], ny = gn[g * 3 + 1], nz = gn[g * 3 + 2];
        float min = Float.MAX_VALUE;
        for (int i = 0; i < c; i++) min = Math.min(min, gp[base + i * 4 + 3]);
        int i0 = 0, i1 = 0, i2 = -1, i3 = -1;
        float w = -Float.MAX_VALUE;
        for (int i = 0; i < c; i++) {
            int o = base + i * 4;
            float v = gp[o] * 0.7F + gp[o + 1] * 0.31F + gp[o + 2] * 0.64F;
            if (gp[o + 3] <= min + 0.005F && v > w) { w = v; i0 = i; }
        }
        float ax = gp[base + i0 * 4], ay = gp[base + i0 * 4 + 1], az = gp[base + i0 * 4 + 2];
        w = -1;
        for (int i = 0; i < c; i++) {
            float x = gp[base + i * 4] - ax, y = gp[base + i * 4 + 1] - ay, z = gp[base + i * 4 + 2] - az, v = x * x + y * y + z * z;
            if (v > w) { w = v; i1 = i; }
        }
        float ex = gp[base + i1 * 4] - ax, ey = gp[base + i1 * 4 + 1] - ay, ez = gp[base + i1 * 4 + 2] - az;
        float px = ey * nz - ez * ny, py = ez * nx - ex * nz, pz = ex * ny - ey * nx, hi = 1e-6F, lo = -1e-6F;
        for (int i = 0; i < c; i++) {
            float v = (gp[base + i * 4] - ax) * px + (gp[base + i * 4 + 1] - ay) * py + (gp[base + i * 4 + 2] - az) * pz;
            if (v > hi) { hi = v; i2 = i; }
            if (v < lo) { lo = v; i3 = i; }
        }
        int k = 0;
        k = keep(base, k, i0);
        if (w > 1e-8F) k = keep(base, k, i1);
        if (i2 >= 0) k = keep(base, k, i2);
        if (i3 >= 0) k = keep(base, k, i3);
        System.arraycopy(kept, 0, gp, base, k * 4);
        count[g] = k;
    }

    private final float[] kept = new float[16];

    private int keep(int base, int k, int i) {
        System.arraycopy(gp, base + i * 4, kept, k * 4, 4);
        return k + 1;
    }

    // ---- 两个入口 ----

    /** 有一边不是盒子。参数同 {@link #boxes}，{@code fa} / {@code fb} 是 null 的那边是盒子。 */
    void solids(float[] wa, float ax, float ay, float az, float[] half, int ho, Form fa, int covA,
                float[] wb, float cx, float cy, float cz, float[] halfB, int hbo, Form fb, int covB, float margin) {
        this.margin = margin;
        // 总在盒子那一边的坐标系里算，盖住的面才好判断
        boolean flip = fb != null && fa == null;
        if (flip) {
            float[] w = wa; wa = wb; wb = w;
            float x = ax, y = ay, z = az; ax = cx; ay = cy; az = cz; cx = x; cy = y; cz = z;
            w = half; half = halfB; halfB = w;
            int i = ho; ho = hbo; hbo = i;
            Form f = fa; fa = fb; fb = f;
            covB = covA;
        }
        coveredA = 0;
        coveredB = covB;
        relative(wa, wb);
        System.arraycopy(half, ho, ha, 0, 3);
        System.arraycopy(halfB, hbo, hb, 0, 3);
        float x = ax - cx, y = ay - cy, z = az - cz;
        for (int i = 0; i < 3; i++) t[i] = wb[i] * x + wb[3 + i] * y + wb[6 + i] * z;
        convex(fa, fb);
        if (flip) for (int i = 0; i < 3; i++) n[i] = -n[i];
        emit(wb, cx, cy, cz);
    }

    /**
     * 盒子对盒子。{@code wa} / {@code wb} 是两个盒子到世界的旋转，(ax,ay,az) 是盒 A 中心相对 A 质心，
     * (cx,cy,cz) 是盒 B 中心相对 A 质心。
     */
    // Per-worker scratch. One shared frame followed by half extents, offset,
    // covered faces, selected feature and normal for each candidate.
    java.lang.invoke.MethodHandle[] geometry;
    long mergedBatches, axisBoxes;
    private float[] batchData, centers;
    private int stride; // inputs, feature, normal, count, up to eight xyzw contacts
    private int queued;

    private void header(int size,int width) {
        stride=width;
        int length=14+stride*size;
        if (batchData==null || batchData.length<length) batchData=new float[length];
        System.arraycopy(r,0,batchData,0,9);
        System.arraycopy(ha,0,batchData,9,3);
        batchData[12]=coveredA;
        batchData[13]=margin;
        queued=0;
    }

    void beginBoxes(float[] wa,float[] wb,float[] half,int ho,float margin,int size) {
        this.margin=margin;
        relative(wa,wb);
        System.arraycopy(half,ho,ha,0,3);
        coveredA=0;
        header(size,44);
        if (centers==null || centers.length<3*size) centers=new float[3*size];
    }

    void queueBox(float[] wb,float ax,float ay,float az,float cx,float cy,float cz,float[] half,int ho) {
        int i=queued*3, q=14+queued++*stride;
        centers[i]=cx; centers[i+1]=cy; centers[i+2]=cz;
        System.arraycopy(half,ho,batchData,q,3);
        float x=ax-cx,y=ay-cy,z=az-cz;
        for (int d=0;d<3;d++) batchData[q+3+d]=wb[d]*x+wb[3+d]*y+wb[6+d]*z;
        batchData[q+6]=0;
    }

    private boolean axes() {
        if (queued<8) return false;
        try {
            if ((int)geometry[2].invokeExact(batchData,queued)!=queued) return false;
            axisBoxes+=queued;
            return true;
        } catch (LinkageError | java.lang.invoke.WrongMethodTypeException unavailable) {
            return false;
        } catch (Throwable failure) {
            throw new IllegalStateException("SAT batch failed",failure);
        }
    }

    private void clipBox(int index,boolean selected) {
        int q=14+index*stride;
        System.arraycopy(batchData,q,hb,0,3);
        System.arraycopy(batchData,q+3,t,0,3);
        coveredB=(int)batchData[q+6];
        if (!selected) { boxBox(); return; }
        points=0;
        int feature=(int)batchData[q+7];
        if (feature==0) return;
        bx=batchData[q+8]; by=batchData[q+9]; bz=batchData[q+10];
        if (feature>=3) { best=batchData[q+11]; edge((feature-3)/3,(feature-3)%3); return; }
        n[0]=bx; n[1]=by; n[2]=bz;
        faceOfB=feature==1;
        int size=(int)batchData[q+11];
        if (size<0 || size>8) { boxBox(); return; }
        points=size;
        System.arraycopy(batchData,q+12,p,0,4*size);
    }

    void endBoxes(float[] wb) {
        boolean selected=axes();
        for (int i=0;i<queued;i++) {
            clipBox(i,selected);
            emit(wb,centers[i*3],centers[i*3+1],centers[i*3+2]);
        }
    }

    void boxes(float[] wa, float ax, float ay, float az, float[] half, int ho, int covA,
               float[] wb, float cx, float cy, float cz, float[] halfB, int hbo, int covB, float margin) {
        this.margin = margin;
        coveredA = covA;
        coveredB = covB;
        relative(wa, wb);
        System.arraycopy(half, ho, ha, 0, 3);
        System.arraycopy(halfB, hbo, hb, 0, 3);
        float x = ax - cx, y = ay - cy, z = az - cz;
        for (int i = 0; i < 3; i++) t[i] = wb[i] * x + wb[3 + i] * y + wb[6 + i] * z;
        boxBox();
        emit(wb, cx, cy, cz);
    }

    /** r = wb^T * wa */
    private void relative(float[] wa, float[] wb) {
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++)
            r[i * 3 + j] = wb[i] * wa[j] + wb[3 + i] * wa[3 + j] + wb[6 + i] * wa[6 + j];
    }

    /**
     * 盒子对方块位图。(gx,gy,gz) 是盒 A 中心在格子坐标里的位置（double，离原点多远都准），(ax,ay,az) 同上。
     * 先把盒子碰到的实心格合并成几个大盒子，再逐个算；被盖住的面不产生接触，所以滑过接缝不会绊。
     */
    void grid(float[] wa, float ax, float ay, float az, float[] half, int ho, Form form, int covA, float[] wb, Grid grid, double gx, double gy, double gz, float margin) {
        this.margin = margin;
        relative(wa, wb);
        System.arraycopy(half, ho, ha, 0, 3);
        float reach = Math.max(margin, 0);
        double ex = Math.abs(r[0]) * ha[0] + Math.abs(r[1]) * ha[1] + Math.abs(r[2]) * ha[2] + reach;
        double ey = Math.abs(r[3]) * ha[0] + Math.abs(r[4]) * ha[1] + Math.abs(r[5]) * ha[2] + reach;
        double ez = Math.abs(r[6]) * ha[0] + Math.abs(r[7]) * ha[1] + Math.abs(r[8]) * ha[2] + reach;
        int x0 = (int) Math.floor(gx - ex), x1 = (int) Math.floor(gx + ex), y0 = (int) Math.floor(gy - ey), y1 = (int) Math.floor(gy + ey),
                z0 = (int) Math.floor(gz - ez), z1 = (int) Math.floor(gz + ez);
        if (grid.maxX < grid.minX || x1 < grid.minX || x0 > grid.maxX || y1 < grid.minY || y0 > grid.maxY || z1 < grid.minZ || z0 > grid.maxZ) return;
        // 四周多读一圈，用来判断哪面被盖住
        int nx = x1 - x0 + 3, ny = y1 - y0 + 3, nz = z1 - z0 + 3;
        if (nx > 64 || ny > 66 || nz > 66) throw new IllegalArgumentException("box too large for grid collision: " + nx + "x" + ny + "x" + nz);
        boolean split = grid.hasMedia && skipYieldForce == 0;
        long soft = 0;
        long any = 0, inner = (1L << nx - 2) - 1 << 1;
        for (int y = 0; y < ny; y++) for (int z = 0; z < nz; z++) {
            long w = rows[y * 66 + z] = skipYieldForce > 0
                    ? grid.rowRigid(x0 - 1, nx, y0 - 1 + y, z0 - 1 + z, skipYieldForce)
                    : grid.row(x0 - 1, nx, y0 - 1 + y, z0 - 1 + z);
            if (split) {
                long m = w == 0 ? 0 : w & grid.mediumRow(x0-1,nx,y0-1+y,z0-1+z);
                if (m != 0 && media == null) media = new long[rows.length];
                if (media != null) media[y*66+z] = m;
                rows[y*66+z] = w &= ~m;
                if (y > 0 && y < ny-1 && z > 0 && z < nz-1) soft |= m & inner;
            }
            if (y > 0 && y < ny - 1 && z > 0 && z < nz - 1) any |= w & inner;
        }
        if (any != 0) mergeRows(ax,ay,az,form,covA,wb,gx,gy,gz,x0,y0,z0,ny,nz,inner);
        if (soft == 0) return;
        for (int y=0;y<ny;y++) System.arraycopy(media,y*66,rows,y*66,nz);
        emittingMedium = true;
        try {
            mergeRows(ax,ay,az,form,covA,wb,gx,gy,gz,x0,y0,z0,ny,nz,inner);
        } finally { emittingMedium = false; }
    }

    private long[] media;
    private void mergeRows(float ax,float ay,float az,Form form,int covA,float[] wb,
                           double gx,double gy,double gz,int x0,int y0,int z0,int ny,int nz,long inner) {
        if (geometry!=null && form==null && (ny-2)*(nz-2)*Long.bitCount(inner)>=128
                && mergedBoxes(ax,ay,az,covA,wb,gx,gy,gz,x0,y0,z0,ny,nz,inner)) return;
        // done 记已经并走的格子
        for (int y = 1; y < ny - 1; y++) java.util.Arrays.fill(done, y * 66 + 1, y * 66 + nz - 1, 0);
        for (int y = 1; y < ny - 1; y++) for (int z = 1; z < nz - 1; z++) {
            long w;
            while ((w = rows[y * 66 + z] & inner & ~done[y * 66 + z]) != 0) {
                int x = Long.numberOfTrailingZeros(w), len = Long.numberOfTrailingZeros(~(w >>> x));
                long mask = (len == 64 ? -1L : (1L << len) - 1) << x;
                int d = 1, h = 1;
                while (z + d < nz - 1 && (rows[y * 66 + z + d] & ~done[y * 66 + z + d] & mask) == mask) d++;
                grow:
                while (y + h < ny - 1) {
                    for (int k = 0; k < d; k++) if ((rows[(y + h) * 66 + z + k] & ~done[(y + h) * 66 + z + k] & mask) != mask) break grow;
                    h++;
                }
                for (int j = 0; j < h; j++) for (int k = 0; k < d; k++) done[(y + j) * 66 + z + k] |= mask;
                coveredA = covA;
                coveredB = cover(x, y, z, len, h, d, mask);
                if (coveredB == 63) continue;
                hb[0] = len * 0.5F; hb[1] = h * 0.5F; hb[2] = d * 0.5F;
                double bx = x0 - 1 + x + len * 0.5, by = y0 - 1 + y + h * 0.5, bz = z0 - 1 + z + d * 0.5;
                t[0] = (float) (gx - bx); t[1] = (float) (gy - by); t[2] = (float) (gz - bz);
                if (form == null) boxBox();
                else convex(form, null);
                emitCell(ax,ay,az,wb,x,y,z,h,d,form);
            }
        }
    }

    private void emitCell(float ax,float ay,float az,float[] wb,int x,int y,int z,int h,int d,Form form) {
        if (points > 0 && faceOfB) dropBuried(x, y, z, h, d);
        else if (points > 0 && form != null) dropSeams(x, y, z);
        // B 盒中心相对 A 质心
        float ox = ax - (wb[0] * t[0] + wb[1] * t[1] + wb[2] * t[2]), oy = ay - (wb[3] * t[0] + wb[4] * t[1] + wb[5] * t[2]),
                oz = az - (wb[6] * t[0] + wb[7] * t[1] + wb[8] * t[2]);
        emit(wb, ox, oy, oz);
    }

    private boolean mergedBoxes(float ax,float ay,float az,int covA,float[] wb,
                                double gx,double gy,double gz,int x0,int y0,int z0,int ny,int nz,long inner) {
        coveredA=covA;
        header(Math.min(512,Long.bitCount(inner)*(ny-2)*(nz-2)),46);
        int count;
        try {
            count=(int)geometry[1].invokeExact(rows,batchData,ny,nz,inner,gx,gy,gz,x0,y0,z0);
        } catch (LinkageError | java.lang.invoke.WrongMethodTypeException unavailable) {
            return false;
        } catch (Throwable failure) {
            throw new IllegalStateException("Voxel merge failed",failure);
        }
        if (count<0 || count>512) return false;
        mergedBatches++;
        if (count>=8) axisBoxes+=count;
        for (int i=0;i<count;i++) {
            int q=14+stride*i;
            int xyz=(int)batchData[q+44], hd=(int)batchData[q+45];
            clipBox(i,count>=8);
            emitCell(ax,ay,az,wb,xyz&255,xyz>>>8&255,xyz>>>16,hd&255,hd>>>8,null);
        }
        return true;
    }

    private final long[] done = new long[66 * 66];

    private int cover(int x, int y, int z, int len, int h, int d, long mask) {
        int c = 63;
        long left = 1L << x - 1, right = 1L << x + len;
        for (int j = 0; j < h; j++) for (int k = 0; k < d; k++) {
            long w = rows[(y + j) * 66 + z + k];
            if ((w & left) == 0) c &= ~1;
            if ((w & right) == 0) c &= ~2;
        }
        for (int k = 0; k < d; k++) {
            if ((rows[(y - 1) * 66 + z + k] & mask) != mask) c &= ~4;
            if ((rows[(y + h) * 66 + z + k] & mask) != mask) c &= ~8;
        }
        for (int j = 0; j < h; j++) {
            if ((rows[(y + j) * 66 + z - 1] & mask) != mask) c &= ~16;
            if ((rows[(y + j) * 66 + z + d] & mask) != mask) c &= ~32;
        }
        return c;
    }

    /** 参考面只被盖住一部分：落在盖住那部分里的点不要。 */
    private void dropBuried(int x, int y, int z, int h, int d) {
        int o = 0;
        for (int i = 0; i < points; i++) {
            float a = p[i * 4], b = p[i * 4 + 1], c = p[i * 4 + 2];
            // 往 A 的中心收一点，贴墙放的盒子才不会把墙当成盖子；再往面外探一点
            float da = t[0] - a, db = t[1] - b, dc = t[2] - c, in = 0.03F / Math.max(0.03F, (float) Math.sqrt(da * da + db * db + dc * dc));
            float qx = n[0] != 0 ? -Math.signum(n[0]) * (hb[0] + 0.1F) : a + da * in, qy = n[1] != 0 ? -Math.signum(n[1]) * (hb[1] + 0.1F) : b + db * in,
                    qz = n[2] != 0 ? -Math.signum(n[2]) * (hb[2] + 0.1F) : c + dc * in;
            int cx = (int) Math.floor(qx + hb[0]) + x, cy = (int) Math.floor(qy + hb[1]) + y, cz = (int) Math.floor(qz + hb[2]) + z;
            boolean buried = cx >= 0 && cx < 64 && cy >= 0 && cz >= 0 && cy < 66 && cz < 66 && (rows[cy * 66 + cz] >>> cx & 1) != 0;
            if (!buried) System.arraycopy(p, i * 4, p, o++ * 4, 4);
        }
        points = o;
    }

    /** 斜着的法线：往外那几个方向挨着的格子是实心的，说明碰的是两格之间的缝，不算。 */
    private void dropSeams(int x, int y, int z) {
        int o = 0;
        for (int i = 0; i < points; i++) {
            boolean seam = false;
            for (int k = 0; k < 3 && !seam; k++) {
                if (Math.abs(n[k]) < 0.02F) continue;
                float s = -Math.signum(n[k]);
                float a = Math.clamp(p[i * 4], -hb[0] + 0.01F, hb[0] - 0.01F), b = Math.clamp(p[i * 4 + 1], -hb[1] + 0.01F, hb[1] - 0.01F), c = Math.clamp(p[i * 4 + 2], -hb[2] + 0.01F, hb[2] - 0.01F);
                float at = k == 0 ? a : k == 1 ? b : c;
                if (s * at < hb[k] - 0.05F) continue;   // 不在这一面上
                if (k == 0) a += s * 0.1F; else if (k == 1) b += s * 0.1F; else c += s * 0.1F;
                int cx = (int) Math.floor(a + hb[0]) + x, cy = (int) Math.floor(b + hb[1]) + y, cz = (int) Math.floor(c + hb[2]) + z;
                seam = cx >= 0 && cx < 64 && cy >= 0 && cz >= 0 && cy < 66 && cz < 66 && (rows[cy * 66 + cz] >>> cx & 1) != 0;
            }
            if (!seam) System.arraycopy(p, i * 4, p, o++ * 4, 4);
        }
        points = o;
    }

    // ---- 球、胶囊、凸包 ----

    /** 一块凸的东西，坐标已经换到 B 的坐标系里。 */
    private static final class Body {
        int verts, faces, dirs;
        float round;
        float[] v = new float[Form.MAX_POINTS * 3], f = new float[64 * 4], d = new float[64 * 3];
        int[][] loops;
        int[] edges;

        void turn(Form form, float[] r, float[] t) {
            verts = form.v.length / 3;
            faces = form.loops.length;
            dirs = form.dirs.length / 3;
            round = form.round;
            loops = form.loops;
            edges = form.edges;
            if (f.length < faces * 4) f = new float[faces * 4];
            if (d.length < dirs * 3) d = new float[dirs * 3];
            for (int i = 0; i < verts; i++) spin(form.v, i * 3, r, v, i * 3);
            for (int i = 0; i < verts; i++) for (int k = 0; k < 3; k++) v[i * 3 + k] += t[k];
            for (int i = 0; i < dirs; i++) spin(form.dirs, i * 3, r, d, i * 3);
            for (int i = 0; i < faces; i++) {
                spin(form.planes, i * 4, r, f, i * 4);
                f[i * 4 + 3] = form.planes[i * 4 + 3] + f[i * 4] * t[0] + f[i * 4 + 1] * t[1] + f[i * 4 + 2] * t[2];
            }
        }

        private static void spin(float[] a, int o, float[] r, float[] b, int q) {
            float x = a[o], y = a[o + 1], z = a[o + 2];
            b[q] = r[0] * x + r[1] * y + r[2] * z;
            b[q + 1] = r[3] * x + r[4] * y + r[5] * z;
            b[q + 2] = r[6] * x + r[7] * y + r[8] * z;
        }

        private static final int[][] LOOPS = {{1, 3, 7, 5}, {0, 4, 6, 2}, {2, 6, 7, 3}, {0, 1, 5, 4}, {4, 5, 7, 6}, {0, 2, 3, 1}};
        private static final int[] EDGES = {0, 1, 0, 2, 3, 0, 4, 5, 0, 6, 7, 0, 0, 2, 1, 1, 3, 1, 4, 6, 1, 5, 7, 1, 0, 4, 2, 1, 5, 2, 2, 6, 2, 3, 7, 2};
        private static final float[] UNIT = {1, 0, 0, 0, 1, 0, 0, 0, 1};

        void box(float[] h) {
            verts = 8;
            faces = 6;
            dirs = 3;
            round = 0;
            loops = LOOPS;
            edges = EDGES;
            for (int i = 0; i < 8; i++) for (int k = 0; k < 3; k++) v[i * 3 + k] = (i >> k & 1) != 0 ? h[k] : -h[k];
            System.arraycopy(UNIT, 0, d, 0, 9);
            for (int i = 0; i < 6; i++) {
                for (int k = 0; k < 3; k++) f[i * 4 + k] = k != i / 2 ? 0 : i % 2 == 0 ? 1 : -1;
                f[i * 4 + 3] = h[i / 2];
            }
        }

        float low(float x, float y, float z) {
            float m = Float.MAX_VALUE;
            for (int i = 0; i < verts * 3; i += 3) m = Math.min(m, v[i] * x + v[i + 1] * y + v[i + 2] * z);
            return m;
        }
    }

    private final Body one = new Body(), two = new Body();
    private static final float[] SAME = {1, 0, 0, 0, 1, 0, 0, 0, 1}, HERE = {0, 0, 0};

    /** A 在 B 的坐标系里（r、t），{@code fb} 是 null 时 B 是半长 hb 的盒子。结果同 {@link #boxBox}。 */
    private void convex(Form fa, Form fb) {
        points = 0;
        faceOfB = false;
        Body a = one, b = two;
        a.turn(fa, r, t);
        if (fb == null) b.box(hb);
        else b.turn(fb, SAME, HERE);
        if (a.faces == 0) {
            if (b.faces == 0) rounds(a, b);
            else round(a, b, true);
        } else if (b.faces == 0) {
            round(b, a, false);
            n[0] = -n[0]; n[1] = -n[1]; n[2] = -n[2];
        } else hulls(a, b);
    }

    private void hulls(Body a, Body b) {
        int fa = -1, fb = -1;
        float sa = -Float.MAX_VALUE, sb = sa;
        for (int i = 0; i < b.faces; i++) {
            int o = i * 4;
            float s = a.low(b.f[o], b.f[o + 1], b.f[o + 2]) - b.f[o + 3];
            if (s > margin) return;
            if (s > sb && allowed(-b.f[o], -b.f[o + 1], -b.f[o + 2])) { sb = s; fb = i; }
        }
        for (int i = 0; i < a.faces; i++) {
            int o = i * 4;
            float s = b.low(a.f[o], a.f[o + 1], a.f[o + 2]) - a.f[o + 3];
            if (s > margin) return;
            if (s > sa && allowed(a.f[o], a.f[o + 1], a.f[o + 2])) { sa = s; fa = i; }
        }
        float se = -Float.MAX_VALUE, ex = 0, ey = 0, ez = 0;
        int ea = -1, eb = -1;
        for (int i = 0; i < a.dirs; i++) for (int j = 0; j < b.dirs; j++) {
            float ux = a.d[i * 3], uy = a.d[i * 3 + 1], uz = a.d[i * 3 + 2], vx = b.d[j * 3], vy = b.d[j * 3 + 1], vz = b.d[j * 3 + 2];
            float x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx, l = x * x + y * y + z * z;
            if (l < 1e-4F) continue;
            l = 1 / (float) Math.sqrt(l);
            x *= l; y *= l; z *= l;
            float s = b.low(x, y, z) + a.low(-x, -y, -z);
            if (s > margin) return;
            if (s > se && allowed(x, y, z)) { se = s; ex = x; ey = y; ez = z; ea = i; eb = j; }
            s = a.low(x, y, z) + b.low(-x, -y, -z);
            if (s > margin) return;
            if (s > se && allowed(-x, -y, -z)) { se = s; ex = -x; ey = -y; ez = -z; ea = i; eb = j; }
        }
        if (ea >= 0 && se > Math.max(sa, sb) + PREFER) {
            n[0] = ex; n[1] = ey; n[2] = ez;
            int p = support(a, ea, 1), q = support(b, eb, -1);
            closest(a.v, a.edges[p], a.edges[p + 1], b.v, b.edges[q], b.edges[q + 1]);
            put((c1[0] + c2[0]) * 0.5F, (c1[1] + c2[1]) * 0.5F, (c1[2] + c2[2]) * 0.5F, se);
            return;
        }
        if (fa < 0 && fb < 0) return;
        faceOfB = fb >= 0 && sb + PREFER >= sa;
        if (faceOfB) {
            for (int k = 0; k < 3; k++) n[k] = -b.f[fb * 4 + k];
            clip(b, fb, a);
        } else {
            for (int k = 0; k < 3; k++) n[k] = a.f[fa * 4 + k];
            clip(a, fa, b);
        }
    }

    /** 这个方向的棱里，沿 sign·n 最靠外的那条。 */
    private int support(Body b, int dir, int sign) {
        int best = 0;
        float far = -Float.MAX_VALUE;
        for (int e = 0; e < b.edges.length; e += 3) {
            if (b.edges[e + 2] != dir) continue;
            int p = b.edges[e] * 3, q = b.edges[e + 1] * 3;
            float s = sign * ((b.v[p] + b.v[q]) * n[0] + (b.v[p + 1] + b.v[q + 1]) * n[1] + (b.v[p + 2] + b.v[q + 2]) * n[2]);
            if (s > far) { far = s; best = e; }
        }
        return best;
    }

    /** 参考面裁对方最正对它的那个面。 */
    private void clip(Body ref, int face, Body other) {
        int o = face * 4, inc = 0;
        float x = ref.f[o], y = ref.f[o + 1], z = ref.f[o + 2], w = ref.f[o + 3], least = Float.MAX_VALUE;
        for (int i = 0; i < other.faces; i++) {
            float d = other.f[i * 4] * x + other.f[i * 4 + 1] * y + other.f[i * 4 + 2] * z;
            if (d < least) { least = d; inc = i; }
        }
        int[] loop = other.loops[inc], ring = ref.loops[face];
        int m = loop.length;
        for (int i = 0; i < m; i++) System.arraycopy(other.v, loop[i] * 3, poly, i * 3, 3);
        for (int i = 0; i < ring.length && m > 0; i++) {
            int a = ring[i] * 3, b = ring[(i + 1) % ring.length] * 3;
            float ex = ref.v[b] - ref.v[a], ey = ref.v[b + 1] - ref.v[a + 1], ez = ref.v[b + 2] - ref.v[a + 2];
            float px = ey * z - ez * y, py = ez * x - ex * z, pz = ex * y - ey * x;   // 边 × 法线，朝外
            m = cut(m, px, py, pz, px * ref.v[a] + py * ref.v[a + 1] + pz * ref.v[a + 2]);
        }
        for (int i = 0; i < m; i++) {
            float a = poly[i * 3], b = poly[i * 3 + 1], c = poly[i * 3 + 2], s = a * x + b * y + c * z - w;
            if (s <= margin) put(a - x * s * 0.5F, b - y * s * 0.5F, c - z * s * 0.5F, s);
        }
    }

    /** 留下 x·p <= h 的部分。两个点当线段裁也行。 */
    private int cut(int m, float x, float y, float z, float h) {
        int o = 0;
        for (int i = 0; i < m; i++) {
            int j = i + 1 == m ? 0 : i + 1;
            float di = poly[i * 3] * x + poly[i * 3 + 1] * y + poly[i * 3 + 2] * z - h, dj = poly[j * 3] * x + poly[j * 3 + 1] * y + poly[j * 3 + 2] * z - h;
            if (di <= 0) System.arraycopy(poly, i * 3, clip, o++ * 3, 3);
            if (m == 2 && i == 1) break;   // 线段没有回头的那条边
            if (di < 0 && dj > 0 || di > 0 && dj < 0) {
                float f = di / (di - dj);
                for (int d = 0; d < 3; d++) clip[o * 3 + d] = poly[i * 3 + d] + (poly[j * 3 + d] - poly[i * 3 + d]) * f;
                o++;
            }
        }
        float[] s = poly;
        poly = clip;
        clip = s;
        return o;
    }

    private final float[] c1 = new float[3], c2 = new float[3];

    /** 两条线段（端点可以重合）最近的一对点写进 c1、c2，返回距离的平方。 */
    private float closest(float[] v, int a0, int a1, float[] w, int b0, int b1) {
        a0 *= 3; a1 *= 3; b0 *= 3; b1 *= 3;
        float dx = v[a1] - v[a0], dy = v[a1 + 1] - v[a0 + 1], dz = v[a1 + 2] - v[a0 + 2], ex = w[b1] - w[b0], ey = w[b1 + 1] - w[b0 + 1], ez = w[b1 + 2] - w[b0 + 2];
        float rx = v[a0] - w[b0], ry = v[a0 + 1] - w[b0 + 1], rz = v[a0 + 2] - w[b0 + 2];
        float a = dx * dx + dy * dy + dz * dz, e = ex * ex + ey * ey + ez * ez, f = ex * rx + ey * ry + ez * rz, s, u;
        if (a < 1e-12F) {
            s = 0;
            u = e < 1e-12F ? 0 : Math.clamp(f / e, 0, 1);
        } else {
            float c = dx * rx + dy * ry + dz * rz;
            if (e < 1e-12F) {
                u = 0;
                s = Math.clamp(-c / a, 0, 1);
            } else {
                float b = dx * ex + dy * ey + dz * ez, den = a * e - b * b;
                s = den > 1e-6F * a * e ? Math.clamp((b * f - c * e) / den, 0, 1) : 0;
                u = (b * s + f) / e;
                if (u < 0) { u = 0; s = Math.clamp(-c / a, 0, 1); }
                else if (u > 1) { u = 1; s = Math.clamp((b - c) / a, 0, 1); }
            }
        }
        c1[0] = v[a0] + dx * s; c1[1] = v[a0 + 1] + dy * s; c1[2] = v[a0 + 2] + dz * s;
        c2[0] = w[b0] + ex * u; c2[1] = w[b0 + 1] + ey * u; c2[2] = w[b0 + 2] + ez * u;
        float x = c1[0] - c2[0], y = c1[1] - c2[1], z = c1[2] - c2[2];
        return x * x + y * y + z * z;
    }

    /** 球、胶囊之间。 */
    private void rounds(Body a, Body b) {
        float d = (float) Math.sqrt(closest(a.v, 0, a.verts - 1, b.v, 0, b.verts - 1)), s = d - a.round - b.round;
        if (s > margin) return;
        if (d > 1e-5F) for (int k = 0; k < 3; k++) n[k] = (c2[k] - c1[k]) / d;
        else { n[0] = 0; n[1] = -1; n[2] = 0; }
        if (a.dirs == 1 && b.dirs == 1 && d > 1e-5F && Math.abs(a.d[0] * b.d[0] + a.d[1] * b.d[1] + a.d[2] * b.d[2]) > 0.995F) {
            // 并排躺着：重叠那一段的两头各一个点
            float x = a.d[0], y = a.d[1], z = a.d[2], a0 = a.v[0] * x + a.v[1] * y + a.v[2] * z, a1 = a.v[3] * x + a.v[4] * y + a.v[5] * z;
            float b0 = b.v[0] * x + b.v[1] * y + b.v[2] * z, b1 = b.v[3] * x + b.v[4] * y + b.v[5] * z, lo = Math.max(Math.min(a0, a1), Math.min(b0, b1)), hi = Math.min(Math.max(a0, a1), Math.max(b0, b1));
            if (hi - lo > 0.05F * (a.round + b.round)) {
                for (int i = 0; i < 2; i++) {
                    float fa = ((i == 0 ? lo : hi) - a0) / (a1 - a0), fb = ((i == 0 ? lo : hi) - b0) / (b1 - b0), sum = 0;
                    for (int k = 0; k < 3; k++) {
                        c1[k] = a.v[k] + (a.v[3 + k] - a.v[k]) * fa;
                        c2[k] = b.v[k] + (b.v[3 + k] - b.v[k]) * fb;
                        sum += (c2[k] - c1[k]) * n[k];
                    }
                    s = sum - a.round - b.round;
                    if (s <= margin) put(c1[0] + n[0] * (a.round + s * 0.5F), c1[1] + n[1] * (a.round + s * 0.5F), c1[2] + n[2] * (a.round + s * 0.5F), s);
                }
                return;
            }
        }
        put(c1[0] + n[0] * (a.round + s * 0.5F), c1[1] + n[1] * (a.round + s * 0.5F), c1[2] + n[2] * (a.round + s * 0.5F), s);
    }

    /** 球或胶囊 a 对有面的 b，法线从 a 指向 b。{@code second}：b 就是「B」，它的面算 faceOfB。 */
    private void round(Body a, Body b, boolean second) {
        int last = a.verts - 1;
        // 芯子有没有穿进去
        float in = 0, out = 1;
        for (int i = 0; i < b.faces && in <= out; i++) {
            int o = i * 4;
            float s = a.v[0] * b.f[o] + a.v[1] * b.f[o + 1] + a.v[2] * b.f[o + 2] - b.f[o + 3];
            if (s > margin + a.round && a.verts == 1) return;
            float e = last == 0 ? s : a.v[3] * b.f[o] + a.v[4] * b.f[o + 1] + a.v[5] * b.f[o + 2] - b.f[o + 3];
            if (Math.min(s, e) > margin + a.round) return;
            if (s > 0 && e > 0) in = 2;
            else if (s > 0) in = Math.max(in, s / (s - e));
            else if (e > 0) out = Math.min(out, s / (s - e));
        }
        float best = Float.MAX_VALUE;
        if (in > out) {
            float x = 0, y = 0, z = 0, qx = 0, qy = 0, qz = 0;
            for (int i = 0; i <= last; i++) for (int f = 0; f < b.faces; f++) {
                int o = f * 4;
                float px = a.v[i * 3], py = a.v[i * 3 + 1], pz = a.v[i * 3 + 2], s = px * b.f[o] + py * b.f[o + 1] + pz * b.f[o + 2] - b.f[o + 3];
                if (s <= 0 || s * s >= best || !within(b, f, px, py, pz)) continue;
                best = s * s;
                x = px; y = py; z = pz;
                qx = px - s * b.f[o]; qy = py - s * b.f[o + 1]; qz = pz - s * b.f[o + 2];
            }
            for (int e = 0; e < b.edges.length; e += 3) {
                float d = closest(a.v, 0, last, b.v, b.edges[e], b.edges[e + 1]);
                if (d >= best) continue;
                best = d;
                x = c1[0]; y = c1[1]; z = c1[2];
                qx = c2[0]; qy = c2[1]; qz = c2[2];
            }
            float d = (float) Math.sqrt(best);
            if (d - a.round > margin) return;
            if (d > 1e-4F) {
                n[0] = (qx - x) / d; n[1] = (qy - y) / d; n[2] = (qz - z) / d;
                if (second && !allowed(n[0], n[1], n[2])) return;
                // 贴着一个面
                for (int f = 0; f < b.faces; f++) {
                    int o = f * 4;
                    if (-(n[0] * b.f[o] + n[1] * b.f[o + 1] + n[2] * b.f[o + 2]) < (last == 0 ? 0.9999F : 0.99F)) continue;
                    if (lie(a, b, f, second)) return;
                }
                float s = d - a.round;
                put(x + n[0] * (a.round + s * 0.5F), y + n[1] * (a.round + s * 0.5F), z + n[2] * (a.round + s * 0.5F), s);
                return;
            }
        }
        // 芯子已经进去了：从最浅的方向推出来
        float deep = -Float.MAX_VALUE;
        int face = -1;
        for (int f = 0; f < b.faces; f++) {
            int o = f * 4;
            float s = a.low(b.f[o], b.f[o + 1], b.f[o + 2]) - b.f[o + 3];
            if (s > deep && (!second || allowed(-b.f[o], -b.f[o + 1], -b.f[o + 2]))) { deep = s; face = f; }
        }
        if (face >= 0) {
            for (int k = 0; k < 3; k++) n[k] = -b.f[face * 4 + k];
            if (!lie(a, b, face, second)) {
                int low = last > 0 && a.v[3] * n[0] + a.v[4] * n[1] + a.v[5] * n[2] > a.v[0] * n[0] + a.v[1] * n[1] + a.v[2] * n[2] ? 3 : 0;
                float s = deep - a.round, w = a.round + s * 0.5F;
                faceOfB = second;
                put(a.v[low] + n[0] * w, a.v[low + 1] + n[1] * w, a.v[low + 2] + n[2] * w, s);
            }
        }
    }

    /** 整根躺在（球就是落在）这个面上：在面里的那一段两头各一个点。没有一处在面里返回 false。 */
    private boolean lie(Body a, Body b, int face, boolean second) {
        int[] ring = b.loops[face];
        int o = face * 4, m = a.verts;
        float x = b.f[o], y = b.f[o + 1], z = b.f[o + 2];
        System.arraycopy(a.v, 0, poly, 0, m * 3);
        for (int i = 0; i < ring.length && m > 0; i++) {
            int p = ring[i] * 3, q = ring[(i + 1) % ring.length] * 3;
            float ex = b.v[q] - b.v[p], ey = b.v[q + 1] - b.v[p + 1], ez = b.v[q + 2] - b.v[p + 2], px = ey * z - ez * y, py = ez * x - ex * z, pz = ex * y - ey * x;
            m = cut(m, px, py, pz, px * b.v[p] + py * b.v[p + 1] + pz * b.v[p + 2] + 1e-5F);
        }
        int before = points;
        for (int i = 0; i < m; i++) {
            float px = poly[i * 3], py = poly[i * 3 + 1], pz = poly[i * 3 + 2], s = px * x + py * y + pz * z - b.f[o + 3] - a.round, w = a.round + s * 0.5F;
            if (s <= margin) put(px - x * w, py - y * w, pz - z * w, s);
        }
        if (points == before) return false;
        n[0] = -x; n[1] = -y; n[2] = -z;
        faceOfB = second;
        return true;
    }

    /** 点投到这个面上，落在多边形里面。 */
    private static boolean within(Body b, int face, float x, float y, float z) {
        int[] ring = b.loops[face];
        int o = face * 4;
        float nx = b.f[o], ny = b.f[o + 1], nz = b.f[o + 2];
        for (int i = 0; i < ring.length; i++) {
            int p = ring[i] * 3, q = ring[(i + 1) % ring.length] * 3;
            float ex = b.v[q] - b.v[p], ey = b.v[q + 1] - b.v[p + 1], ez = b.v[q + 2] - b.v[p + 2], dx = x - b.v[p], dy = y - b.v[p + 1], dz = z - b.v[p + 2];
            if (nx * (ey * dz - ez * dy) + ny * (ez * dx - ex * dz) + nz * (ex * dy - ey * dx) < 0) return false;
        }
        return true;
    }
}
