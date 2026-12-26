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

    public void solve() {
        int n = nodeCount;
        if (n <= 0) return;

        int[] varIndex = new int[n];
        int freeNodes = 0;
        for (int i = 0; i < n; i++) {
            varIndex[i] = grounded[i] ? -1 : freeNodes++;
        }
        int m = transformers.size();
        int dim = freeNodes + m;
        if (dim == 0) {
            updateBranchResults();
            return;
        }

        double[][] a = new double[dim][dim];
        double[] rhs = new double[dim];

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

        double[] sol = gaussianElimination(a, rhs, dim);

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
        double[] x = new double[n];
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
