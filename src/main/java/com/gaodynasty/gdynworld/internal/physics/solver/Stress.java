package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.Arrays;

/**
 * 一片方块的骨架，用来算哪里会断。
 *
 * <p>沿一根轴把方块切成一层一层，每层里连着的一团算一块，相邻两层的团之间是一个截面。截面断了就会分成两半的（图里的桥），
 * 两边的力只能从它这里过，由一侧所有的受力和惯性直接加出来，再按梁的公式算拉力、弯矩、剪力、扭矩要多强的材料。三根轴各切一遍。
 * 有两条路可走的地方不算，当它撑得住。建一次和方块数成正比，之后每刻只和截面数成正比。
 */
public final class Stress {
    /** 坐标 x y z。 */
    private final int[] at;
    private final int n;
    private final Index index;
    private final Axis[] axes = new Axis[3];

    // 上一次算出来的最吃紧的截面
    /** 用掉了几成强度，超过 1 就是过载。 */
    public double worst;
    long nativeAxes;
    private double[] sectionScratch;
    boolean javaOnly;
    private Axis worstAxis;
    private int worstNode;

    /**
     * @param cells    每格 x y z
     * @param mass     每格多重
     * @param strength 每格撑得住多大的拉应力（力 ÷ 一格的面积）
     * @param anchored 贴在模型上的格子；模型当整个是硬的
     */
    public Stress(int[] cells, float[] mass, float[] strength, boolean[] anchored) {
        this(cells, mass, strength, anchored, null);
    }

    /** @param bendy 每格同样吃力时多弯几倍，null 全是 1 */
    public Stress(int[] cells, float[] mass, float[] strength, boolean[] anchored, float[] bendy) {
        this(cells, mass, strength, anchored, bendy, null);
    }

    /** @param give 每格弯过头以后有几成留下来回不去，铁是 1，null 全是 0 */
    public Stress(int[] cells, float[] mass, float[] strength, boolean[] anchored, float[] bendy, float[] give) {
        at = cells;
        n = mass.length;
        index = new Index(n);
        for (int i = 0; i < n; i++) index.put(key(at[i * 3], at[i * 3 + 1], at[i * 3 + 2]), i);
        int[] next = new int[n * 3];
        for (int i = 0; i < n; i++) for (int a = 0; a < 3; a++)
            next[i * 3 + a] = index.get(key(at[i * 3] + (a == 0 ? 1 : 0), at[i * 3 + 1] + (a == 1 ? 1 : 0), at[i * 3 + 2] + (a == 2 ? 1 : 0)));
        for (int a = 0; a < 3; a++) axes[a] = new Axis(a, next, mass, strength, anchored, bendy, give);
        hard = strength;
        this.next = next;
    }

    private final float[] hard;
    private final int[] next;
    /** 坏到底的方块还剩几成强度。 */
    private static final double RUIN = 0.3;

    /** 每格是不是石头那样的：抗压不抗拉。{@link #brittle} 打开才分。 */
    public boolean[] stone = {};
    private boolean split;

    public void brittle(boolean on) {
        if (split == on) return;
        split = on;
        for (Axis x : axes) x.sides();
    }

    /** 热胀的方块每胀一份、每隔一格弯多少弧度，夸张过的。 */
    private static final double SWELL = 4e-5;

    /** 每格胀了多少，null 是都凉着。一边胀得多就往另一边弯；两种金属贴在一起烧，也是这么弯的。 */
    public void swell(float[] much) {
        for (Axis x : axes) {
            Arrays.fill(x.warm, 0);
            if (much == null) continue;
            double[] mean = new double[x.nodes];
            for (int i = 0; i < n; i++) if (x.cross[i] >= 0) mean[x.cross[i]] += (much[i] + much[next[i * 3 + x.axis]]) / 2 / x.area[x.cross[i]];
            for (int i = 0; i < n; i++) {
                int p = x.cross[i];
                if (p < 0) continue;
                double s = (much[i] + much[next[i * 3 + x.axis]]) / 2 - mean[p], up = at[i * 3 + x.u] + 0.5 - x.cu[p], side = at[i * 3 + x.v] + 0.5 - x.cv[p], sign = x.plane[p] == x.deep(p) ? SWELL : -SWELL;
                x.warm[p * 3 + x.u] += sign * s * side / x.iu(p, false);
                x.warm[p * 3 + x.v] -= sign * s * up / x.iu(p, true);
            }
            for (int d = 0; d < x.warm.length; d++) x.warm[d] = Math.clamp(x.warm[d], -0.15, 0.15);
        }
    }

    /** 每格坏了几成，烧软了还剩几成（null 是没软）：截面的强度跟着降。 */
    public void wear(float[] worn, float[] left) {
        for (Axis x : axes) {
            Arrays.fill(x.worn, 0);
            for (int p = 0; p < x.nodes; p++) if (x.bridge[p]) x.strong[p] = 0;
            for (int i = 0; i < n; i++) {
                int p = x.cross[i], j = next[i * 3 + x.axis];
                if (p < 0) continue;
                x.strong[p] += Math.min(hard[i] * (1 - (1 - RUIN) * worn[i]) * (left == null ? 1 : left[i]), hard[j] * (1 - (1 - RUIN) * worn[j]) * (left == null ? 1 : left[j])) / x.area[p];
                x.worn[p] += Math.max(worn[i], worn[j]) / x.area[p];
            }
            x.sides();
        }
    }

    /** 最吃紧的截面平均坏了几成。 */
    public double worn() {
        return worstAxis == null ? 0 : worstAxis.worn[worstNode];
    }

    /** 最吃紧的截面两边挨着的格子。 */
    public int[] section() {
        int[] out = new int[n * 2];
        int c = 0;
        for (int i = 0; i < n; i++) if (worstAxis.cross[i] == worstNode) {
            out[c++] = i;
            out[c++] = next[i * 3 + worstAxis.axis];
        }
        return Arrays.copyOf(out, c);
    }

    private static long key(int x, int y, int z) {
        return (long) (x & 0x1FFFFF) << 42 | (long) (y & 0x1FFFFF) << 21 | z & 0x1FFFFF;
    }

    /** 离这一点最近的格子，一格以内没有是 -1。 */
    public int near(double x, double y, double z) {
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z), i = index.get(key(cx, cy, cz));
        if (i >= 0) return i;
        double best = 1;
        int out = -1;
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) for (int c = -1; c <= 1; c++) {
            int k = index.get(key(cx + a, cy + b, cz + c));
            if (k < 0) continue;
            double dx = Math.max(0, Math.abs(cx + a + 0.5 - x) - 0.5), dy = Math.max(0, Math.abs(cy + b + 0.5 - y) - 0.5), dz = Math.max(0, Math.abs(cz + c + 0.5 - z) - 0.5), d = dx * dx + dy * dy + dz * dz;
            if (d >= best) continue;
            best = d;
            out = k;
        }
        return out;
    }

    /** 同上，离多远都行。吊着空心的船，吊点可能在半空。 */
    public int nearest(double x, double y, double z) {
        int out = near(x, y, z);
        if (out >= 0) return out;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double a = at[i * 3] + 0.5 - x, b = at[i * 3 + 1] + 0.5 - y, c = at[i * 3 + 2] + 0.5 - z, d = a * a + b * b + c * c;
            if (d >= best) continue;
            best = d;
            out = i;
        }
        return out;
    }

    public void begin() {
        worst = 0;
        worstAxis = null;
        for (Axis a : axes) Arrays.fill(a.load, 0);
    }

    /** 第 i 格上受的力：作用点、力、绕那一点的力矩，都是这一片的坐标。 */
    public void load(int i, double x, double y, double z, double fx, double fy, double fz, double tx, double ty, double tz) {
        double mx = tx + y * fz - z * fy, my = ty + z * fx - x * fz, mz = tz + x * fy - y * fx;
        for (Axis a : axes) {
            int o = a.patch[i] * 6;
            double[] l = a.load;
            l[o] += fx; l[o + 1] += fy; l[o + 2] += fz; l[o + 3] += mx; l[o + 4] += my; l[o + 5] += mz;
        }
    }

    /** 整个物体这样加速着：质心 c 的加速度 a（重力除外），角加速度 e，角速度 w。 */
    public void solve(double[] c, double[] a, double[] e, double[] w) {
        for (Axis x : axes) x.solve(c, a, e, w);
    }

    /** 整个物体的方块比平常结实几倍，{@link #solve} 前定。 */
    public double scale = 1;

    /** 用掉这么多强度以后，软的金属开始弯了回不来。 */
    private static final double YIELD = 0.6;

    /** 最吃紧的那处有多耐弯：金属先瘪再断，同样的力要多撑一会儿。 */
    public double give() {
        return worstAxis == null ? 0 : worstAxis.give[worstNode];
    }

    /** 回不来的弯，一行 7 个数：哪根轴、截面在哪（三个数）、转角三个数。没有是空的。 */
    public float[] dents() {
        float[] out = new float[0];
        for (int a = 0; a < 3; a++) {
            Axis x = axes[a];
            for (int p = 0; p < x.nodes; p++) {
                int o = p * 3;
                if (!x.bridge[p] || Math.abs(x.set[o]) + Math.abs(x.set[o + 1]) + Math.abs(x.set[o + 2]) < 1e-3) continue;
                int c = out.length;
                out = Arrays.copyOf(out, c + 7);
                out[c] = a;
                out[c + 1] = x.plane[p]; out[c + 2] = (float) x.cu[p]; out[c + 3] = (float) x.cv[p];
                for (int d = 0; d < 3; d++) out[c + 4 + d] = (float) x.set[o + d];
            }
        }
        return out;
    }

    /** 骨架重新搭过，原来的弯还在。截面没了的（挖掉了、补成一圈了）就不管。 */
    public void dent(float[] rows) {
        for (int i = 0; i + 6 < rows.length; i += 7) {
            Axis x = axes[(int) rows[i]];
            int best = -1;
            double near = 1;
            for (int p = 0; p < x.nodes; p++) {
                if (!x.bridge[p] || x.plane[p] != rows[i + 1]) continue;
                double d = Math.abs(x.cu[p] - rows[i + 2]) + Math.abs(x.cv[p] - rows[i + 3]);
                if (d >= near) continue;
                near = d;
                best = p;
            }
            if (best >= 0) for (int d = 0; d < 3; d++) x.set[best * 3 + d] = rows[i + 4 + d];
        }
    }

    /** 快断的时候表面拉长这么多；不同材料一样，好看就行。 */
    private static final double STRETCH = 0.01;

    /** 还差得远，接着跟。 */
    public boolean moving;

    /** 弯了的截面：编号（三根轴接着数）和绕它转的角，几刻里慢慢跟上，不会抖。{@code strength} 是整个物体的倍数。 */
    public Bend bend(double strength) {
        moving = false;
        int count = 0, base = 0;
        for (Axis a : axes) for (int p = 0; p < a.nodes; p++) if (a.settle(p, strength)) count++;
        int[] ids = new int[count];
        float[] turns = new float[count * 3];
        int c = 0;
        double flex = 1;
        for (Axis a : axes) {
            for (int p = 0; p < a.nodes; p++) {
                if (!a.bridge[p] || a.small(p)) continue;
                ids[c] = base + p;
                for (int d = 0; d < 3; d++) turns[c * 3 + d] = (float) (a.soft[p * 3 + d] + a.set[p * 3 + d]);
                if (a.dented(p)) flex = Math.max(flex, 2.4);
                flex = Math.max(flex, a.flex[p]);
                c++;
            }
            base += a.nodes;
        }
        return new Bend(n, ids, turns, (float) Math.min(0.9, 0.35 * flex));
    }

    /**
     * @param cells 一共几格，两端对不上就不用
     * @param most  最多挪几格：硬的 0.35，黏液块这样的到 0.9
     */
    public record Bend(int cells, int[] ids, float[] turns, float most) {
        public static final Bend NONE = new Bend(0, new int[0], new float[0], 0.35F);

        /** 差得看得出来。 */
        public boolean differs(Bend o) {
            if (cells != o.cells || !Arrays.equals(ids, o.ids)) return ids.length > 0 || o.ids.length > 0;
            double d = 0;
            for (int i = 0; i < turns.length; i++) d += Math.abs(turns[i] - o.turns[i]);
            return d > 0.002;
        }
    }

    /**
     * 弯了以后每格怎么动：转角 x y z 加平移 x y z，位移 = 转角 × 位置 + 平移。连着模型的那头不动，没有模型就让整片平均下来不动。
     */
    public double[] field(Bend b) {
        double[] out = new double[n * 6];
        int base = 0, i = 0;
        for (Axis a : axes) {
            double[] f = new double[a.nodes * 6];
            for (; i < b.ids.length && b.ids[i] < base + a.nodes; i++) {
                int p = b.ids[i] - base;
                if (p < 0 || !a.bridge[p]) continue;
                double[] c = a.center(p);
                double x = b.turns[i * 3], y = b.turns[i * 3 + 1], z = b.turns[i * 3 + 2];
                f[p * 6] = x; f[p * 6 + 1] = y; f[p * 6 + 2] = z;
                f[p * 6 + 3] = -(y * c[2] - z * c[1]); f[p * 6 + 4] = -(z * c[0] - x * c[2]); f[p * 6 + 5] = -(x * c[1] - y * c[0]);
            }
            for (int p : a.order) if (a.parent[p] >= 0) for (int d = 0; d < 6; d++) f[p * 6 + d] += f[a.parent[p] * 6 + d];
            for (int k = 0; k < n; k++) for (int d = 0; d < 6; d++) out[k * 6 + d] += f[a.patch[k] * 6 + d];
            base += a.nodes;
        }
        if (axes[0].model || n == 0) return out;
        double[] mean = new double[6], off = new double[3];
        for (int k = 0; k < n * 6; k++) mean[k % 6] += out[k] / n;
        for (int k = 0; k < n; k++) {
            int o = k * 6;
            for (int d = 0; d < 6; d++) out[o + d] -= mean[d];
            double x = at[k * 3] + 0.5, y = at[k * 3 + 1] + 0.5, z = at[k * 3 + 2] + 0.5;
            off[0] += (out[o + 1] * z - out[o + 2] * y + out[o + 3]) / n;
            off[1] += (out[o + 2] * x - out[o] * z + out[o + 4]) / n;
            off[2] += (out[o] * y - out[o + 1] * x + out[o + 5]) / n;
        }
        for (int k = 0; k < n; k++) for (int d = 0; d < 3; d++) out[k * 6 + 3 + d] -= off[d];
        return out;
    }

    /** 最吃紧的截面中心。 */
    public double[] where() {
        return worstAxis.center(worstNode);
    }

    /** 从那里断开，掉下来的是哪些格子：较轻的一边；连着模型的那边留下。 */
    public int[] broken() {
        return worstAxis.beyond(worstNode);
    }

    private final class Axis {
        final int axis, u, v, nodes;
        /** 每格属于哪一团。 */
        final int[] patch = new int[n];
        /** 每团父节点、深度优先的次序和这一支有多少团。 */
        final int[] parent, order, rank, span;
        /** 整支的质量、质量矩、二阶矩。 */
        final double[] m, s, r;
        final double[] load;
        /** 通向父节点的截面是不是桥，和它的几何：面积、中心、惯性矩、最远的边、平均强度。 */
        final boolean[] bridge;
        final double[] area, cu, cv, iu, iv, eu, ev, strong, flex;
        final int[] plane;
        /** 从这一格往正方向那一面属于哪个截面，不是桥是 -1。 */
        final int[] cross = new int[n];
        final double[] worn;
        final boolean model;
        /** 这一刻该弯多少，和慢慢跟上的。 */
        final double[] turn, soft, swing;
        /** 烧热了自己要弯多少，和受力没关系。 */
        final double[] warm;
        /** 抗拉、抗压各是平均强度的几倍，null 是不分。 */
        double[] tens, comp;

        double iu(int p, boolean u) {
            return u ? iu[p] : iv[p];
        }

        private double[] structure;
        private boolean ratiosDirty;
        private final double[] frame = new double[12];

        void sides() {
            // Only the material ratios change when heating or wearing a beam.
            ratiosDirty=true;
            tens = comp = null;
            if (!split || stone.length != n) return;
            tens = new double[nodes];
            comp = new double[nodes];
            double[] all = new double[nodes];
            for (int i = 0; i < n; i++) {
                int p = cross[i], j = next[i * 3 + axis];
                if (p < 0) continue;
                double h = Math.min(hard[i], hard[j]);
                boolean s = stone[i] && stone[j];
                all[p] += h;
                tens[p] += h * (s ? 0.35 : 1);
                comp[p] += h * (s ? 6 : 1);
            }
            for (int p = 0; p < nodes; p++) if (all[p] > 0) {
                tens[p] /= all[p];
                comp[p] /= all[p];
            }
        }
        /** 弯了回不来的那部分，和每个截面有多容易这样。 */
        final double[] set, give;

        Axis(int axis, int[] next, float[] mass, float[] strength, boolean[] anchored, float[] bendy, float[] give) {
            this.axis = axis;
            u = (axis + 1) % 3;
            v = (axis + 2) % 3;
            // 每层里的团
            int[] up = new int[n];
            for (int i = 0; i < n; i++) up[i] = i;
            for (int i = 0; i < n; i++) {
                join(up, i, next[i * 3 + u]);
                join(up, i, next[i * 3 + v]);
            }
            int count = 0;
            Arrays.fill(patch, -1);
            for (int i = 0; i < n; i++) {
                int t = find(up, i);
                if (patch[t] < 0) patch[t] = count++;
                patch[i] = patch[t];
            }
            boolean any = false;
            for (boolean b : anchored) any |= b;
            model = any;
            nodes = count + (any ? 1 : 0);
            // 截面：两团之间所有的接触面合成一个
            var edges = new Index(count);
            int[] ea = new int[16], eb = new int[16];
            double[] g = new double[16 * 12];
            int ec = 0;
            for (int i = 0; i < n; i++) {
                int j = next[i * 3 + axis];
                for (int k = 0; k < 2; k++) {
                    int p, q;
                    if (k == 0) {
                        if (j < 0) continue;
                        p = patch[i];
                        q = patch[j];
                    } else {
                        if (!anchored[i]) continue;
                        p = patch[i];
                        q = count;
                    }
                    long key = (long) p << 32 | q;
                    int e = edges.get(key);
                    if (e < 0) {
                        edges.put(key, e = ec++);
                        if (e == ea.length) {
                            ea = Arrays.copyOf(ea, e * 2);
                            eb = Arrays.copyOf(eb, e * 2);
                            g = Arrays.copyOf(g, e * 24);
                        }
                        ea[e] = p;
                        eb[e] = q;
                        g[e * 12 + 6] = g[e * 12 + 8] = Double.MAX_VALUE;
                        g[e * 12 + 7] = g[e * 12 + 9] = -Double.MAX_VALUE;
                    }
                    if (k == 1) continue;
                    int o = e * 12;
                    double x = at[i * 3 + u] + 0.5, y = at[i * 3 + v] + 0.5;
                    g[o]++;
                    g[o + 1] += x;
                    g[o + 2] += y;
                    g[o + 3] += x * x;
                    g[o + 4] += y * y;
                    g[o + 5] += Math.min(strength[i], strength[j]);
                    g[o + 10] += bendy == null ? 1 : (bendy[i] + bendy[j]) / 2;
                    if (give != null) g[o + 11] += Math.min(give[i], give[j]);
                    g[o + 6] = Math.min(g[o + 6], x - 0.5); g[o + 7] = Math.max(g[o + 7], x + 0.5);
                    g[o + 8] = Math.min(g[o + 8], y - 0.5); g[o + 9] = Math.max(g[o + 9], y + 0.5);
                }
            }
            int[] start = new int[nodes + 1], list = new int[ec * 2];
            for (int e = 0; e < ec; e++) {
                start[ea[e] + 1]++;
                start[eb[e] + 1]++;
            }
            for (int i = 0; i < nodes; i++) start[i + 1] += start[i];
            int[] fill = start.clone();
            for (int e = 0; e < ec; e++) {
                list[fill[ea[e]]++] = e;
                list[fill[eb[e]]++] = e;
            }
            turn = new double[nodes * 3];
            soft = new double[nodes * 3];
            swing = new double[nodes * 3];
            warm = new double[nodes * 3];
            set = new double[nodes * 3];
            this.give = new double[nodes];
            m = new double[nodes];
            s = new double[nodes * 3];
            r = new double[nodes * 6];
            load = new double[nodes * 6];
            for (int i = 0; i < n; i++) {
                int p = patch[i];
                double k = mass[i], x = at[i * 3] + 0.5, y = at[i * 3 + 1] + 0.5, z = at[i * 3 + 2] + 0.5;
                m[p] += k;
                s[p * 3] += k * x; s[p * 3 + 1] += k * y; s[p * 3 + 2] += k * z;
                double t = k / 12;   // 一格自己也有大小
                r[p * 6] += k * x * x + t; r[p * 6 + 1] += k * y * y + t; r[p * 6 + 2] += k * z * z + t;
                r[p * 6 + 3] += k * x * y; r[p * 6 + 4] += k * x * z; r[p * 6 + 5] += k * y * z;
            }
            // 深度优先，low 比自己早的说明另有路可走，那个截面不是桥
            parent = new int[nodes];
            order = new int[nodes];
            rank = new int[nodes];
            span = new int[nodes];
            bridge = new boolean[nodes];
            int[] low = new int[nodes], via = new int[nodes], step = start.clone(), stack = new int[nodes];
            Arrays.fill(rank, -1);
            int seen = 0;
            for (int k = -1; k < nodes; k++) {
                int root = k < 0 ? nodes - 1 : k;   // 有模型就从模型开始
                if (rank[root] >= 0) continue;
                int top = 0;
                stack[top++] = root;
                parent[root] = -1;
                via[root] = -1;
                rank[root] = low[root] = seen;
                order[seen++] = root;
                while (top > 0) {
                    int p = stack[top - 1];
                    if (step[p] < start[p + 1]) {
                        int e = list[step[p]++];
                        if (e == via[p]) continue;
                        int q = ea[e] == p ? eb[e] : ea[e];
                        if (rank[q] >= 0) {
                            low[p] = Math.min(low[p], rank[q]);
                            continue;
                        }
                        parent[q] = p;
                        via[q] = e;
                        rank[q] = low[q] = seen;
                        order[seen++] = q;
                        stack[top++] = q;
                        continue;
                    }
                    top--;
                    span[p] = seen - rank[p];
                    int f = parent[p];
                    if (f < 0) continue;
                    low[f] = Math.min(low[f], low[p]);
                    bridge[p] = low[p] > rank[f] && !(model && f == nodes - 1);   // 贴在模型上的那一面不算
                }
            }
            for (int k = nodes - 1; k >= 0; k--) {
                int p = order[k], f = parent[p];
                if (f < 0) continue;
                m[f] += m[p];
                for (int i = 0; i < 3; i++) s[f * 3 + i] += s[p * 3 + i];
                for (int i = 0; i < 6; i++) r[f * 6 + i] += r[p * 6 + i];
            }
            area = new double[nodes]; cu = new double[nodes]; cv = new double[nodes]; iu = new double[nodes]; iv = new double[nodes];
            eu = new double[nodes]; ev = new double[nodes]; strong = new double[nodes]; flex = new double[nodes];
            plane = new int[nodes];
            worn = new double[nodes];
            int[] child = new int[ec];
            Arrays.fill(child, -1);
            for (int p = 0; p < nodes; p++) if (bridge[p]) child[via[p]] = p;
            for (int i = 0; i < n; i++) {
                int j = next[i * 3 + axis];
                cross[i] = j < 0 ? -1 : child[edges.get((long) patch[i] << 32 | patch[j])];
            }
            for (int p = 0; p < nodes; p++) {
                if (!bridge[p]) continue;
                int o = via[p] * 12;
                double k = g[o];
                area[p] = k;
                cu[p] = g[o + 1] / k;
                cv[p] = g[o + 2] / k;
                iu[p] = g[o + 3] - k * cu[p] * cu[p] + k / 12;
                iv[p] = g[o + 4] - k * cv[p] * cv[p] + k / 12;
                strong[p] = g[o + 5] / k;
                flex[p] = g[o + 10] / k;
                this.give[p] = g[o + 11] / k;
                eu[p] = Math.max(g[o + 7] - cu[p], cu[p] - g[o + 6]);
                ev[p] = Math.max(g[o + 9] - cv[p], cv[p] - g[o + 8]);
            }
            int[] deep = new int[nodes];
            for (int i = 0; i < n; i++) deep[patch[i]] = at[i * 3 + axis];
            for (int p = 0; p < nodes; p++) if (bridge[p]) plane[p] = Math.max(deep[p], deep[parent[p]]);
        }

        boolean dented(int p) {
            return Math.abs(set[p * 3]) + Math.abs(set[p * 3 + 1]) + Math.abs(set[p * 3 + 2]) >= 1e-3;
        }

        boolean small(int p) {
            return !dented(p) && Math.abs(soft[p * 3]) + Math.abs(soft[p * 3 + 1]) + Math.abs(soft[p * 3 + 2]) < 1e-4;
        }

        boolean settle(int p, double strength) {
            if (!bridge[p]) return false;
            double most = Math.min(0.25, 0.05 * Math.max(1, flex[p]));
            for (int d = p * 3; d < p * 3 + 3; d++) {
                double off = Math.clamp(turn[d] / strength, -most, most) + warm[d] - soft[d];
                // 带一点惯性：松手以后晃几下才停
                swing[d] = swing[d] * 0.7 + off * 0.35;
                soft[d] += swing[d];
                moving |= Math.abs(off) + Math.abs(swing[d]) > 0.002;
            }
            return !small(p);
        }

        // Geometry is immutable until brittle/wear recomputes material ratios.
        // Keep one row per traversal node to preserve parent sums and tie order.
        private boolean sections(double[] d,double[] k) {
            if (nodes<128 || nodes>8192 || javaOnly || NativeSolver.dynamics()==null) return false;
            if (structure==null) {
                double[] data=new double[24*nodes];
                for (int i=0;i<nodes;i++) {
                    int p=order[nodes-1-i], o=i*24;
                    data[o]=p; data[o+1]=parent[p];
                    if (!bridge[p] || parent[p]<0) continue;
                    data[o+2]=plane[p]==deep(p) ? 1 : -1;
                    data[o+3]=m[p];
                    System.arraycopy(s,p*3,data,o+4,3);
                    System.arraycopy(r,p*6,data,o+7,6);
                    data[o+13]=area[p]; data[o+14]=cu[p]; data[o+15]=cv[p];
                    data[o+16]=iu[p]; data[o+17]=iv[p]; data[o+18]=eu[p]; data[o+19]=ev[p];
                    data[o+20]=flex[p]; data[o+21]=plane[p];
                    data[o+22]=tens==null ? -1 : tens[p];
                    data[o+23]=comp==null ? -1 : comp[p];
                }
                structure=data;
                ratiosDirty=false;
            } else if (ratiosDirty) {
                for (int i=0;i<nodes;i++) {
                    int p=order[nodes-1-i];
                    structure[i*24+22]=tens==null ? -1 : tens[p];
                    structure[i*24+23]=comp==null ? -1 : comp[p];
                }
                ratiosDirty=false;
            }
            System.arraycopy(d,0,frame,0,9);
            System.arraycopy(k,0,frame,9,3);
            if (sectionScratch==null || sectionScratch.length<10*nodes) sectionScratch=new double[10*nodes];
            System.arraycopy(load,0,sectionScratch,0,nodes*6);
            try {
                if ((int)NativeSolver.dynamics()[0].invokeExact(frame,structure,strong,sectionScratch,axis,nodes)!=nodes)
                    return false;
            } catch (LinkageError | java.lang.invoke.WrongMethodTypeException unavailable) {
                javaOnly=true;
                return false;
            } catch (Throwable failure) {
                throw new IllegalStateException("Section solve failed",failure);
            }
            System.arraycopy(sectionScratch,0,load,0,nodes*6);
            for (int i=0;i<nodes;i++) {
                int p=order[nodes-1-i];
                if (!bridge[p] || parent[p]<0) continue;
                System.arraycopy(sectionScratch,6*nodes+p*3,turn,p*3,3);
                double use=sectionScratch[9*nodes+i];
                if (give[p]>0 && use>YIELD*scale) stay(p,use/scale);
                if (use>worst) { worst=use; worstAxis=this; worstNode=p; }
            }
            nativeAxes++;
            return true;
        }

        void solve(double[] c, double[] a, double[] e, double[] w) {
            double ww = w[0] * w[0] + w[1] * w[1] + w[2] * w[2];
            // 相对质心的位置 q = p - c 的加速度 a + e×q + w(w·q) - q·ww = k + D·p
            double[] d = {w[0] * w[0] - ww, w[0] * w[1] - e[2], w[0] * w[2] + e[1],
                    w[1] * w[0] + e[2], w[1] * w[1] - ww, w[1] * w[2] - e[0],
                    w[2] * w[0] - e[1], w[2] * w[1] + e[0], w[2] * w[2] - ww};
            double[] k = new double[3];
            for (int i = 0; i < 3; i++) k[i] = a[i] - d[i * 3] * c[0] - d[i * 3 + 1] * c[1] - d[i * 3 + 2] * c[2];
            if (sections(d,k)) return;
            double[] f = new double[3], t = new double[3], o = new double[3];
            for (int i = nodes - 1; i >= 0; i--) {
                int p = order[i], q = parent[p], l = p * 6;
                if (q < 0) continue;
                for (int j = 0; j < 6; j++) load[q * 6 + j] += load[l + j];
                if (!bridge[p]) continue;
                double sx = s[p * 3], sy = s[p * 3 + 1], sz = s[p * 3 + 2];
                double xx = r[l], yy = r[l + 1], zz = r[l + 2], xy = r[l + 3], xz = r[l + 4], yz = r[l + 5];
                // 这一支所有质量的 加速度，和 位置×加速度
                for (int j = 0; j < 3; j++) f[j] = load[l + j] - (m[p] * k[j] + d[j * 3] * sx + d[j * 3 + 1] * sy + d[j * 3 + 2] * sz);
                double yaz = d[6] * xy + d[7] * yy + d[8] * yz, zay = d[3] * xz + d[4] * yz + d[5] * zz;
                double zax = d[0] * xz + d[1] * yz + d[2] * zz, xaz = d[6] * xx + d[7] * xy + d[8] * xz;
                double xay = d[3] * xx + d[4] * xy + d[5] * xz, yax = d[0] * xy + d[1] * yy + d[2] * yz;
                t[0] = load[l + 3] - (sy * k[2] - sz * k[1] + yaz - zay);
                t[1] = load[l + 4] - (sz * k[0] - sx * k[2] + zax - xaz);
                t[2] = load[l + 5] - (sx * k[1] - sy * k[0] + xay - yax);
                // 力矩挪到截面中心
                o[axis] = plane[p]; o[u] = cu[p]; o[v] = cv[p];
                double mx = t[0] - (o[1] * f[2] - o[2] * f[1]), my = t[1] - (o[2] * f[0] - o[0] * f[2]), mz = t[2] - (o[0] * f[1] - o[1] * f[0]);
                double twist = axis == 0 ? mx : axis == 1 ? my : mz, bu = u == 0 ? mx : u == 1 ? my : mz, bv = v == 0 ? mx : v == 1 ? my : mz;
                // 这一支在正方向时，朝正方向的力是拉
                double pull = plane[p] == deep(p) ? f[axis] : -f[axis];
                double bend = Math.abs(bu) * ev[p] / iv[p] + Math.abs(bv) * eu[p] / iu[p];
                turn[p * 3 + u] = STRETCH * flex[p] * bu / (iv[p] * strong[p]);
                turn[p * 3 + v] = STRETCH * flex[p] * bv / (iu[p] * strong[p]);
                turn[p * 3 + axis] = STRETCH * flex[p] * twist / ((iu[p] + iv[p]) * strong[p]);
                double shear = Math.sqrt(f[u] * f[u] + f[v] * f[v]) / area[p] + Math.abs(twist) * Math.sqrt(eu[p] * eu[p] + ev[p] * ev[p]) / (iu[p] + iv[p]);
                double use = Math.max(pull / area[p] + bend, shear / 0.6) / strong[p];
                if (tens != null) use = Math.max(Math.max((pull / area[p] + bend) / tens[p], (-pull / area[p] + bend) / comp[p]), shear / 0.6) / strong[p];
                if (give[p] > 0 && use > YIELD * scale) stay(p, use / scale);
                if (use <= worst) continue;
                worst = use;
                worstAxis = this;
                worstNode = p;
            }
        }

        /** 过了屈服的部分留下来。只会越弯越多，同样的力再来一次不会接着弯（弯过的地方变硬了）。 */
        private void stay(int p, double use) {
            double a = turn[p * 3 + u], b = turn[p * 3 + v], l = Math.sqrt(a * a + b * b);
            if (l < 1e-9) return;
            a /= l;
            b /= l;
            double want = Math.min(0.4, 0.12 * give[p] * (use - YIELD)), more = want - set[p * 3 + u] * a - set[p * 3 + v] * b;
            if (more <= 0) return;
            set[p * 3 + u] += a * more;
            set[p * 3 + v] += b * more;
        }

        private int deep(int p) {
            return layer == null ? layers()[p] : layer[p];
        }

        private int[] layer;

        private int[] layers() {
            layer = new int[nodes];
            for (int i = 0; i < n; i++) layer[patch[i]] = at[i * 3 + axis];
            return layer;
        }

        double[] center(int p) {
            double[] o = new double[3];
            o[axis] = plane[p];
            o[u] = cu[p];
            o[v] = cv[p];
            return o;
        }

        int[] beyond(int p) {
            int root = p;
            while (parent[root] >= 0) root = parent[root];
            boolean swap = !(model && root == nodes - 1) && m[p] * 2 > m[root];
            int[] out = new int[n];
            int c = 0;
            for (int i = 0; i < n; i++) {
                int q = rank[patch[i]];
                boolean in = q >= rank[p] && q < rank[p] + span[p];
                if (swap ? !in && q >= rank[root] && q < rank[root] + span[root] : in) out[c++] = i;
            }
            return Arrays.copyOf(out, c);
        }
    }

    /** 坐标查编号，没有是 -1。 */
    private static final class Index {
        private long[] keys;
        private int[] values;
        private int size;

        Index(int expect) {
            int c = Math.max(16, Integer.highestOneBit(expect) * 4);
            keys = new long[c];
            values = new int[c];
        }

        private int slot(long k) {
            long h = k * 0x9E3779B97F4A7C15L;
            int m = keys.length - 1, i = (int) (h ^ h >>> 32) & m;
            while (values[i] != 0 && keys[i] != k) i = i + 1 & m;
            return i;
        }

        int get(long k) {
            return values[slot(k)] - 1;
        }

        void put(long k, int v) {
            if (size * 2 >= keys.length) {
                long[] a = keys;
                int[] b = values;
                keys = new long[a.length * 2];
                values = new int[a.length * 2];
                for (int i = 0; i < a.length; i++) if (b[i] != 0) {
                    int t = slot(a[i]);
                    keys[t] = a[i];
                    values[t] = b[i];
                }
            }
            int i = slot(k);
            if (values[i] == 0) size++;
            keys[i] = k;
            values[i] = v + 1;
        }
    }

    private static int find(int[] up, int i) {
        while (up[i] != i) i = up[i] = up[up[i]];
        return i;
    }

    private static void join(int[] up, int a, int b) {
        if (b >= 0) up[find(up, a)] = find(up, b);
    }
}
