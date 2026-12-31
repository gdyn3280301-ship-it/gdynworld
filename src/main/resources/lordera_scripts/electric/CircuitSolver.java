package core.electric;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 节点电压法（MNA / Modified Nodal Analysis）线性直流瞬态电路求解器。
 * 公共脚本 API：纯 Java、零 MC 依赖，任何外部脚本或附属均可直接构造网络并求解。
 */
public final class CircuitSolver {
    /** 支路定义：由 a 指向 b，正电流表示从 a 流向 b。 */
    public static final class Branch {
        public final int a, b;
        public double resistance;
        public double emf;
        public double current;
        public double power;

        public Branch(int a, int b, double resistance, double emf) {
            this.a = a;
            this.b = b;
            this.resistance = Math.max(1e-4, resistance);
            this.emf = emf;
        }
    }

    /** 双绕组理想变压器：一次侧 (p1, p2)，二次侧 (s1, s2)，变比 ratio = Vs / Vp。 */
    public static final class Transformer {
        public final int p1, p2, s1, s2;
        public double ratio;
        public double primaryCurrent;
        public double secondaryCurrent;

        public Transformer(int p1, int p2, int s1, int s2, double ratio) {
            this.p1 = p1;
            this.p2 = p2;
            this.s1 = s1;
            this.s2 = s2;
            this.ratio = ratio == 0 ? 1.0 : ratio;
        }
    }

    private static final double LEAK = 1e-9;

    // Per-solver workspace. The grid keeps up to 16 solvers, so cap retained matrices at 8 MiB total.
    private static final int RETAIN_DIM = 256;
    private double[][] matrix = new double[0][];
    private double[] vector = new double[0];
    private int[] indices = new int[0];

    private int nodeCount;
    private boolean[] grounded = new boolean[16];
    private double[] voltage = new double[16];
    private final List<Branch> branches = new ArrayList<>();
    private final List<Transformer> transformers = new ArrayList<>();

    public void reset(int nodes) {
        this.nodeCount = nodes;
        if (grounded.length < nodes) {
            grounded = new boolean[Math.max(16, nodes * 2)];
            voltage = new double[Math.max(16, nodes * 2)];
        }
        Arrays.fill(grounded, 0, nodes, false);
        Arrays.fill(voltage, 0, nodes, 0.0);
        branches.clear();
        transformers.clear();
    }

    public void ground(int node) {
        if (node >= 0 && node < nodeCount) grounded[node] = true;
    }

    public Branch addBranch(int a, int b, double resistance, double emf) {
        Branch br = new Branch(a, b, resistance, emf);
        branches.add(br);
        return br;
    }

    /** 电容器伴随模型（向后欧拉）：prevVoltage = V(a) - V(b)。 */
    public Branch addCapacitor(int a, int b, double capacitance, double dt, double prevVoltage) {
        double rEq = dt / Math.max(1e-9, capacitance);
        return addBranch(a, b, rEq, -prevVoltage);
    }

    /** 电容器伴随模型（梯形法，零数值阻尼，支持真实 LC 谐振）：prevV = V(a)-V(b), prevI = I(a->b)。 */
    public Branch addCapacitorTrap(int a, int b, double capacitance, double dt, double prevV, double prevI) {
        double rEq = dt / (2.0 * Math.max(1e-9, capacitance));
        return addBranch(a, b, rEq, -(prevV + rEq * prevI));
    }

    /** 电感器伴随模型（梯形法，零数值阻尼，支持真实 LC 谐振）：prevV = V(a)-V(b), prevI = I(a->b)。 */
    public Branch addInductorTrap(int a, int b, double inductance, double dt, double prevV, double prevI) {
        double rEq = (2.0 * Math.max(1e-9, inductance)) / Math.max(1e-9, dt);
        return addBranch(a, b, rEq, rEq * prevI + prevV);
    }

    public Transformer addTransformer(int p1, int p2, int s1, int s2, double ratio) {
        Transformer tr = new Transformer(p1, p2, s1, s2, ratio);
        transformers.add(tr);
        return tr;
    }

    public double voltage(int node) {
        return node >= 0 && node < nodeCount ? voltage[node] : 0.0;
    }

    public List<Branch> branches() {
        return branches;
    }

    public List<Transformer> transformers() {
        return transformers;
    }

    public void solve() { solve(null); }

    public void solve(Batch executor) {
        int n = nodeCount;
        if (n <= 0) {
            plan = null;
            stats = new Stats(0,0,0,0,builds,hits,localBuilds);
            return;
        }

        if (indices.length < n) indices = new int[n];
        int[] varIndex = indices;
        int freeNodes = 0;
        for (int i = 0; i < n; i++) {
            varIndex[i] = grounded[i] ? -1 : freeNodes++;
        }
        int m = transformers.size();
        int dim = freeNodes + m;
        if (dim == 0) {
            plan = null;
            stats = new Stats(0,0,0,0,builds,hits,localBuilds);
            updateBranchResults();
            return;
        }

        double[] sol;
        if (dim >= SPARSE_AT) {
            sol = sparse(freeNodes, dim, executor);
        } else {
            plan = null;
            sol = dense(n, freeNodes, dim, m, varIndex);
            if (stats.dimension != dim || stats.regions != 0)
                stats = new Stats(dim, 0, 0, 0, builds, hits, localBuilds);
        }
        for (int i = 0; i < n; i++) {
            int idx = varIndex[i];
            voltage[i] = idx >= 0 && Double.isFinite(sol[idx]) ? sol[idx] : 0.0;
        }
        for (int k = 0; k < m; k++) {
            Transformer tr = transformers.get(k);
            double is = Double.isFinite(sol[freeNodes + k]) ? sol[freeNodes + k] : 0.0;
            tr.secondaryCurrent = is;
            tr.primaryCurrent = tr.ratio * is;
        }
        updateBranchResults();
    }

    private double[] dense(int n, int freeNodes, int dim, int m, int[] varIndex) {
        if (matrix.length < dim) {
            int capacity = Math.min(RETAIN_DIM, Math.max(dim, matrix.length * 2));
            matrix = new double[capacity][capacity];
            vector = new double[capacity];
        } else {
            for (int i = 0; i < dim; i++) Arrays.fill(matrix[i], 0, dim, 0.0);
            Arrays.fill(vector, 0, dim, 0.0);
        }
        double[][] a = matrix;
        double[] rhs = vector;
        for (int i = 0; i < freeNodes; i++) {
            a[i][i] += LEAK;
        }

        for (Branch br : branches) {
            double g = 1.0 / br.resistance;
            double isrc = br.emf * g;
            int iu = br.a >= 0 && br.a < n ? varIndex[br.a] : -1;
            int iv = br.b >= 0 && br.b < n ? varIndex[br.b] : -1;
            if (iu >= 0) {
                a[iu][iu] += g;
                rhs[iu] -= isrc;
            }
            if (iv >= 0) {
                a[iv][iv] += g;
                rhs[iv] += isrc;
            }
            if (iu >= 0 && iv >= 0) {
                a[iu][iv] -= g;
                a[iv][iu] -= g;
            }
        }

        for (int k = 0; k < m; k++) {
            Transformer tr = transformers.get(k);
            int row = freeNodes + k;
            double r = tr.ratio;
            int p1 = tr.p1 >= 0 && tr.p1 < n ? varIndex[tr.p1] : -1;
            int p2 = tr.p2 >= 0 && tr.p2 < n ? varIndex[tr.p2] : -1;
            int s1 = tr.s1 >= 0 && tr.s1 < n ? varIndex[tr.s1] : -1;
            int s2 = tr.s2 >= 0 && tr.s2 < n ? varIndex[tr.s2] : -1;

            if (p1 >= 0) { a[p1][row] += r; a[row][p1] += r; }
            if (p2 >= 0) { a[p2][row] -= r; a[row][p2] -= r; }
            if (s1 >= 0) { a[s1][row] -= 1; a[row][s1] -= 1; }
            if (s2 >= 0) { a[s2][row] += 1; a[row][s2] += 1; }
            a[row][row] -= 1e-6;
        }

        return gaussianElimination(a, rhs, dim);
    }

    /** Blocking executor supplied by the host. Standalone callers need no game classes. */
    @FunctionalInterface
    public interface Batch {
        void run(int count, int grain, java.util.function.IntConsumer work);
    }

    public record Stats(int dimension, int regions, int ports, int seriesPivots,
                        long factorizations, long reuses, long localBuilds) {}
    public Stats stats() { return stats; }
    private Stats stats = new Stats(0,0,0,0,0,0,0);
    private long builds, hits, localBuilds;
    public static final int SPARSE_AT = 128;
    private Plan plan;

    // Each symmetric row is assembled once. No dense n*n allocation on the large-grid path.
    private static final class Row {
        double diagonal;
        final java.util.HashMap<Integer,Double> off = new java.util.HashMap<>();
        void add(int j, double value) { off.merge(j, value, Double::sum); }
    }

    private static Row[] rows(int n) {
        Row[] result = new Row[n];
        for (int i = 0; i < n; i++) result[i] = new Row();
        return result;
    }

    private static void link(Row[] a, int i, int j, double v) {
        if (i < 0 || j < 0) return;
        if (i == j) { a[i].diagonal += 2 * v; return; }
        a[i].add(j, v);
        a[j].add(i, v);
    }

    private record Pivot(int row, double inverse, int[] to, double[] multipliers) {
        void forward(double[] x) {
            double v = x[row];
            for (int k = 0; k < to.length; k++) x[to[k]] -= v * multipliers[k];
            x[row] = v * inverse;
        }
        void back(double[] x) {
            double v = x[row];
            for (int k = 0; k < to.length; k++) v -= multipliers[k] * x[to[k]];
            x[row] = v;
        }
    }

    /** Optional host CSR backend for highly interconnected separators. */
    @FunctionalInterface
    public interface Iterative {
        boolean solve(int[] rows, int[] cols, double[] values, double[] rhs, double[] x, boolean positive);
    }
    private final Iterative fallback;
    public CircuitSolver() { this(null); }
    public CircuitSolver(Iterative fallback) { this.fallback = fallback; }

    private static final class Tail {
        final Iterative backend;
        final int[] ids, row, col;
        final double[] a, scale, rhs, x;
        boolean positive = true;

        Tail(Row[] source, int count, Iterative backend) {
            this.backend = backend;
            ids = new int[count];
            row = new int[count+1];
            scale = new double[count];
            rhs = new double[count];
            x = new double[count];
            int[] index = new int[source.length];
            int n = 0;
            for (int i = 0; i < source.length; i++) if (source[i] != null) {
                ids[n] = i;
                index[i] = n;
                row[n+1] = Math.addExact(row[n], 1 + source[i].off.size());
                double d = source[i].diagonal;
                positive &= d > 0;
                scale[n++] = 1 / Math.sqrt(Math.max(1e-18, Math.abs(d)));
            }
            a = new double[row[count]];
            col = new int[a.length];
            for (int i = 0; i < count; i++) {
                int k = row[i];
                Row r = source[ids[i]];
                col[k] = i;
                a[k++] = r.diagonal * scale[i] * scale[i];
                for (var e : r.off.entrySet()) {
                    int j = index[e.getKey()];
                    col[k] = j;
                    a[k++] = e.getValue() * scale[i] * scale[j];
                }
            }
        }

        void solve(double[] b) {
            for (int i = 0; i < ids.length; i++) rhs[i] = b[ids[i]] * scale[i];
            if (!backend.solve(row, col, a, rhs, x, positive))
                throw new ArithmeticException("Circuit separator did not converge");
            for (int i = 0; i < ids.length; i++) b[ids[i]] = x[i] * scale[i];
        }
    }

    // Eliminate low degrees first. A degree-two wire becomes an exact two-port equivalent,
    // including LEAK and any injected current. Reverse substitution recovers every original tap.
    private static final class Factor {
        final Pivot[] order;
        int series, used;
        Tail tail;

        private static long key(Row[] a, int i) {
            return ((long)a[i].off.size() << 32) | i;
        }

        Factor(Row[] a, int count, Iterative fallback) {
            order = new Pivot[count];
            var queue = new java.util.TreeSet<Long>();
            for (int i = 0; i < count; i++) queue.add(key(a, i));
            for (int step = 0; step < count; step++) {
                int i = queue.pollFirst().intValue();
                Row row = a[i];
                if (!Double.isFinite(row.diagonal) || Math.abs(row.diagonal) < 1e-18)
                    throw new ArithmeticException("Invalid circuit pivot");
                int degree = row.off.size();
                // Stop before a high-valence pivot turns a sparse backbone into a clique.
                if (fallback != null && degree > 64 && count-step > 384) {
                    tail = new Tail(a, count-step, fallback);
                    break;
                }
                used++;
                if (degree == 2) series++;
                int[] to = new int[degree];
                double[] weights = new double[degree];
                int k = 0;
                for (var entry : row.off.entrySet()) {
                    int j = entry.getKey();
                    to[k] = j;
                    weights[k++] = entry.getValue();
                    if (j < count) queue.remove(key(a,j));
                    a[j].off.remove(i);
                }
                for (int u = 0; u < degree; u++) {
                    int j = to[u];
                    double f = weights[u] / row.diagonal;
                    a[j].diagonal -= f * weights[u];
                    for (int v = u + 1; v < degree; v++)
                        link(a, j, to[v], -f * weights[v]);
                    weights[u] = f;
                }
                for (int j : to) if (j < count) queue.add(key(a,j));
                order[step] = new Pivot(i, 1 / row.diagonal, to, weights);
                a[i] = null;
            }
        }
        void forward(double[] x) {
            for (int i = 0; i < used; i++) order[i].forward(x);
            if (tail != null) tail.solve(x);
        }
        void back(double[] x) { for (int i = used - 1; i >= 0; i--) order[i].back(x); }
    }

    /** Local indices [0, interior) are private; the remaining entries mirror separator nodes. */
    private static final class Region {
        final int[] ids;
        final int interior;
        final double[] work;
        Factor factor;
        Row[] schur;
        boolean dirty = true;

        Region(List<Integer> cells, Row[] a, int[] group, int[] slot) {
            interior = cells.size();
            var ports = new java.util.LinkedHashSet<Integer>();
            for (int i : cells) for (int j : a[i].off.keySet()) if (group[j] < 0) ports.add(j);
            ids = new int[interior + ports.size()];
            int k = 0;
            for (int i : cells) { slot[i] = k; ids[k++] = i; }
            for (int j : ports) ids[k++] = j;
            work = new double[ids.length];
        }

        void factor(Row[] a, int[] group, int[] slot) {
            var ports = new java.util.HashMap<Integer,Integer>();
            for (int k = interior; k < ids.length; k++) ports.put(ids[k], k);
            Row[] local = rows(ids.length);
            for (int k = 0; k < interior; k++) {
                Row row = a[ids[k]];
                local[k].diagonal = row.diagonal;
                for (var e : row.off.entrySet()) {
                    int j = e.getKey();
                    int index = group[j] < 0 ? ports.get(j) : slot[j];
                    if (index > k) link(local, k, index, e.getValue());
                }
            }
            factor = new Factor(local, interior, null);
            schur = local;
        }

        void merge(Row[] reduced, int[] slot) {
            for (int k = interior; k < ids.length; k++) {
                Row row = schur[k];
                int i = slot[ids[k]];
                reduced[i].diagonal += row.diagonal;
                for (var e : row.off.entrySet()) if (e.getKey() > k)
                    link(reduced, i, slot[ids[e.getKey()]], e.getValue());
            }
        }

        void forward(double[] rhs) {
            for (int i = 0; i < interior; i++) work[i] = rhs[ids[i]];
            Arrays.fill(work, interior, ids.length, 0);
            factor.forward(work);
        }
        void back(double[] result) {
            for (int i = interior; i < ids.length; i++) work[i] = result[ids[i]];
            factor.back(work);
            for (int i = 0; i < interior; i++) result[ids[i]] = work[i];
        }
    }

    private static final class Plan {
        final int free;
        final int[] endpoints;
        final double[] values, rhs;
        final int[] group, slot, ports;
        final Region[] regions;
        final double[] reduced;
        Factor backbone;
        int series;

        Plan(int n, int free, int[] endpoints, double[] values, Row[] a) {
            this.free = free;
            this.endpoints = endpoints;
            this.values = values;
            rhs = new double[n];
            group = new int[n];
            slot = new int[n];
            Arrays.fill(group, -1);
            // Bounded BFS clusters follow connectivity, even across chunks/ships.
            // High-degree buses stay on the separator to avoid forming large cliques.
            int[] queue = new int[128];
            int clusters = 0;
            for (int seed = 0; seed < n; seed++) {
                if (group[seed] >= 0 || a[seed].off.size() > 16) continue;
                int end = 1;
                queue[0] = seed;
                group[seed] = clusters;
                for (int head = 0; head < end && end < queue.length; head++) {
                    for (int j : a[queue[head]].off.keySet()) {
                        if (group[j] >= 0 || a[j].off.size() > 16) continue;
                        group[j] = clusters;
                        queue[end++] = j;
                        if (end == queue.length) break;
                    }
                }
                clusters++;
            }
            for (int i = 0; i < n; i++) {
                if (group[i] < 0) continue;
                for (int j : a[i].off.keySet()) {
                    if (group[j] >= 0 && group[i] != group[j]) {
                        group[i] = -1;
                        break;
                    }
                }
            }
            // A region with too many exposed pins is cheaper left sparse on the backbone.
            int[] boundary = new int[clusters];
            for (int i = 0; i < n; i++) if (group[i] >= 0)
                for (int j : a[i].off.keySet()) if (group[j] < 0) boundary[group[i]]++;
            for (int i = 0; i < n; i++) if (group[i] >= 0 && boundary[group[i]] > 64)
                group[i] = -1;
            var lists = new ArrayList<List<Integer>>(clusters);
            for (int k = 0; k < clusters; k++) lists.add(new ArrayList<>());
            int count = 0;
            for (int i = 0; i < n; i++) {
                if (group[i] < 0) slot[i] = count++;
                else lists.get(group[i]).add(i);
            }
            ports = new int[count];
            for (int i = 0; i < n; i++) if (group[i] < 0) ports[slot[i]] = i;
            reduced = new double[count];
            lists.removeIf(List::isEmpty);
            regions = new Region[lists.size()];
            for (int k = 0; k < lists.size(); k++) {
                for (int i : lists.get(k)) group[i] = k;
                regions[k] = new Region(lists.get(k), a, group, slot);
            }
        }

        void dirty(int i) {
            if (i >= 0 && group[i] >= 0) regions[group[i]].dirty = true;
        }

        void batch(Batch executor, java.util.function.IntConsumer task) {
            if (executor != null && regions.length > 1) executor.run(regions.length, 1, task);
            else for (int i = 0; i < regions.length; i++) task.accept(i);
        }

        int refactor(Row[] a, Batch executor, Iterative fallback) {
            batch(executor, i -> {
                if (regions[i].dirty) regions[i].factor(a, group, slot);
            });
            Row[] core = rows(ports.length);
            for (int k = 0; k < ports.length; k++) {
                Row row = a[ports[k]];
                core[k].diagonal = row.diagonal;
                for (var e : row.off.entrySet()) {
                    int j = e.getKey();
                    if (group[j] < 0 && slot[j] > k) link(core,k,slot[j],e.getValue());
                }
            }
            int changed = 0;
            series = 0;
            for (Region region : regions) {
                region.merge(core, slot);
                if (region.dirty) changed++;
                region.dirty = false;
                series += region.factor.series;
            }
            backbone = new Factor(core, ports.length, fallback);
            series += backbone.series;
            return changed;
        }

        double[] solve(Batch executor) {
            batch(executor, i -> regions[i].forward(rhs));
            for (int i = 0; i < ports.length; i++) reduced[i] = rhs[ports[i]];
            for (Region r : regions) for (int k = r.interior; k < r.ids.length; k++)
                reduced[slot[r.ids[k]]] += r.work[k];
            backbone.forward(reduced);
            backbone.back(reduced);
            for (int i = 0; i < ports.length; i++) rhs[ports[i]] = reduced[i];
            batch(executor, i -> regions[i].back(rhs));
            return rhs;
        }
    }
    private int index(int node) { return node >= 0 && node < nodeCount ? indices[node] : -1; }

    private boolean sameLayout(Plan p, int free, int dim) {
        if (p == null || p.free != free || p.rhs.length != dim
                || p.values.length != branches.size() + transformers.size()) return false;
        int at = 0;
        for (Branch b : branches) {
            if (p.endpoints[at++] != index(b.a) || p.endpoints[at++] != index(b.b)) return false;
        }
        for (Transformer t : transformers) {
            if (p.endpoints[at++] != index(t.p1) || p.endpoints[at++] != index(t.p2)
                    || p.endpoints[at++] != index(t.s1) || p.endpoints[at++] != index(t.s2)) return false;
        }
        return true;
    }

    private double[] sparse(int free, int dim, Batch executor) {
        Plan p = plan;
        boolean fresh = !sameLayout(p, free, dim);
        int bCount = branches.size();
        int[] ends = fresh ? new int[2*bCount + 4*transformers.size()] : p.endpoints;
        double[] values = fresh ? new double[bCount + transformers.size()] : p.values;
        // Invalidate before mutating a cached factor. A failed build must never look current.
        plan = null;
        boolean changed = fresh;
        for (int k = 0; k < bCount; k++) {
            Branch b = branches.get(k);
            if (fresh) {
                ends[2*k] = index(b.a);
                ends[2*k+1] = index(b.b);
            } else if (values[k] != b.resistance) {
                p.dirty(ends[2*k]);
                p.dirty(ends[2*k+1]);
                changed = true;
            }
            values[k] = b.resistance;
        }
        for (int k = 0; k < transformers.size(); k++) {
            Transformer t = transformers.get(k);
            int at = 2*bCount + 4*k;
            if (fresh) {
                ends[at] = index(t.p1);
                ends[at+1] = index(t.p2);
                ends[at+2] = index(t.s1);
                ends[at+3] = index(t.s2);
            } else if (values[bCount+k] != t.ratio) {
                p.dirty(free+k);
                p.dirty(ends[at]);
                p.dirty(ends[at+1]);
                changed = true;
            }
            values[bCount+k] = t.ratio;
        }
        if (changed) {
            Row[] a = rows(dim);
            for (int i = 0; i < free; i++) a[i].diagonal = LEAK;
            for (int k = 0; k < bCount; k++) {
                double g = 1 / values[k];
                int u = ends[2*k], v = ends[2*k+1];
                if (u == v) continue;
                if (u >= 0) a[u].diagonal += g;
                if (v >= 0) a[v].diagonal += g;
                link(a,u,v,-g);
            }
            for (int k = 0; k < transformers.size(); k++) {
                int at = 2*bCount + 4*k, row = free+k;
                a[row].diagonal = -1e-6;
                link(a, row, ends[at], values[bCount+k]);
                link(a, row, ends[at+1], -values[bCount+k]);
                link(a, row, ends[at+2], -1);
                link(a, row, ends[at+3], 1);
            }
            if (fresh) p = new Plan(dim, free, ends, values, a);
            localBuilds += p.refactor(a, executor, fallback);
            builds++;
        } else hits++;
        Arrays.fill(p.rhs, 0);
        for (int k = 0; k < bCount; k++) {
            Branch b = branches.get(k);
            int u = ends[2*k], v = ends[2*k+1];
            if (u == v) continue;
            double injected = b.emf * (1 / b.resistance);
            if (u >= 0) p.rhs[u] -= injected;
            if (v >= 0) p.rhs[v] += injected;
        }
        double[] solution = p.solve(executor);
        for (double v : solution) if (!Double.isFinite(v))
            throw new ArithmeticException("Non-finite sparse circuit solution");
        plan = p;
        stats = new Stats(dim, p.regions.length, p.ports.length, p.series, builds, hits, localBuilds);
        return solution;
    }

    private void updateBranchResults() {
        for (Branch br : branches) {
            double va = voltage(br.a);
            double vb = voltage(br.b);
            double i = (va - vb + br.emf) / br.resistance;
            br.current = Double.isFinite(i) ? i : 0.0;
            br.power = br.current * br.current * br.resistance;
        }
    }

    private static double[] gaussianElimination(double[][] a, double[] b, int n) {
        for (int p = 0; p < n; p++) {
            int max = p;
            double best = Math.abs(a[p][p]);
            for (int i = p + 1; i < n; i++) {
                double v = Math.abs(a[i][p]);
                if (v > best) {
                    best = v;
                    max = i;
                }
            }
            if (best < 1e-14) continue;
            if (max != p) {
                double[] tmp = a[p]; a[p] = a[max]; a[max] = tmp;
                double t = b[p]; b[p] = b[max]; b[max] = t;
            }
            double piv = a[p][p];
            for (int i = p + 1; i < n; i++) {
                double factor = a[i][p] / piv;
                if (factor == 0.0) continue;
                b[i] -= factor * b[p];
                double[] ai = a[i], ap = a[p];
                for (int j = p + 1; j < n; j++) {
                    ai[j] -= factor * ap[j];
                }
            }
        }
        double[] x = b; // Back substitution consumes each RHS entry before overwriting it.
        for (int i = n - 1; i >= 0; i--) {
            double sum = b[i];
            double[] ai = a[i];
            for (int j = i + 1; j < n; j++) {
                sum -= ai[j] * x[j];
            }
            double diag = ai[i];
            x[i] = Math.abs(diag) > 1e-14 ? sum / diag : 0.0;
        }
        return x;
    }
}
