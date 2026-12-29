package com.gaodynasty.gdynworld.internal.physics.solver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 刚体世界：不认识 Minecraft，只有方块位图地形、物体和铰链。单位是格、秒、质量单位。
 * <p>
 * 一步：粗筛 → 窄相（配上一步的冲量）→ 分岛休眠 → 图着色分块 → 几个子步（软约束，再松弛一遍）→ 弹性 → 高速扫掠。
 * 位置用 double，求解用相对这一步起点的 float，离原点多远都一样准。
 * 分块方式和线程数无关，所以几个线程跑结果逐位相同。
 * <p>
 * 物体 0 是地形。所有修改方法只能在两步之间调。
 */
public final class World {
    /** 接触提前量：离多近就开始当接触。 */
    private static final float MARGIN = 0.02F;
    private static final float SLEEP_SPEED = 0.05F, SLEEP_TIME = 0.5F, BOUNCE = 1F;
    /** 每条接触记录的数：法线 3、点 4×(x y z 间距)、冲量 4、切向冲量 3、扭转 1、点在 A 里的位置 4×3、摩擦、弹性。 */
    private static final int NORMAL = 0, POINT = 3, IMPULSE = 19, TANGENT = 23, TWIST = 26, LOCAL = 27, FRICTION = 39, REST = 40,
            FAR = 41, GAP = 53, BASE = 57, TURN = 63, UP = 67, AGE = 70, MEDIUM = 71, REC = 72;
    /** 每根轴的速度上限：格/秒、弧度/秒。约束互相打架时最多这么快，不会飞到天边。 */
    private static final float MAX_SPEED = 400F, MAX_SPIN = 100F;
    private static final int COLORS = 60;
    private static final float ROLLING = 0.02F;

    // Body coordinates are relative to the centre of mass. Body 0 uses world coordinates.
    public interface Wear {
        void contact(int a, int b, double ax, double ay, double az, double bx, double by, double bz,
                     double work, float friction, boolean wheel);
    }
    public Wear wear;
    static final double MIN_SLIP = 2;
    private double[] slipWork = new double[0];
    private float[] wearRotation = new float[0];

    public boolean yielding;
    public interface Overload { void accept(int x, int y, int z, Object token, double amount); }
    public interface PairOverload {
        void accept(Object owner, int x, int y, int z, Object token, double damage);
    }
    public PairOverload pairOverload;
    public Overload overload;
    private final Pressure pressure = new Pressure();
    private final java.util.BitSet yieldingParts = new java.util.BitSet();
    private final java.util.BitSet hiddenParts = new java.util.BitSet();

    public void yieldingPart(int id, boolean enabled) { yieldingParts.set(id,enabled); }
    void hidePart(int id) { if (id > 0) hiddenParts.set(id); }
    public void restoreTerrain() { pressure.restore(); hiddenParts.clear(); }

    public final Grid terrain = new Grid(false);
    public double gravity = -9.81 * 2;
    public int substeps = 4;
    public boolean adaptive;
    private int passes = 4, holdPrecision;
    private float previousH;

    /** Physical thresholds only. Never change simulated time based on wall clock or CPU load. */
    private void precision(float dt) {
        int base = Math.max(1, substeps);
        int target = base;
        if (adaptive && base < 8) {
            for (int k = 0; k < awakeCount && target < 8; k++) {
                int i = awake[k];
                if (ghost[i]) continue;
                float radians = spin(i*8)*dt;
                if (radians > .65F) target = 8;
                else if (radians > .36F) target = Math.max(target, 6);
            }
            for (int k = 0; k < manifolds && target < 8; k++) {
                float approach = closing(k);
                if (approach > 36) target = 8;
                else if (approach > 18) target = Math.max(target, 6);
            }
            if (target >= passes) holdPrecision = 3;
            else if (holdPrecision > 0) {
                holdPrecision--;
                target = Math.min(8, passes);
            }
        } else holdPrecision = 0;
        passes = target;
        float h = dt / passes;
        if (previousH > 0 && previousH != h) {
            float scale = h / previousH;
            for (int k = 0; k < manifolds; k++) {
                int w = k * REC;
                for (int i = IMPULSE; i <= TWIST; i++) mf[w+i] *= scale;
            }
        }
        previousH = h;
    }
    /**
     * 每个子步里铰链带修正解几遍、再松弛几遍。松弛少了，修正带进来的速度去不干净，长链条会越甩越歪。
     * 铰链数量少，多解几遍很便宜。
     */
    public int jointPasses = 2, jointRelax = 4;
    public boolean sleeping = true;
    public float terrainFriction = 0.6F, terrainRestitution;

    // ---- 物体 ----
    private int size = 1;
    private int[] free = new int[16];
    private int freeCount;
    Shape[] shape = new Shape[64];
    double[] pos = new double[64 * 3];
    // 每个动态刚体每子步共用一份限额，接触面越碎也不会叠加推出距离。
    private float[] groundShift = new float[64], groundTurn = new float[64];
    float[] q = new float[64 * 4], vel = new float[64 * 8], dlt = new float[64 * 8], invM = new float[64], invI = new float[64 * 6];
    /** 物体坐标里的惯性张量和它的逆。 */
    private float[] inertia = new float[64 * 6], invLocal = new float[64 * 6];
    private float[] force = new float[64 * 6], rot = new float[64 * 9], timer = new float[64], friction = new float[64], restitution = new float[64], gravityScale = new float[64];
    private double[] box = new double[64 * 6];
    private boolean[] alive = new boolean[64], round = new boolean[64], spins = new boolean[64], jointed = new boolean[64], ghost = new boolean[64];
    /** 睡在哪一岛，-1 = 醒着。 */
    private int[] set = new int[64];
    /** 属于哪几组、不碰哪几组，按位。 */
    private int[] group = new int[64], ignore = new int[64];
    private final List<int[]> sets = new ArrayList<>();
    private int[] freeSets = new int[0];
    private Object[] stash = new Object[64];
    private int[] awake = new int[64], where = new int[64];
    private int awakeCount;

    private final Broad broad = new Broad();
    final List<Joint> joints = new ArrayList<>();
    final List<Wheel> wheels = new ArrayList<>();
    /** 装了轮子的物体，包围盒要放宽多少。 */
    private float[] wide = new float[64];
    private final Set<Long> apart = new HashSet<>();

    // ---- 接触 ----
    private int[] ma = new int[256], mb = new int[256], mn = new int[256], pa = new int[256], pb = new int[256], pn = new int[256];
    private float[] mf = new float[256 * REC], pf = new float[256 * REC];
    private int manifolds, prevCount;
    private long[] hashKey = new long[1024];
    private int[] hashAt = new int[1024];
    private Out[] outs = new Out[0];

    // ---- 分块 ----
    private long[] mask = new long[64];
    private int[] color = new int[256], lane = new int[256];
    private float[] blocks = new float[0];
    private int[] blockBody = new int[0], blockManifold = new int[0];
    private final int[] colorStart = new int[COLORS + 2];
    private int blockCount;
    private int[] hardBlocks = new int[0];
    private final int[] hardStart = new int[COLORS + 2];
    private java.util.BitSet hardBody;
    private Joint[][] jointColors = new Joint[0][];
    private final Kernel kernel = Kernel.INSTANCE;
    private final Kernel plain = new Kernel();

    /** 上一步各阶段的纳秒：粗筛、窄相、准备、求解、收尾。 */
    public final long[] nanos = new long[5];
    /** 这一步扫掠时拦下的次数（累计）。 */
    public long swept;

    /** 在用向量指令（JVM 带了 {@code --add-modules jdk.incubator.vector}）。 */
    public static boolean simd() {
        return Kernel.INSTANCE.getClass() != Kernel.class;
    }

    public World() {
        q[3] = 1;
        alive[0] = true;
        set[0] = -1;
        rot[0] = rot[4] = rot[8] = 1;
    }

    // ==================== 物体 ====================

    /** 放一个会动的物体，(x,y,z) 是质心。 */
    public int add(Shape s, double x, double y, double z) {
        return add(s, x, y, z, true);
    }

    /** 放一个不动的物体。 */
    public int addStatic(Shape s, double x, double y, double z) {
        return add(s, x, y, z, false);
    }

    private int add(Shape s, double x, double y, double z, boolean dynamic) {
        // 全空了就从头发号：求解顺序跟着编号走，同样的摆法要算出同样的结果
        if (freeCount > 0 && freeCount == size - 1) for (int k = 0; k < freeCount; k++) free[k] = size - 1 - k;
        int i = freeCount > 0 ? free[--freeCount] : size++;
        grow(size);
        shape[i] = s;
        alive[i] = true;
        pos[i * 3] = x; pos[i * 3 + 1] = y; pos[i * 3 + 2] = z;
        q[i * 4] = q[i * 4 + 1] = q[i * 4 + 2] = 0;
        q[i * 4 + 3] = 1;
        Arrays.fill(vel, i * 8, i * 8 + 8, 0);
        Arrays.fill(dlt, i * 8, i * 8 + 8, 0);
        Arrays.fill(force, i * 6, i * 6 + 6, 0);
        friction[i] = 0.6F;
        restitution[i] = 0;
        gravityScale[i] = 1;
        ghost[i] = false;
        group[i] = ignore[i] = 0;
        wide[i] = 0;
        timer[i] = 0;
        set[i] = -1;
        stash[i] = null;
        where[i] = -1;
        if (s != null) s.refresh();
        group[0] = TERRAIN;
        if (dynamic) {
            mass(i);
            wakeOne(i);
        } else {
            invM[i] = 0;
            Arrays.fill(invI, i * 6, i * 6 + 6, 0);
            Arrays.fill(invLocal, i * 6, i * 6 + 6, 0);
        }
        pose(i);
        bounds(i, 0);
        if (s != null) broad.update(i, box);
        return i;
    }

    public void remove(int i) {
        yieldingParts.clear(i);
        hiddenParts.clear(i);
        wake(i);
        wakeTouching(box[i * 6], box[i * 6 + 1], box[i * 6 + 2], box[i * 6 + 3], box[i * 6 + 4], box[i * 6 + 5]);
        for (Joint j : List.copyOf(joints)) if (j.a == i || j.b == i) remove(j);
        for (Wheel w : List.copyOf(wheels)) {
            if (w.a == i) remove(w);
            else if (w.ground == i) w.ground = -1;
        }
        if (loads(i) != null) watch(i, null);
        cut(i, null);
        if (i < only.length) only[i] = 0;
        if (where[i] >= 0) drop(i);
        broad.remove(i);
        alive[i] = false;
        shape[i] = null;
        stash[i] = null;
        // 编号会被重用，旧接触不能留给新物体
        for (int k = 0; k < manifolds; k++) if (ma[k] == i || mb[k] == i) mn[k] = 0;
        if (freeCount == free.length) free = Arrays.copyOf(free, freeCount * 2);
        free[freeCount++] = i;
    }

    private void grow(int n) {
        broad.ensure(n);
        int c = shape.length;
        if (n <= c) return;
        c = Math.max(n, c * 2);
        shape = Arrays.copyOf(shape, c);
        pos = Arrays.copyOf(pos, c * 3);
        q = Arrays.copyOf(q, c * 4);
        vel = Arrays.copyOf(vel, c * 8);
        dlt = Arrays.copyOf(dlt, c * 8);
        groundShift = Arrays.copyOf(groundShift, c);
        groundTurn = Arrays.copyOf(groundTurn, c);
        invM = Arrays.copyOf(invM, c);
        invI = Arrays.copyOf(invI, c * 6);
        inertia = Arrays.copyOf(inertia, c * 6);
        invLocal = Arrays.copyOf(invLocal, c * 6);
        force = Arrays.copyOf(force, c * 6);
        rot = Arrays.copyOf(rot, c * 9);
        timer = Arrays.copyOf(timer, c);
        friction = Arrays.copyOf(friction, c);
        restitution = Arrays.copyOf(restitution, c);
        gravityScale = Arrays.copyOf(gravityScale, c);
        box = Arrays.copyOf(box, c * 6);
        alive = Arrays.copyOf(alive, c);
        round = Arrays.copyOf(round, c);
        spins = Arrays.copyOf(spins, c);
        jointed = Arrays.copyOf(jointed, c);
        ghost = Arrays.copyOf(ghost, c);
        wide = Arrays.copyOf(wide, c);
        group = Arrays.copyOf(group, c);
        ignore = Arrays.copyOf(ignore, c);
        set = Arrays.copyOf(set, c);
        stash = Arrays.copyOf(stash, c);
        awake = Arrays.copyOf(awake, c);
        where = Arrays.copyOf(where, c);
        mask = Arrays.copyOf(mask, c);
    }

    private void mass(int i) {
        Shape s = shape[i];
        invM[i] = (float) (1 / s.mass);
        double a = s.inertia[0], b = s.inertia[1], c = s.inertia[2], d = s.inertia[3], e = s.inertia[4], f = s.inertia[5];
        int o = i * 6;
        for (int k = 0; k < 6; k++) inertia[o + k] = (float) s.inertia[k];
        double u = b * c - f * f, v = e * f - d * c, w = d * f - e * b, det = 1 / (a * u + d * v + e * w);
        invLocal[o] = (float) (det * u);
        invLocal[o + 1] = (float) (det * (a * c - e * e));
        invLocal[o + 2] = (float) (det * (a * b - d * d));
        invLocal[o + 3] = (float) (det * v);
        invLocal[o + 4] = (float) (det * w);
        invLocal[o + 5] = (float) (det * (d * e - a * f));
        double big = Math.max(a, Math.max(b, c));
        spins[i] = Math.abs(a - b) + Math.abs(b - c) + Math.abs(d) + Math.abs(e) + Math.abs(f) > 1e-4 * big;
    }

    /** 由四元数更新旋转矩阵和世界惯量。 */
    private void pose(int i) {
        int o = i * 4;
        matrix(q[o], q[o + 1], q[o + 2], q[o + 3], rot, i * 9);
        if (invM[i] == 0) return;
        float[] r = rot, l = invLocal;
        int m = i * 9, k = i * 6;
        float a = l[k], b = l[k + 1], c = l[k + 2], d = l[k + 3], e = l[k + 4], f = l[k + 5];
        float r0 = r[m], r1 = r[m + 1], r2 = r[m + 2], r3 = r[m + 3], r4 = r[m + 4], r5 = r[m + 5], r6 = r[m + 6], r7 = r[m + 7], r8 = r[m + 8];
        float t0 = r0 * a + r1 * d + r2 * e, t1 = r0 * d + r1 * b + r2 * f, t2 = r0 * e + r1 * f + r2 * c;
        float t3 = r3 * a + r4 * d + r5 * e, t4 = r3 * d + r4 * b + r5 * f, t5 = r3 * e + r4 * f + r5 * c;
        float t6 = r6 * a + r7 * d + r8 * e, t7 = r6 * d + r7 * b + r8 * f, t8 = r6 * e + r7 * f + r8 * c;
        invI[k] = t0 * r0 + t1 * r1 + t2 * r2;
        invI[k + 1] = t3 * r3 + t4 * r4 + t5 * r5;
        invI[k + 2] = t6 * r6 + t7 * r7 + t8 * r8;
        invI[k + 3] = t0 * r3 + t1 * r4 + t2 * r5;
        invI[k + 4] = t0 * r6 + t1 * r7 + t2 * r8;
        invI[k + 5] = t3 * r6 + t4 * r7 + t5 * r8;
    }

    static void matrix(float x, float y, float z, float w, float[] r, int o) {
        r[o] = 1 - 2 * (y * y + z * z); r[o + 1] = 2 * (x * y - w * z); r[o + 2] = 2 * (x * z + w * y);
        r[o + 3] = 2 * (x * y + w * z); r[o + 4] = 1 - 2 * (x * x + z * z); r[o + 5] = 2 * (y * z - w * x);
        r[o + 6] = 2 * (x * z - w * y); r[o + 7] = 2 * (y * z + w * x); r[o + 8] = 1 - 2 * (x * x + y * y);
    }

    static void rotate(float[] q, int o, float[] v, float[] out) {
        float x = q[o], y = q[o + 1], z = q[o + 2], w = q[o + 3], a = v[0], b = v[1], c = v[2];
        float tx = 2 * (y * c - z * b), ty = 2 * (z * a - x * c), tz = 2 * (x * b - y * a);
        out[0] = a + w * tx + y * tz - z * ty;
        out[1] = b + w * ty + z * tx - x * tz;
        out[2] = c + w * tz + x * ty - y * tx;
    }

    /** 世界包围盒，按这一步可能走的距离放宽。 */
    private void bounds(int i, float dt) {
        Shape s = shape[i];
        int o = i * 6, r = i * 9, v = i * 8;
        if (s == null) {
            for (int d = 0; d < 3; d++) box[o + d] = box[o + 3 + d] = pos[i * 3 + d];
            return;
        }
        float cx = (s.lo[0] + s.hi[0]) * 0.5F, cy = (s.lo[1] + s.hi[1]) * 0.5F, cz = (s.lo[2] + s.hi[2]) * 0.5F;
        float hx = s.hi[0] - cx, hy = s.hi[1] - cy, hz = s.hi[2] - cz;
        float turn = dt * (float) Math.sqrt(vel[v + 3] * vel[v + 3] + vel[v + 4] * vel[v + 4] + vel[v + 5] * vel[v + 5]) * s.radius;
        for (int d = 0; d < 3; d++) {
            float a = rot[r + d * 3], b = rot[r + d * 3 + 1], c = rot[r + d * 3 + 2];
            double m = pos[i * 3 + d] + a * cx + b * cy + c * cz, h = wide[i] + Math.abs(a) * hx + Math.abs(b) * hy + Math.abs(c) * hz + MARGIN + Math.min(turn, s.thin);
            float move = Math.max(-s.thin, Math.min(s.thin, vel[v + d] * dt));
            box[o + d] = m - h + Math.min(0, move);
            box[o + 3 + d] = m + h + Math.max(0, move);
        }
    }

    /** 地形和生物替身占的组。 */
    public static final int TERRAIN = 1, LIVING = 2;

    /** 分组：自己属于哪几组，不碰哪几组。一方不碰另一方，两边就都不碰。 */
    public void filter(int i, int group, int ignore) {
        if (this.group[i] == group && this.ignore[i] == ignore) return;
        this.group[i] = group;
        this.ignore[i] = ignore;
        wake(i);
        int o = i * 6;
        wakeTouching(box[o], box[o + 1], box[o + 2], box[o + 3], box[o + 4], box[o + 5]);
    }

    // ---- 隔着门的两半 ----

    private Cut[] cuts = new Cut[0];
    private int[] twins = new int[0];
    private final List<Mirror> mirrors = new ArrayList<>(0);

    /** 只碰得到这一个物体的，0 是谁都碰。 */
    private int[] only = new int[0];

    /** 照 {@link Cut} 放一圈门框，只挡 {@code body}。用 {@link #remove(int)} 收掉。 */
    public int frame(int body, Cut c) {
        Shape s = c.frame();
        int i = addStatic(s, c.x + s.com[0], c.y + s.com[1], c.z + s.com[2]);
        if (only.length <= i) only = Arrays.copyOf(only, shape.length);
        only[i] = body;
        return i;
    }

    /** Static snapshot of exit terrain. A negative owner selects the opposite side of the cut. */
    public int exitTerrain(int body, Shape terrainShape, double x, double y, double z, Cut reverse) {
        int i = addStatic(terrainShape,x+terrainShape.com[0],y+terrainShape.com[1],z+terrainShape.com[2]);
        if (only.length <= i) only = Arrays.copyOf(only,shape.length);
        only[i] = -body;
        cut(i,reverse);
        return i;
    }

    private Cut pairCut(int body, int other) {
        return other < only.length && only[other] < 0 ? null : cut(body);
    }

    private boolean aside(int a, int b) {
        return a < only.length && only[a] != 0 && Math.abs(only[a]) != b || b < only.length && only[b] != 0 && Math.abs(only[b]) != a;
    }

    private Cut cut(int i) {
        return i < cuts.length ? cuts[i] : null;
    }

    /** 这个物体只有门面前的那一截碰得到东西，null 是整个都在。 */
    public void cut(int i, Cut c) {
        if (c == null && cut(i) == null) return;
        if (cuts.length <= i) cuts = Arrays.copyOf(cuts, shape.length);
        cuts[i] = c;
    }

    /** 两个一模一样的物体当成一个：B 的运动是 A 的转过一个角度。互相不碰。 */
    public Mirror mirror(int a, int b) {
        Mirror m = new Mirror(a, b);
        if (twins.length <= Math.max(a, b)) twins = Arrays.copyOf(twins, shape.length);
        twins[a] = b;
        twins[b] = a;
        mirrors.add(m);
        return link(m);
    }

    private void join() {
        for (int k = 0; k < mirrors.size(); k++) if (live(mirrors.get(k))) mirrors.get(k).join(this);
    }

    /** 重力倍数，不叫醒。 */
    public void gravity(int i, float scale) {
        gravityScale[i] = scale;
    }

    /** 挪正一点点，不叫醒。 */
    public void shift(int i, double x, double y, double z, float qx, float qy, float qz, float qw) {
        pos[i * 3] = x; pos[i * 3 + 1] = y; pos[i * 3 + 2] = z;
        q[i * 4] = qx; q[i * 4 + 1] = qy; q[i * 4 + 2] = qz; q[i * 4 + 3] = qw;
        pose(i);
        bounds(i, 0);
        broad.update(i, box);
    }

    private boolean skips(int a, int b) {
        return (!hiddenParts.isEmpty() && (hiddenParts.get(a) || hiddenParts.get(b))) || aside(a, b) || a != 0 && a < twins.length && twins[a] == b || (group[a] & ignore[b] | group[b] & ignore[a]) != 0 || !apart.isEmpty() && apart.contains(key(Math.min(a, b), Math.max(a, b)));
    }

    /** 生物的替身：不转、不受重力、不碰地形和别的替身，只推开刚体、也被刚体挡。 */
    public void ghost(int i) {
        ghost[i] = true;
        group[i] = LIVING;
        gravityScale[i] = 0;
        spins[i] = false;
        Arrays.fill(invLocal, i * 6, i * 6 + 6, 0);
        pose(i);
    }

    /** 和这个范围相交的物体编号写进 {@code out[0]}，返回数量。只能在两步之间调。 */
    public int query(double x0, double y0, double z0, double x1, double y1, double z1, int[][] out) {
        return broad.query(box, x0, y0, z0, x1, y1, z1, out);
    }

    private boolean indexedImpacts;
    private int[] bestContact = new int[0], impactStamp = new int[0];
    private float[] bestImpulse = new float[0];
    private int impactEpoch;
    private final float[] contactCenter = new float[3], contactRotated = new float[3];

    // Build once on demand, rather than scanning every manifold once per impacted body.
    private void indexImpacts() {
        if (bestContact.length < size) {
            bestContact = new int[alive.length];
            impactStamp = new int[alive.length];
            bestImpulse = new float[alive.length];
        }
        if (++impactEpoch == 0) {
            Arrays.fill(impactStamp,0);
            impactEpoch = 1;
        }
        for (int k = 0; k < manifolds; k++) {
            float sum = 0;
            for (int j = 0; j < mn[k]; j++) sum += normalImpulse(k,j);
            rememberImpact(ma[k],k,sum);
            rememberImpact(mb[k],k,sum);
        }
        indexedImpacts = true;
    }

    // Preserve the last substep for warm starting. Use the mean for reaction forces.
    private float normalImpulse(int k, int j) {
        float integrated = yielding ? pressure.impulse(k,j) : -1;
        return integrated >= 0 ? integrated / passes : mf[k*REC + IMPULSE + j];
    }

    /** Actual normal impulse of the strongest fully limited contact, or -1 for ordinary contacts. */
    public double limitedImpulse(int body) {
        if (!yielding || !indexedImpacts || impactStamp[body] != impactEpoch) return -1;
        int k = bestContact[body];
        if (!pressure.yielded(k)) return -1;
        double sum = 0;
        for (int j = 0; j < mn[k]; j++) {
            float impulse = pressure.impulse(k,j);
            if (impulse < 0) return -1;
            sum += impulse;
        }
        return sum;
    }

    private void rememberImpact(int body, int k, float value) {
        if (impactStamp[body] == impactEpoch && value <= bestImpulse[body]) return;
        impactStamp[body] = impactEpoch;
        bestContact[body] = k;
        bestImpulse[body] = value;
    }

    /**
     * 上一步里压 {@code i} 最重的那处接触。{@code out}：接触点 3、指向 {@code i} 的法线 3。
     * 返回对方的编号（0 = 地形），没有接触是 -1。
     */
    public int strongest(int i, double[] out) {
        if (!indexedImpacts) indexImpacts();
        int best = i >= 0 && i < size && impactStamp[i] == impactEpoch ? bestContact[i] : -1;
        if (best < 0) return -1;
        int w = best * REC, a = ma[best];
        // 点存的是 A 物体坐标，睡和醒都不影响
        float[] c = contactCenter, r = contactRotated;
        Arrays.fill(c,0);
        for (int p = 0; p < mn[best]; p++) for (int d = 0; d < 3; d++) c[d] += mf[w + LOCAL + p * 3 + d] / mn[best];
        rotate(q, a * 4, c, r);
        float s = a == i ? -1 : 1;   // 法线从 A 指向 B
        for (int d = 0; d < 3; d++) {
            out[d] = pos[a * 3 + d] + r[d];
            out[3 + d] = s * mf[w + NORMAL + d];
        }
        return a == i ? mb[best] : a;
    }

    public interface Rub {
        /** 第 a、b 个物体（0 是地形）在 {@code at} 这里蹭着，{@code n} 从 a 指向 b，摩擦每秒发多少热。 */
        void at(int a, int b, double x, double y, double z, float nx, float ny, float nz, double power);
    }

    /** 上一步里滑得比 {@code speed} 快的接触。 */
    public void rubbing(double speed, float dt, Rub out) {
        float[] c = new float[3], r = new float[3];
        for (int k = 0; k < manifolds; k++) {
            int a = ma[k], b = mb[k], w = k * REC;
            if (ghost[a] || ghost[b] || group[a] == LIVING || group[b] == LIVING) continue;
            float push = 0;
            for (int p = 0; p < mn[k]; p++) push += mf[w + IMPULSE + p];
            if (push <= 0) continue;
            Arrays.fill(c, 0);
            for (int p = 0; p < mn[k]; p++) for (int d = 0; d < 3; d++) c[d] += mf[w + LOCAL + p * 3 + d] / mn[k];
            rotate(q, a * 4, c, r);
            double x = pos[a * 3] + r[0], y = pos[a * 3 + 1] + r[1], z = pos[a * 3 + 2] + r[2];
            double vx = speed(b, 0, x, y, z) - speed(a, 0, x, y, z), vy = speed(b, 1, x, y, z) - speed(a, 1, x, y, z), vz = speed(b, 2, x, y, z) - speed(a, 2, x, y, z);
            float nx = mf[w + NORMAL], ny = mf[w + NORMAL + 1], nz = mf[w + NORMAL + 2];
            double in = vx * nx + vy * ny + vz * nz, s = Math.sqrt(Math.max(0, vx * vx + vy * vy + vz * vz - in * in));
            if (s > speed) out.at(a, b, x, y, z, nx, ny, nz, push / dt * Math.sqrt((a == 0 ? 0.6 : friction[a]) * (b == 0 ? 0.6 : friction[b])) * s);
        }
    }

    /** Integrate normal impulse times slip once per substep, never per PGS iteration.
     * A spinning face can be stationary at its centroid, so sample the individual points. */
    private void sliding(boolean first, boolean last) {
        if (slipWork.length < manifolds * 4) slipWork = new double[ma.length * 4];
        final int W = Kernel.W;
        for (int k = 0; k < manifolds; k++) {
            int a = ma[k], b = mb[k], w = k * REC;
            if (ghost[a] || ghost[b] || group[a] == LIVING || group[b] == LIVING) continue;
            int c = color[k];
            int o = c == COLORS ? (colorStart[c] + lane[k]) * Kernel.SIZE
                    : (colorStart[c] + lane[k] / W) * Kernel.SIZE + lane[k] % W;
            float nx = mf[w], ny = mf[w+1], nz = mf[w+2];
            for (int j = 0; j < mn[k]; j++) {
                int slot = k * 4 + j, v = w + POINT + j * 4;
                if (first) slipWork[slot] = 0;
                float impulse = blocks[o + (Kernel.P + j * Kernel.PS + Kernel.JN) * W];
                if (impulse <= 0 && (!last || slipWork[slot] <= 0)) continue;
                double x = pos[a*3] + mf[v], y = pos[a*3+1] + mf[v+1], z = pos[a*3+2] + mf[v+2];
                double vx = speed(b,0,x,y,z) - speed(a,0,x,y,z);
                double vy = speed(b,1,x,y,z) - speed(a,1,x,y,z);
                double vz = speed(b,2,x,y,z) - speed(a,2,x,y,z);
                double vn = vx*nx + vy*ny + vz*nz;
                double slip2 = vx*vx + vy*vy + vz*vz - vn*vn;
                if (slip2 > MIN_SLIP * MIN_SLIP) slipWork[slot] += impulse * Math.sqrt(slip2);
                if (!last || slipWork[slot] <= 0) continue;
                double in = .08 + Math.max(0, mf[v+3]);
                x += nx*in; y += ny*in; z += nz*in;
                wear.contact(a, b,
                        localAxis(a,0,mf[v]-.08*nx,mf[v+1]-.08*ny,mf[v+2]-.08*nz),
                        localAxis(a,1,mf[v]-.08*nx,mf[v+1]-.08*ny,mf[v+2]-.08*nz),
                        localAxis(a,2,mf[v]-.08*nx,mf[v+1]-.08*ny,mf[v+2]-.08*nz),
                        localAxis(b,0,x-pos[b*3],y-pos[b*3+1],z-pos[b*3+2]),
                        localAxis(b,1,x-pos[b*3],y-pos[b*3+1],z-pos[b*3+2]),
                        localAxis(b,2,x-pos[b*3],y-pos[b*3+1],z-pos[b*3+2]),
                        slipWork[slot], mf[w+FRICTION], false);
            }
        }
    }

    private double localAxis(int body, int axis, double x, double y, double z) {
        int r = body * 9 + axis;
        float[] axes = jointed[body] && spins[body] && where[body] >= 0 ? wearRotation : rot;
        return axes[r]*x + axes[r+3]*y + axes[r+6]*z;
    }

    private double speed(int i, int d, double x, double y, double z) {
        if (i == 0) return 0;
        int o = i * 8;
        x -= pos[i * 3]; y -= pos[i * 3 + 1]; z -= pos[i * 3 + 2];
        return switch (d) {
            case 0 -> vel[o] + vel[o+4]*z - vel[o+5]*y;
            case 1 -> vel[o+1] + vel[o+5]*x - vel[o+3]*z;
            default -> vel[o+2] + vel[o+3]*y - vel[o+4]*x;
        };
    }

    public boolean asleep(int i) {
        return set[i] >= 0;
    }

    public int awakeCount() {
        return awakeCount;
    }

    public int contacts() {
        return manifolds;
    }

    public void position(int i, double[] out) {
        System.arraycopy(pos, i * 3, out, 0, 3);
    }

    /** 四元数 x y z w。 */
    public void rotation(int i, float[] out) {
        System.arraycopy(q, i * 4, out, 0, 4);
    }

    /** 线速度 3 个、角速度 3 个。 */
    public void velocity(int i, float[] out) {
        System.arraycopy(vel, i * 8, out, 0, 6);
    }

    public void setVelocity(int i, double vx, double vy, double vz, double wx, double wy, double wz) {
        if (invM[i] == 0) return;
        wake(i);
        int o = i * 8;
        vel[o] = (float) vx; vel[o + 1] = (float) vy; vel[o + 2] = (float) vz;
        vel[o + 3] = (float) wx; vel[o + 4] = (float) wy; vel[o + 5] = (float) wz;
    }

    /** 直接搬过去（不算扫掠）。 */
    public void setPose(int i, double x, double y, double z, float qx, float qy, float qz, float qw) {
        wake(i);
        pos[i * 3] = x; pos[i * 3 + 1] = y; pos[i * 3 + 2] = z;
        float l = 1 / (float) Math.sqrt(qx * qx + qy * qy + qz * qz + qw * qw);
        q[i * 4] = qx * l; q[i * 4 + 1] = qy * l; q[i * 4 + 2] = qz * l; q[i * 4 + 3] = qw * l;
        pose(i);
        bounds(i, 0);
        if (shape[i] != null) broad.update(i, box);
    }

    /** 不动的物体由外面带着走（会动的甲板）：放到这个姿态，并按这个速度带动碰着它的东西。速度：线 3、角 3。 */
    public void drive(int i, double x, double y, double z, float qx, float qy, float qz, float qw, float[] speed) {
        setPose(i, x, y, z, qx, qy, qz, qw);
        System.arraycopy(speed, 0, vel, i * 8, 6);
        int o = i * 6;
        wakeTouching(box[o], box[o + 1], box[o + 2], box[o + 3], box[o + 4], box[o + 5]);
    }

    public void material(int i, float friction, float restitution) {
        this.friction[i] = friction;
        this.restitution[i] = restitution;
    }

    public void gravityScale(int i, float scale) {
        gravityScale[i] = scale;
        wake(i);
    }

    /** 船里灌了水：重量和惯量一起变成原来的几倍，不叫醒。换过形状要重新说。 */
    public void ballast(int i, double times) {
        if (invM[i] == 0) return;
        float k = (float) (1 / times);
        invM[i] *= k;
        for (int j = i * 6; j < i * 6 + 6; j++) {
            inertia[j] /= k;
            invLocal[j] *= k;
        }
        pose(i);
    }

    /** 只管下一步的力和力矩（世界方向，力作用在质心）。 */
    public void force(int i, double fx, double fy, double fz, double tx, double ty, double tz) {
        if (set[i] >= 0) wake(i);   // 醒着的不重新计时：受着不变的力也能睡
        int o = i * 6;
        force[o] += (float) fx; force[o + 1] += (float) fy; force[o + 2] += (float) fz;
        force[o + 3] += (float) tx; force[o + 4] += (float) ty; force[o + 5] += (float) tz;
    }

    /** 在世界坐标的一点上给一下冲量。 */
    public void impulse(int i, double jx, double jy, double jz, double x, double y, double z) {
        if (invM[i] == 0) return;
        wake(i);
        int o = i * 8, k = i * 6;
        double rx = x - pos[i * 3], ry = y - pos[i * 3 + 1], rz = z - pos[i * 3 + 2];
        double tx = ry * jz - rz * jy, ty = rz * jx - rx * jz, tz = rx * jy - ry * jx;
        vel[o] += (float) (jx * invM[i]); vel[o + 1] += (float) (jy * invM[i]); vel[o + 2] += (float) (jz * invM[i]);
        vel[o + 3] += (float) (invI[k] * tx + invI[k + 3] * ty + invI[k + 4] * tz);
        vel[o + 4] += (float) (invI[k + 3] * tx + invI[k + 1] * ty + invI[k + 5] * tz);
        vel[o + 5] += (float) (invI[k + 4] * tx + invI[k + 5] * ty + invI[k + 2] * tz);
    }

    /** 改一格地形，叫醒碰着它的物体。 */
    public void setTerrain(int x, int y, int z, boolean solid) {
        if (terrain.solid(x, y, z) == solid) return;
        terrain.set(x, y, z, solid);
        wakeTouching(x - 0.1, y - 0.1, z - 0.1, x + 1.1, y + 1.1, z + 1.1);
    }

    /** 改方块船的一格（{@code mass <= 0} 挖掉）。质心会动，方块在世界里的位置不变。 */
    public void setBlock(int body, int x, int y, int z, double mass) {
        shape[body].parts[0].grid.set(x, y, z, mass);
        wake(body);
    }

    /** 方块船改完马上重算质量和碰撞盒（不调的话下一步开始时自动算）。 */
    public void refresh(int body) {
        reshape(body);
    }

    private final int[][] hits = {new int[64], new int[128]};

    /** 叫醒碰着这个范围的物体。 */
    public void wakeTouching(double x0, double y0, double z0, double x1, double y1, double z1) {
        int n = broad.query(box, x0, y0, z0, x1, y1, z1, hits);
        for (int k = 0; k < n; k++) wake(hits[0][k]);
        for (Soft s : softs) if (s.overlaps(x0, y0, z0, x1, y1, z1)) s.wake();
    }

    // ==================== 软的 ====================

    private final List<Soft> softs = new ArrayList<>();

    public void add(Soft s) {
        softs.add(s);
    }

    public void remove(Soft s) {
        softs.remove(s);
    }

    private double[] soft = new double[0], nudge = new double[0];
    private boolean nudged;

    /** 软的东西从上次问到现在一共推了这个替身多少（冲量），没推返回 false。 */
    public boolean softPush(int i, double[] out) {
        if (soft.length < (i + 1) * 3) return false;
        System.arraycopy(soft, i * 3, out, 0, 3);
        Arrays.fill(soft, i * 3, i * 3 + 3, 0);
        return out[0] != 0 || out[1] != 0 || out[2] != 0;
    }

    /** 有没有软的还在动。 */
    public boolean wobbling() {
        for (Soft s : softs) if (!s.held && !s.still()) return true;
        return false;
    }

    /** 软的推它一下（冲量）。睡着的只有推得动才醒，不然搭着一块布就永远睡不着。 */
    void shove(int i, double jx, double jy, double jz, double x, double y, double z, float dt) {
        if (invM[i] == 0) return;
        if (ghost[i]) {   // 替身跟着生物走，推不动；记下来还给生物
            if (soft.length < (i + 1) * 3) soft = Arrays.copyOf(soft, invM.length * 3);
            soft[i * 3] += jx;
            soft[i * 3 + 1] += jy;
            soft[i * 3 + 2] += jz;
            return;
        }
        if (set[i] >= 0) {
            if (nudge.length < (i + 1) * 3) nudge = Arrays.copyOf(nudge, invM.length * 3);
            double a = nudge[i * 3] += jx, b = nudge[i * 3 + 1] += jy, c = nudge[i * 3 + 2] += jz;   // 一整排点一起拉，要加起来看
            nudged = true;
            if (Math.sqrt(a * a + b * b + c * c) * invM[i] < 2 * dt) return;
            wake(i);
        }
        float t = timer[i];
        impulse(i, jx, jy, jz, x, y, z);
        timer[i] = t;
    }

    /** 在这一点（相对质心）沿 n 推，有多好推。 */
    float ease(int i, double x, double y, double z, float nx, float ny, float nz) {
        if (invM[i] == 0 || ghost[i]) return 0;
        double a = y * nz - z * ny, b = z * nx - x * nz, c = x * ny - y * nx;
        int k = i * 6;
        return (float) (invM[i] + a * (invI[k] * a + invI[k + 3] * b + invI[k + 4] * c) + b * (invI[k + 3] * a + invI[k + 1] * b + invI[k + 5] * c) + c * (invI[k + 4] * a + invI[k + 5] * b + invI[k + 2] * c));
    }

    // ==================== 连接 ====================

    /** 在世界坐标的一点、一根轴上装铰链。{@code a} 或 {@code b} 填 0 = 装在地上。 */
    public Hinge hinge(int a, int b, double x, double y, double z, double ax, double ay, double az) {
        return attach(new Hinge(anchor(a, x, y, z), anchor(b, x, y, z)), x, y, z, along(ax, ay, az));
    }

    /** 六向连接，先全锁着。{@code frame} 是三根轴的朝向（四元数 x y z w，世界坐标）。 */
    public SixAxis six(int a, int b, double x, double y, double z, float[] frame) {
        return attach(new SixAxis(anchor(a, x, y, z), anchor(b, x, y, z)), x, y, z, frame);
    }

    /** 沿曲线滑的连接：{@code b} 是车，扣在世界坐标的这一点，{@code frame} 的 X 朝前、Y 朝上；曲线的原点现在在 {@code o}，朝向和 {@code a} 一样。 */
    public Track track(int a, int b, Route curve, double ox, double oy, double oz, double x, double y, double z, float[] frame) {
        Track t = new Track(anchor(a, ox, oy, oz), b, curve);
        return attach(t, x, y, z, frame);
    }

    /** 改过安装位置以后，在曲线上 {@code near} 附近找准。 */
    public void seat(Track t, double near) {
        t.start(this, near);
    }

    /** 两点之间的绳子。 */
    public Rope rope(int a, int b, double ax, double ay, double az, double bx, double by, double bz) {
        Rope r = new Rope(anchor(a, ax, ay, az), anchor(b, bx, by, bz));
        float[] f = {0, 0, 0, 1};
        local(r.a, ax, ay, az, f, r.la, r.fa);
        local(r.b, bx, by, bz, f, r.lb, r.fb);
        return link(r);
    }

    /** 把两个物体的运动绑在一起，两根轴是世界方向，装上以后跟着各自的物体。 */
    public Gear gear(int a, int b, boolean slideA, double ax, double ay, double az, double ratioA, boolean slideB, double bx, double by, double bz, double ratioB) {
        Gear g = new Gear(a, b, slideA, slideB);
        g.ratioA = (float) ratioA;
        g.ratioB = (float) ratioB;
        double l = 1 / Math.sqrt(ax * ax + ay * ay + az * az), m = 1 / Math.sqrt(bx * bx + by * by + bz * bz);
        float[] c = {-q[a * 4], -q[a * 4 + 1], -q[a * 4 + 2], q[a * 4 + 3]}, d = {-q[b * 4], -q[b * 4 + 1], -q[b * 4 + 2], q[b * 4 + 3]};
        rotate(c, 0, new float[]{(float) (ax * l), (float) (ay * l), (float) (az * l)}, g.la);
        rotate(d, 0, new float[]{(float) (bx * m), (float) (by * m), (float) (bz * m)}, g.lb);
        g.fa[3] = g.fb[3] = 1;
        return link(g);
    }

    private int anchor(int i, double x, double y, double z) {
        return i == 0 ? addStatic(null, x, y, z) : i;
    }

    /** 把 X 轴转到这个方向的四元数。 */
    public static float[] along(double x, double y, double z) {
        double l = 1 / Math.sqrt(x * x + y * y + z * z);
        x *= l; y *= l; z *= l;
        float[] f = x < -0.99999 ? new float[]{0, 0, 1, 0} : new float[]{0, (float) -z, (float) y, (float) (1 + x)};
        float n = 1 / (float) Math.sqrt(f[0] * f[0] + f[1] * f[1] + f[2] * f[2] + f[3] * f[3]);
        for (int k = 0; k < 4; k++) f[k] *= n;
        return f;
    }

    private <J extends Joint> J attach(J j, double x, double y, double z, float[] frame) {
        local(j.a, x, y, z, frame, j.la, j.fa);
        local(j.b, x, y, z, frame, j.lb, j.fb);
        return link(j);
    }

    private <J extends Joint> J link(J j) {
        wake(j.a);
        wake(j.b);
        joints.add(j);
        rejoin();
        return j;
    }

    /** 两头各自的安装位置和朝向（14 个数），存档、暂时拿掉再装回去时用，零点不变。 */
    public float[] frames(Joint j) {
        float[] f = new float[14];
        System.arraycopy(j.la, 0, f, 0, 3);
        System.arraycopy(j.fa, 0, f, 3, 4);
        System.arraycopy(j.lb, 0, f, 7, 3);
        System.arraycopy(j.fb, 0, f, 10, 4);
        return f;
    }

    /** 装上以后改成记下的安装位置。 */
    public void frames(Joint j, float[] f) {
        System.arraycopy(f, 0, j.la, 0, 3);
        System.arraycopy(f, 3, j.fa, 0, 4);
        System.arraycopy(f, 7, j.lb, 0, 3);
        System.arraycopy(f, 10, j.fb, 0, 4);
    }

    private void local(int i, double x, double y, double z, float[] f, float[] at, float[] frame) {
        float[] c = {-q[i * 4], -q[i * 4 + 1], -q[i * 4 + 2], q[i * 4 + 3]};
        rotate(c, 0, new float[]{(float) (x - pos[i * 3]), (float) (y - pos[i * 3 + 1]), (float) (z - pos[i * 3 + 2])}, at);
        float a = f[0], b = f[1], d = f[2], w = f[3];
        frame[0] = c[3] * a + c[0] * w + c[1] * d - c[2] * b;
        frame[1] = c[3] * b - c[0] * d + c[1] * w + c[2] * a;
        frame[2] = c[3] * d + c[0] * b - c[1] * a + c[2] * w;
        frame[3] = c[3] * w - c[0] * a - c[1] * b - c[2] * d;
    }

    public void remove(Joint j) {
        if (j.removed) return;
        j.removed = true;
        wake(j.a);
        wake(j.b);
        joints.remove(j);
        if (j instanceof Mirror m) {
            mirrors.remove(m);
            twins[m.a] = twins[m.b] = 0;
        }
        if (shape[j.a] == null && alive[j.a]) release(j.a);
        if (shape[j.b] == null && alive[j.b]) release(j.b);
        rejoin();
    }

    // ---- 车轮 ----

    /** 装一个轮子：轮心垂到底时的位置、悬挂往上的方向、轮轴，都是世界坐标。往前是 轮轴 × 往上。 */
    public Wheel wheel(int a, double x, double y, double z, double ux, double uy, double uz, double ax, double ay, double az) {
        Wheel w = new Wheel(a);
        float[] c = {-q[a * 4], -q[a * 4 + 1], -q[a * 4 + 2], q[a * 4 + 3]};
        rotate(c, 0, new float[]{(float) (x - pos[a * 3]), (float) (y - pos[a * 3 + 1]), (float) (z - pos[a * 3 + 2])}, w.at);
        double l = 1 / Math.sqrt(ux * ux + uy * uy + uz * uz), m = 1 / Math.sqrt(ax * ax + ay * ay + az * az);
        rotate(c, 0, new float[]{(float) (ux * l), (float) (uy * l), (float) (uz * l)}, w.up);
        rotate(c, 0, new float[]{(float) (ax * m), (float) (ay * m), (float) (az * m)}, w.axle);
        wheels.add(w);
        resize(w);
        wake(a);
        return w;
    }

    /** 改过半径、行程以后调。 */
    public void resize(Wheel w) {
        wide[w.a] = Math.max(wide[w.a], w.reach(shape[w.a]));
        bounds(w.a, 0);
        broad.update(w.a, box);
    }

    public void remove(Wheel w) {
        if (w.removed) return;
        w.removed = true;
        wheels.remove(w);
        wake(w.a);
    }

    // ---- 射线（一次一个轮子，单线程） ----

    int rayBody;
    private final int[] near = new int[64];

    /** 记下这一圈里能踩的物体，返回个数。 */
    int around(double x, double y, double z, double r, int skip) {
        int n = broad.query(box, x - r, y - r, z - r, x + r, y + r, z + r, hits), k = 0;
        for (int h = 0; h < n && k < near.length; h++) {
            int i = hits[0][h];
            if (i != skip && !ghost[i] && shape[i] != null && !skips(i, skip)) near[k++] = i;
        }
        return k;
    }

    /** 碰到的第一个面的距离，没有是 -1；法线写进 out，物体在 {@link #rayBody}。起点在里面的不算。 */
    final int[] rayCell = new int[3];

    private boolean clipped(int i,double x,double y,double z) {
        Cut c=cut(i);
        if (c==null) return false;
        float u=(float)(x-c.x),v=(float)(y-c.y),w=(float)(z-c.z);
        return c.front(u,v,w)<Cut.FLUSH && c.within(u,v,w);
    }

    float ray(int owner, double x, double y, double z, float dx, float dy, float dz, float len, int count, float[] out) {
        float best = grid(terrain, x, y, z, dx, dy, dz, len, out, rayCell);
        if (best>=0 && clipped(owner,x+dx*best,y+dy*best,z+dz*best)) best=-1;
        rayBody = best >= 0 ? 0 : -1;
        float[] o = new float[3], d = new float[3], c = new float[4], m = new float[3];
        for (int k = 0; k < count; k++) {
            int i = near[k];
            Shape s = shape[i];
            c[0] = -q[i * 4]; c[1] = -q[i * 4 + 1]; c[2] = -q[i * 4 + 2]; c[3] = q[i * 4 + 3];
            rotate(c, 0, new float[]{(float) (x - pos[i * 3]), (float) (y - pos[i * 3 + 1]), (float) (z - pos[i * 3 + 2])}, o);
            rotate(c, 0, new float[]{dx, dy, dz}, d);
            float at;
            at = boxes(s, o, d, best >= 0 ? best : len, m);
            for (Shape.Part p : s.parts) {
                float b = cast(p, o[0] + s.com[0] - p.at[0], o[1] + s.com[1] - p.at[1], o[2] + s.com[2] - p.at[2], d, at >= 0 ? at : best >= 0 ? best : len, m);
                if (b >= 0) at = b;
            }
            if (at < 0) continue;
            int mask=i<only.length && only[i]<0 ? i : owner;
            if (clipped(mask,x+dx*at,y+dy*at,z+dz*at)) continue;
            best = at;
            rayBody = i;
            rotate(q, i * 4, m, out);
        }
        return best;
    }

    /** 射线对物体上的一片方块，没碰到不动 out。 */
    private static float cast(Shape.Part p, double x, double y, double z, float[] d, float len, float[] out) {
        float[] r = p.rot, n = new float[3];
        if (r == null) {
            float t = grid(p.grid, x, y, z, d[0], d[1], d[2], len, n);
            if (t >= 0) System.arraycopy(n, 0, out, 0, 3);
            return t;
        }
        float t = grid(p.grid, r[0] * x + r[3] * y + r[6] * z, r[1] * x + r[4] * y + r[7] * z, r[2] * x + r[5] * y + r[8] * z,
                r[0] * d[0] + r[3] * d[1] + r[6] * d[2], r[1] * d[0] + r[4] * d[1] + r[7] * d[2], r[2] * d[0] + r[5] * d[1] + r[8] * d[2], len, n);
        if (t >= 0) for (int c = 0; c < 3; c++) out[c] = r[c * 3] * n[0] + r[c * 3 + 1] * n[1] + r[c * 3 + 2] * n[2];
        return t;
    }

    private static float boxes(Shape s, float[] o, float[] d, float len, float[] out) {
        float best = -1;
        for (int i = 0; i < s.solo; i++) {
            Form f = s.form(i);
            if (f != null) {
                double[] p = new double[3], v = new double[3], n = new double[3];
                for (int k = 0; k < 3; k++) for (int c = 0; c < 3; c++) {
                    float m = s.rot == null ? k == c ? 1 : 0 : s.rot[i * 9 + c * 3 + k];
                    p[k] += m * (o[c] - s.center[i * 3 + c]);
                    v[k] += m * d[c];
                }
                double hit = f.ray(p[0], p[1], p[2], v[0], v[1], v[2], best >= 0 ? best : len, n);
                if (!(hit > 0)) continue;
                best = (float) hit;
                for (int c = 0; c < 3; c++) out[c] = s.rot == null ? (float) n[c] : (float) (s.rot[i * 9 + c * 3] * n[0] + s.rot[i * 9 + c * 3 + 1] * n[1] + s.rot[i * 9 + c * 3 + 2] * n[2]);
                continue;
            }
            float in = -Float.MAX_VALUE, end = best >= 0 ? best : len;
            int face = -1;
            for (int k = 0; k < 3 && in <= end; k++) {
                float p = 0, v = 0, h = s.half[i * 3 + k];
                if (s.rot == null) {
                    p = o[k] - s.center[i * 3 + k];
                    v = d[k];
                } else for (int c = 0; c < 3; c++) {
                    p += s.rot[i * 9 + c * 3 + k] * (o[c] - s.center[i * 3 + c]);
                    v += s.rot[i * 9 + c * 3 + k] * d[c];
                }
                if (Math.abs(v) < 1e-9F) {
                    if (Math.abs(p) > h) in = Float.MAX_VALUE;
                    continue;
                }
                float a = (-Math.copySign(h, v) - p) / v, b = (Math.copySign(h, v) - p) / v;
                if (a > in) {
                    in = a;
                    face = v > 0 ? k : k + 3;
                }
                end = Math.min(end, b);
            }
            if (face < 0 || in < 0 || in > end) continue;
            best = in;
            int k = face % 3;
            float sign = face < 3 ? -1 : 1;
            for (int c = 0; c < 3; c++) out[c] = s.rot == null ? c == k ? sign : 0 : sign * s.rot[i * 9 + c * 3 + k];
        }
        return best;
    }

    /** 沿格子一格一格走。 */
    private static float grid(Grid g, double x, double y, double z, float dx, float dy, float dz, float len, float[] out) {
        return grid(g,x,y,z,dx,dy,dz,len,out,null);
    }

    private static float grid(Grid g, double x, double y, double z, float dx, float dy, float dz, float len, float[] out, int[] cell) {
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        // A suspension ray starting below the soft surface can still find a solid floor.
        boolean submerged = g.solid(cx,cy,cz);
        if (submerged && (cell == null || g.mediumRow(cx,1,cy,cz)==0)) return -1;
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        float ix = Math.abs(dx) < 1e-9F ? Float.MAX_VALUE : 1 / Math.abs(dx), iy = Math.abs(dy) < 1e-9F ? Float.MAX_VALUE : 1 / Math.abs(dy), iz = Math.abs(dz) < 1e-9F ? Float.MAX_VALUE : 1 / Math.abs(dz);
        float tx = (float) (dx > 0 ? cx + 1 - x : x - cx) * ix, ty = (float) (dy > 0 ? cy + 1 - y : y - cy) * iy, tz = (float) (dz > 0 ? cz + 1 - z : z - cz) * iz;
        while (true) {
            float t = Math.min(tx, Math.min(ty, tz));
            if (!(t <= len)) return -1;
            out[0] = out[1] = out[2] = 0;
            if (t == tx) { cx += sx; tx += ix; out[0] = -sx; }
            else if (t == ty) { cy += sy; ty += iy; out[1] = -sy; }
            else { cz += sz; tz += iz; out[2] = -sz; }
            if (g.solid(cx, cy, cz)) {
                if (submerged && g.mediumRow(cx,1,cy,cz)!=0) continue;
                if (cell != null) { cell[0] = cx; cell[1] = cy; cell[2] = cz; }
                return t;
            }
        }
    }

    /** 装在地上的连接自带的锚点。 */
    private void release(int i) {
        alive[i] = false;
        if (freeCount == free.length) free = Arrays.copyOf(free, freeCount * 2);
        free[freeCount++] = i;
    }

    /** 连着的两个物体默认互不碰撞（绳子照常碰）。 */
    public void collide(Joint h, boolean on) {
        h.collide = on;
        rejoin();
    }

    /** 连接增减后重排颜色。 */
    private void rejoin() {
        apart.clear();
        Arrays.fill(jointed, false);
        List<List<Joint>> out = new ArrayList<>();
        long[] used = new long[size];
        for (Joint h : joints) {
            if (!h.collide) apart.add(key(Math.min(h.a, h.b), Math.max(h.a, h.b)));
            long u = (invM[h.a] > 0 ? used[h.a] : 0) | (invM[h.b] > 0 ? used[h.b] : 0);
            int c = Math.min(63, Long.numberOfTrailingZeros(~u));
            // 第 64 种颜色单线程做，不要求互不相干
            used[h.a] |= 1L << c;
            used[h.b] |= 1L << c;
            while (out.size() <= c) out.add(new ArrayList<>());
            out.get(c).add(h);
            h.color = c;
            jointed[h.a] = jointed[h.b] = true;
        }
        jointColors = new Joint[out.size()][];
        for (int i = 0; i < jointColors.length; i++) jointColors[i] = out.get(i).toArray(new Joint[0]);
    }

    private static long key(int a, int b) {
        return (long) a << 32 | b;
    }

    // ==================== 睡和醒 ====================

    public void wake(int i) {
        timer[i] = 0;
        int s = set[i];
        if (s < 0) return;
        for (int b : sets.get(s)) {
            set[b] = -1;
            timer[b] = 0;
            wakeOne(b);
        }
        sets.set(s, null);
        freeSets = Arrays.copyOf(freeSets, freeSets.length + 1);
        freeSets[freeSets.length - 1] = s;
    }

    private void wakeOne(int i) {
        where[i] = awakeCount;
        awake[awakeCount++] = i;
        if (stash[i] instanceof float[] f) {
            // 睡着前的接触冲量放回去，醒来那一步不会塌一下
            for (int o = 0; o < f.length; o += REC + 3) {
                reserve(manifolds + 1);
                ma[manifolds] = Float.floatToRawIntBits(f[o]);
                mb[manifolds] = Float.floatToRawIntBits(f[o + 1]);
                mn[manifolds] = (int) f[o + 2];
                System.arraycopy(f, o + 3, mf, manifolds++ * REC, REC);
            }
            stash[i] = null;
        }
    }

    private void drop(int i) {
        int last = awake[--awakeCount];
        awake[where[i]] = last;
        where[last] = where[i];
        where[i] = -1;
    }

    private void reserve(int n) {
        if (n <= ma.length) return;
        n = Math.max(n, ma.length * 2);
        ma = Arrays.copyOf(ma, n);
        mb = Arrays.copyOf(mb, n);
        mn = Arrays.copyOf(mn, n);
        mf = Arrays.copyOf(mf, n * REC);
    }

    private int[] parent = new int[0];

    private int root(int i) {
        while (parent[i] != i) i = parent[i] = parent[parent[i]];
        return i;
    }

    private void join(int a, int b) {
        if (invM[a] == 0 || invM[b] == 0) return;
        a = root(a);
        b = root(b);
        if (a < b) parent[b] = a;
        else parent[a] = b;
    }

    /** 一整岛都静了半秒才一起睡。 */
    private float[] least = new float[0];
    private int[] members = new int[0], ids = new int[0], fill = new int[0], setOf = new int[0];
    private int[][] build = new int[0][];

    private void sleep(float dt) {
        boolean any = false;
        for (int k = 0; k < awakeCount; k++) {
            int i = awake[k], o = i * 8;
            float r = shape[i].radius, v = vel[o] * vel[o] + vel[o + 1] * vel[o + 1] + vel[o + 2] * vel[o + 2]
                    + (vel[o + 3] * vel[o + 3] + vel[o + 4] * vel[o + 4] + vel[o + 5] * vel[o + 5]) * r * r;
            timer[i] = v < SLEEP_SPEED * SLEEP_SPEED ? timer[i] + dt : 0;
            any |= timer[i] >= SLEEP_TIME;
        }
        if (!any || !sleeping) return;
        if (parent.length < size) parent = new int[shape.length];
        for (int k = 0; k < awakeCount; k++) parent[awake[k]] = awake[k];
        for (int k = 0; k < manifolds; k++) join(ma[k], mb[k]);
        for (Joint h : joints) if (set[h.a] < 0 && set[h.b] < 0) join(h.a, h.b);
        for (Wheel w : rolling) if (w.ground > 0 && invM[w.ground] > 0 && set[w.ground] < 0) join(w.a, w.ground);
        if (least.length < size) {
            int capacity = shape.length;
            least = new float[capacity];
            members = new int[capacity];
            ids = new int[capacity];
            fill = new int[capacity];
            setOf = new int[capacity];
            build = new int[capacity][];
        }
        int active = awakeCount;
        for (int k = 0; k < active; k++) {
            int i = awake[k];
            least[i] = Float.MAX_VALUE;
            members[i] = fill[i] = 0;
        }
        for (int k = 0; k < awakeCount; k++) {
            int r = root(awake[k]);
            least[r] = Math.min(least[r], timer[awake[k]]);
            members[r]++;
        }
        boolean ready = false;
        for (int k = 0; k < active; k++) {
            int i = awake[k];
            if (members[i] != 0 && least[i] >= SLEEP_TIME) { ready = true; break; }
        }
        if (!ready) return;
        System.arraycopy(awake, 0, ids, 0, active);
        Arrays.sort(ids, 0, active);
        for (int index = 0; index < active; index++) {
            int i = ids[index];
            int r = root(i);
            if (least[r] < SLEEP_TIME) continue;
            if (build[r] == null) {
                build[r] = new int[members[r]];
                if (freeSets.length > 0) {
                    setOf[r] = freeSets[freeSets.length - 1];
                    freeSets = Arrays.copyOf(freeSets, freeSets.length - 1);
                    sets.set(setOf[r], build[r]);
                } else {
                    setOf[r] = sets.size();
                    sets.add(build[r]);
                }
            }
            build[r][fill[r]++] = i;
        }
        int keep = 0;
        for (int k = 0; k < manifolds; k++) {
            int a = ma[k], own = invM[a] > 0 ? a : mb[k], r = root(own);
            if (build[r] == null) {
                if (keep != k) {
                    ma[keep] = a; mb[keep] = mb[k]; mn[keep] = mn[k];
                    System.arraycopy(mf, k * REC, mf, keep * REC, REC);
                }
                keep++;
                continue;
            }
            float[] f = stash[own] instanceof float[] old ? Arrays.copyOf(old, old.length + REC + 3) : new float[REC + 3];
            int o = f.length - REC - 3;
            f[o] = Float.intBitsToFloat(a);
            f[o + 1] = Float.intBitsToFloat(mb[k]);
            f[o + 2] = mn[k];
            System.arraycopy(mf, k * REC, f, o + 3, REC);
            stash[own] = f;
        }
        manifolds = keep;
        for (int index = 0; index < active; index++) {
            int i = ids[index];
            int r = root(i);
            if (build[r] == null) continue;
            set[i] = setOf[r];
            Arrays.fill(vel, i * 8, i * 8 + 8, 0);
            drop(i);
        }
        for (int k = 0; k < active; k++) build[ids[k]] = null;
    }

    // ==================== 一步 ====================

    public void step(float dt, Crew crew) {
        indexedImpacts = false;
        long t0 = System.nanoTime();
        for (Joint h : joints) {
            // 一头醒着，另一头也得醒
            if (set[h.a] >= 0 && invM[h.b] > 0 && set[h.b] < 0) wake(h.a);
            if (set[h.b] >= 0 && invM[h.a] > 0 && set[h.a] < 0) wake(h.b);
        }
        for (int k = 0; k < awakeCount; k++) reshape(awake[k]);
        // 上一步的接触变成「旧的」
        swap();
        index();
        manifolds = 0;
        int done = 0;
        long broadTime = 0;
        // 碰到睡着的就叫醒，再给刚醒的找接触，直到没有新的
        while (done < awakeCount) {
            long s = System.nanoTime();
            int from = done, to = awakeCount;
            for (int k = from; k < to; k++) round[awake[k]] = true;
            crew.run((to - from + 63) / 64, c -> {
                for (int k = from + c * 64; k < Math.min(to, from + c * 64 + 64); k++) {
                    pose(awake[k]);
                    bounds(awake[k], dt);
                }
            });
            for (int k = from; k < to; k++) broad.update(awake[k], box);
            broad.beginRound();
            broadTime += System.nanoTime() - s;
            narrow(from, to, dt, crew);
            for (int k = from; k < to; k++) round[awake[k]] = false;
            done = to;
        }
        for (Wheel w : wheels) if (where[w.a] >= 0) w.cast(this, dt);
        long t1 = System.nanoTime();
        precision(dt);
        remember();
        prepare(dt, crew);
        long t2 = System.nanoTime();
        if (watchedCount > 0) watchStart(dt);
        if (wear != null && manifolds > 0) {
            // Jointed asymmetric bodies refresh rot during passes. The contact point
            // belongs to the transform at narrow phase, before the disc turned.
            if (wearRotation.length < rot.length) wearRotation = new float[rot.length];
            for (int i = 0; i < awakeCount; i++) {
                int body = awake[i];
                if (jointed[body] && spins[body]) System.arraycopy(rot, body*9, wearRotation, body*9, 9);
            }
        }
        solve(dt, crew);
        if (yielding) pressure.finish(this, overload);
        long t3 = System.nanoTime();
        finish(dt, crew);
        watchEnd(dt);
        if (nudged) Arrays.fill(nudge, 0);
        nudged = false;
        for (int i = 0; i < softs.size(); i++) softs.get(i).step(this, dt, hits);
        long t4 = System.nanoTime();
        nanos[0] = broadTime;
        nanos[1] = t1 - t0 - broadTime;
        nanos[2] = t2 - t1;
        nanos[3] = t3 - t2;
        nanos[4] = t4 - t3;
    }

    /** 方块船改过：换质量和盒子，方块留在原地，每一格的速度也不变。 */
    private void reshape(int i) {
        Shape s = shape[i];
        if (s.parts.length == 0) return;
        double x = s.com[0], y = s.com[1], z = s.com[2];
        if (s.refresh()) shifted(i, new float[]{(float) (s.com[0] - x), (float) (s.com[1] - y), (float) (s.com[2] - z)});
    }

    /** 换一个形状（同一个原点）：东西在世界里的位置和速度都不变，只是质心、质量、碰撞盒变了。步与步之间调。 */
    public void reshape(int i, Shape next) {
        Shape s = shape[i];
        next.refresh();
        shape[i] = next;
        shifted(i, new float[]{(float) (next.com[0] - s.com[0]), (float) (next.com[1] - s.com[1]), (float) (next.com[2] - s.com[2])});
        wake(i);
        wakeTouching(box[i * 6], box[i * 6 + 1], box[i * 6 + 2], box[i * 6 + 3], box[i * 6 + 4], box[i * 6 + 5]);
        pose(i);
        bounds(i, 0);
        broad.update(i, box);
    }

    /** 质心在物体自己的坐标里挪了 d。 */
    private void shifted(int i, float[] d) {
        float[] w = new float[3];
        rotate(q, i * 4, d, w);
        int o = i * 8;
        for (int k = 0; k < 3; k++) pos[i * 3 + k] += w[k];
        vel[o] += vel[o + 4] * w[2] - vel[o + 5] * w[1];
        vel[o + 1] += vel[o + 5] * w[0] - vel[o + 3] * w[2];
        vel[o + 2] += vel[o + 3] * w[1] - vel[o + 4] * w[0];
        for (Joint h : joints) {
            if (h instanceof Gear) continue;   // 齿轮记的是轴的方向，不是点
            if (h.a == i) for (int k = 0; k < 3; k++) h.la[k] -= d[k];
            if (h.b == i) for (int k = 0; k < 3; k++) h.lb[k] -= d[k];
        }
        for (Wheel t : wheels) if (t.a == i) for (int k = 0; k < 3; k++) t.at[k] -= d[k];
        for (Soft t : softs) t.shifted(i, d[0], d[1], d[2]);
        // 记着的接触点也是相对质心的
        for (int k = 0; k < manifolds; k++) if (ma[k] == i || mb[k] == i) mf[k * REC + AGE] = KEEP;
        for (int k = 0; k < manifolds; k++) if (ma[k] == i) for (int p = 0; p < 4; p++) for (int c = 0; c < 3; c++) mf[k * REC + LOCAL + p * 3 + c] -= d[c];
        mass(i);
    }

    private void swap() {
        int[] t = pa; pa = ma; ma = t;
        t = pb; pb = mb; mb = t;
        t = pn; pn = mn; mn = t;
        float[] f = pf; pf = mf; mf = f;
        prevCount = manifolds;
    }

    private int hashMask;
    private int contactTerrainVersion;
    private boolean terrainChanged;
    private void index() {
        terrainChanged = contactTerrainVersion != terrain.version;
        contactTerrainVersion = terrain.version;
        int need = Integer.highestOneBit(Math.max(512, prevCount) * 2) * 2;
        if (hashKey.length < need) {
            hashKey = new long[need];
            hashAt = new int[need];
        }
        // Keep capacity for the next burst, but clear/probe only the current working range.
        Arrays.fill(hashAt, 0, need, -1);
        int m = hashMask = need - 1;
        for (int k = 0; k < prevCount; k++) {
            if (pn[k] == 0) continue;
            long id = key(pa[k], pb[k]);
            int h = hash(id) & m;
            while (hashAt[h] >= 0 && hashKey[h] != id) h = h + 1 & m;
            if (hashAt[h] < 0) {
                hashKey[h] = id;
                hashAt[h] = k;
            }
        }
    }

    private static int hash(long id) {
        id *= 0x9E3779B97F4A7C15L;
        return (int) (id >>> 32);
    }

    private int find(long id) {
        int m = hashMask, h = hash(id) & m;
        while (hashAt[h] >= 0) {
            if (hashKey[h] == id) return hashAt[h];
            h = h + 1 & m;
        }
        return -1;
    }

    /** 一块窄相的结果和临时数组。 */
    static final class Out {
        final Collide c = new Collide();
        int[] candidates, sweepA, sweepB;
        long sweepQueries;
        long queries;
        final int[][] found = {new int[64], new int[128]};
        int[] a = new int[16], b = new int[16], n = new int[16], wake = new int[8];
        float[] f = new float[16 * REC];
        int count, wakes;
        final float[] m = new float[9], ra = new float[9], rb = new float[9];
        final double[] at = new double[3], bt = new double[3];
        final double[] lo = new double[3], hi = new double[3];
        final float[] skin = new float[2], turn = new float[4];
    }

    private void narrow(int from, int to, float dt, Crew crew) {
        int n = to - from, per = Math.max(8, (n + 63) / 64), chunks = (n + per - 1) / per;
        if (outs.length < chunks) {
            int old = outs.length;
            outs = Arrays.copyOf(outs, chunks);
            for (int i = old; i < chunks; i++) outs[i] = new Out();
        }
        crew.run(chunks, c -> {
            Out o = outs[c];
            o.count = o.wakes = 0;
            int first=from+c*per, count=Math.min(to-first,per);
            var ops=nativeRejected ? null : OptionalContacts.GEOMETRY;
            o.c.geometry=ops;
            boolean batch=ops!=null && broad.batch(ops[0],box,awake,first,count,o);
            if (batch) o.queries+=count;
            for (int k=0;k<count;k++) pairs(awake[first+k],dt,o,batch ? k : -1);
        });
        for (int c = 0; c < chunks; c++) {
            Out o = outs[c];
            reserve(manifolds + o.count);
            System.arraycopy(o.a, 0, ma, manifolds, o.count);
            System.arraycopy(o.b, 0, mb, manifolds, o.count);
            System.arraycopy(o.n, 0, mn, manifolds, o.count);
            System.arraycopy(o.f, 0, mf, manifolds * REC, o.count * REC);
            manifolds += o.count;
        }
        int base = manifolds, before = awakeCount;
        for (int c = 0; c < chunks; c++) for (int k = 0; k < outs[c].wakes; k++) wake(outs[c].wake[k]);
        // 刚醒的带回来的旧冲量是接在后面的，挪进「旧的」里
        if (manifolds > base) {
            int extra = manifolds - base;
            if (pa.length < prevCount + extra) {
                int cap = (prevCount + extra) * 2;
                pa = Arrays.copyOf(pa, cap);
                pb = Arrays.copyOf(pb, cap);
                pn = Arrays.copyOf(pn, cap);
                pf = Arrays.copyOf(pf, cap * REC);
            }
            System.arraycopy(ma, base, pa, prevCount, extra);
            System.arraycopy(mb, base, pb, prevCount, extra);
            System.arraycopy(mn, base, pn, prevCount, extra);
            System.arraycopy(mf, base * REC, pf, prevCount * REC, extra * REC);
            prevCount += extra;
            manifolds = base;
            index();
        }
        for (int k = before; k < awakeCount; k++) reshape(awake[k]);
    }

    private void pairs(int i, float dt, Out o, int slot) {
        if (!ghost[i] && (ignore[i] & TERRAIN) == 0) contact(i, 0, dt, o);
        int end = slot<0 ? broad.candidates(i, box, o.found) : o.candidates[slot+1];
        int[] list = slot<0 ? o.found[0] : o.candidates;
        for (int h = slot<0 ? 0 : list[slot]; h < end; h++) {
            int j = list[h];
            // 两个都在这一轮：编号小的管。以前轮次的已经和我配过了
            if (j == i || (invM[j] > 0 && set[j] < 0 && (!round[j] || j < i))) continue;
            if (ghost[i] && ghost[j] || skips(i, j)) continue;
            boolean flip = shape[i].parts.length > 0 && (shape[j].parts.length == 0 || shape[j].n < shape[i].n);
            int mark = o.count;
            boolean touch = contact(flip ? j : i, flip ? i : j, dt, o);
            if (set[j] < 0) continue;
            if (!touch) o.count = mark;   // 只是靠近，不叫醒，也不能留给求解器
            else {
                if (o.wakes == o.wake.length) o.wake = Arrays.copyOf(o.wake, o.wakes * 2);
                o.wake[o.wakes++] = j;
            }
        }
    }

    /** 两边相对挪动不到这么多，就沿用上次找到的接触点，只更新间距。比 {@link #MARGIN} 小得多，不会漏掉新碰上的。 */
    private static final float SAME = 0.004F;
    /** 最多沿用几步：方块、形状、材质改了也很快就会重新找。 */
    private static final int KEEP = Integer.getInteger("lordera.physics.keep", 8);

    /**
     * 堆着、停着的东西每步几乎没动，不用重新找接触点：两边各自记着点在自己身上哪里，看它们错开了多少就知道间距。
     * 返回 false 就得重新找。
     */
    private boolean reuse(int a, int b, int old, Out o) {
        if (pa[old] != a || pb[old] != b) return false;
        int first = old * REC, qa = a * 4, qb = b * 4;
        if (pf[first + AGE] >= KEEP) return false;
        // 相对转了多少
        float[] f = pf;
        turn(qa, qb, o.turn);
        float dot = Math.abs(o.turn[0] * f[first + TURN] + o.turn[1] * f[first + TURN + 1] + o.turn[2] * f[first + TURN + 2] + o.turn[3] * f[first + TURN + 3]);
        float size = b == 0 ? shape[a].radius : Math.min(shape[a].radius, shape[b].radius), most = Math.min(0.01F, SAME / Math.max(0.1F, size));
        if (dot < 1 - most * most * 0.125F) return false;
        int end = old, start = o.count;
        while (end < prevCount && pa[end] == a && pb[end] == b) end++;
        double rx = pos[b * 3] - pos[a * 3], ry = pos[b * 3 + 1] - pos[a * 3 + 1], rz = pos[b * 3 + 2] - pos[a * 3 + 2];
        float mx = (float) (rx - f[first + BASE] - f[first + BASE + 3]), my = (float) (ry - f[first + BASE + 1] - f[first + BASE + 4]), mz = (float) (rz - f[first + BASE + 2] - f[first + BASE + 5]);
        if (b == 0 && mx * mx + my * my + mz * mz > SAME * SAME) return false;
        int ra = a * 9, rb = b * 9;
        boolean touching = false;
        for (int k = old; k < end; k++) {
            if (pn[k] == 0) continue;
            room(o);
            int from = k * REC, w = o.count * REC, cnt = pn[k];
            float[] g = o.f;
            System.arraycopy(f, from, g, w, REC);
            float ux = f[from + UP], uy = f[from + UP + 1], uz = f[from + UP + 2], nx = ux, ny = uy, nz = uz;
            if (b != 0) {
                nx = rot[rb] * ux + rot[rb + 1] * uy + rot[rb + 2] * uz;
                ny = rot[rb + 3] * ux + rot[rb + 4] * uy + rot[rb + 5] * uz;
                nz = rot[rb + 6] * ux + rot[rb + 7] * uy + rot[rb + 8] * uz;
            }
            g[w] = nx; g[w + 1] = ny; g[w + 2] = nz;
            for (int p = 0; p < cnt; p++) {
                int l = from + LOCAL + p * 3, j = from + FAR + p * 3, q = w + POINT + p * 4;
                float x = f[l], y = f[l + 1], z = f[l + 2];
                float px = rot[ra] * x + rot[ra + 1] * y + rot[ra + 2] * z, py = rot[ra + 3] * x + rot[ra + 4] * y + rot[ra + 5] * z, pz = rot[ra + 6] * x + rot[ra + 7] * y + rot[ra + 8] * z;
                x = f[j]; y = f[j + 1]; z = f[j + 2];
                float ex, ey, ez;
                if (b == 0) { ex = x + mx; ey = y + my; ez = z + mz; }
                else {
                    ex = (float) (rot[rb] * x + rot[rb + 1] * y + rot[rb + 2] * z + rx);
                    ey = (float) (rot[rb + 3] * x + rot[rb + 4] * y + rot[rb + 5] * z + ry);
                    ez = (float) (rot[rb + 6] * x + rot[rb + 7] * y + rot[rb + 8] * z + rz);
                }
                ex -= px; ey -= py; ez -= pz;
                if (ex * ex + ey * ey + ez * ez > SAME * SAME) {
                    o.count = start;
                    return false;
                }
                float gap = f[from + GAP + p] + ex * nx + ey * ny + ez * nz;
                g[q] = px; g[q + 1] = py; g[q + 2] = pz; g[q + 3] = gap;
                touching |= gap < MARGIN;
            }
            g[w + AGE]++;
            o.a[o.count] = a;
            o.b[o.count] = b;
            o.n[o.count++] = cnt;
        }
        if (!touching) o.count = start;
        return touching;
    }

    /** qb⁻¹ · qa */
    private void turn(int a, int b, float[] out) {
        float ax = q[a], ay = q[a + 1], az = q[a + 2], aw = q[a + 3], bx = -q[b], by = -q[b + 1], bz = -q[b + 2], bw = q[b + 3];
        out[0] = bw * ax + bx * aw + by * az - bz * ay;
        out[1] = bw * ay - bx * az + by * aw + bz * ax;
        out[2] = bw * az + bx * ay - by * ax + bz * aw;
        out[3] = bw * aw - bx * ax - by * ay - bz * az;
    }

    /** 记下这次是在什么样子下找到的，后面几步好沿用。 */
    private void base(int a, int b, Out o, int w, int cnt) {
        float[] f = o.f;
        int rb = b * 9;
        double rx = pos[b * 3] - pos[a * 3], ry = pos[b * 3 + 1] - pos[a * 3 + 1], rz = pos[b * 3 + 2] - pos[a * 3 + 2];
        f[w + BASE] = (float) rx; f[w + BASE + 1] = (float) ry; f[w + BASE + 2] = (float) rz;
        // 世界坐标很大，单精度装不下的那点零头另外记
        f[w + BASE + 3] = (float) (rx - (float) rx); f[w + BASE + 4] = (float) (ry - (float) ry); f[w + BASE + 5] = (float) (rz - (float) rz);
        turn(a * 4, b * 4, o.turn);
        System.arraycopy(o.turn, 0, f, w + TURN, 4);
        float x = f[w], y = f[w + 1], z = f[w + 2];
        if (b == 0) { f[w + UP] = x; f[w + UP + 1] = y; f[w + UP + 2] = z; }
        else for (int d = 0; d < 3; d++) f[w + UP + d] = rot[rb + d] * x + rot[rb + 3 + d] * y + rot[rb + 6 + d] * z;
        for (int p = 0; p < cnt; p++) {
            int i = w + POINT + p * 4, j = w + FAR + p * 3;
            x = f[i]; y = f[i + 1]; z = f[i + 2];
            f[w + GAP + p] = f[i + 3];
            if (b == 0) { f[j] = x; f[j + 1] = y; f[j + 2] = z; continue; }
            x = (float) (x - rx); y = (float) (y - ry); z = (float) (z - rz);
            for (int d = 0; d < 3; d++) f[j + d] = rot[rb + d] * x + rot[rb + 3 + d] * y + rot[rb + 6 + d] * z;
        }
        f[w + AGE] = (a * 5 + b * 3) & 3;   // 错开，不要都挤在同一步重新找
    }

    private static void room(Out o) {
        if (o.count < o.a.length) return;
        o.a = Arrays.copyOf(o.a, o.count * 2);
        o.b = Arrays.copyOf(o.b, o.count * 2);
        o.n = Arrays.copyOf(o.n, o.count * 2);
        o.f = Arrays.copyOf(o.f, o.count * 2 * REC);
    }

    private boolean contact(int a, int b, float dt, Out o) {
        int va = a * 8, vb = b * 8;
        float x = vel[vb] - vel[va], y = vel[vb + 1] - vel[va + 1], z = vel[vb + 2] - vel[va + 2];
        Shape s = shape[a], t = b == 0 ? null : shape[b];
        float speed = (float) Math.sqrt(x * x + y * y + z * z) + spin(va) * s.radius + (t == null ? 0 : spin(vb) * t.radius);
        int old = find(key(a, b));
        // 刚被撞飞的得往前看，不能沿用
        Cut ca = pairCut(a,b), cb = pairCut(b,a);
        if ((b != 0 || !terrainChanged) && ca == null && cb == null && old >= 0 && speed * dt < 0.01F && reuse(a, b, old, o)) return true;
        float margin = MARGIN + Math.min(speed * dt, Math.min(s.thin, t == null ? 0.5F : t.thin));
        System.arraycopy(rot, a * 9, o.ra, 0, 9);
        System.arraycopy(rot, b * 9, o.rb, 0, 9);
        System.arraycopy(pos, a * 3, o.at, 0, 3);
        System.arraycopy(pos, b * 3, o.bt, 0, 3);
        Collide c = o.c;
        c.begin();
        c.cut(ca, cb, o.at);
        shapes(terrain, o, s, o.at, o.ra, t, o.bt, o.rb, margin);
        if (c.groups == 0) return false;
        c.finish();
        float mu = (float) Math.sqrt(friction[a] * (b == 0 ? terrainFriction : friction[b])), rest = Math.max(restitution[a], b == 0 ? terrainRestitution : restitution[b]);
        float[] r = o.ra;
        boolean touching = false, skinned = s.surfaced() || (t == null ? terrain.surfaced : t.surfaced());
        for (int g = 0; g < c.groups; g++) {
            if (c.count[g] == 0) continue;
            room(o);
            int w = o.count * REC;
            float[] f = o.f;
            Arrays.fill(f, w, w + REC, 0);
            o.a[o.count] = a;
            o.b[o.count] = b;
            int cnt = o.n[o.count++] = c.count[g];
            System.arraycopy(c.gn, g * 3, f, w + NORMAL, 3);
            System.arraycopy(c.gp, g * Collide.CAP * 4, f, w + POINT, cnt * 4);
            f[w + MEDIUM] = c.medium[g] ? 1 : 0;
            f[w + FRICTION] = mu;
            f[w + REST] = rest;
            if (skinned) skin(a, b, s, t, o, w, cnt);
            for (int p = 0; p < cnt; p++) {
                int q = w + POINT + p * 4, l = w + LOCAL + p * 3;
                float px = f[q], py = f[q + 1], pz = f[q + 2];
                touching |= f[q + 3] < MARGIN;
                for (int d = 0; d < 3; d++) f[l + d] = r[d] * px + r[3 + d] * py + r[6 + d] * pz;
            }
            if (old >= 0) match(a, b, old, f, w, cnt);
            base(a, b, o, w, cnt);
        }
        return touching;
    }

    /** 每个接触点两边各是什么材质，取平均：冰甲板上滑，旁边的木头不滑；翻过来就按朝下的那一面算。 */
    private void skin(int a, int b, Shape s, Shape t, Out o, int w, int cnt) {
        float[] f = o.f, r = o.ra, q = o.rb, k = o.skin;
        float nx = f[w], ny = f[w + 1], nz = f[w + 2], mu = 0, rest = f[w + REST];
        for (int p = 0; p < cnt; p++) {
            int i = w + POINT + p * 4;
            float x = f[i], y = f[i + 1], z = f[i + 2], one = friction[a], two;
            if (s.surfaced()) {
                s.touch(r[0] * x + r[3] * y + r[6] * z, r[1] * x + r[4] * y + r[7] * z, r[2] * x + r[5] * y + r[8] * z,
                        r[0] * nx + r[3] * ny + r[6] * nz, r[1] * nx + r[4] * ny + r[7] * nz, r[2] * nx + r[5] * ny + r[8] * nz, k);
                if (k[0] >= 0) one = k[0];
                rest = Math.max(rest, k[1]);
            }
            float in = Math.max(0, f[i + 3]);
            if (t == null) {
                two = terrainFriction;
                if (terrain.surfaced) {
                    in += 0.1F;
                    int gx = (int) Math.floor(pos[a * 3] + x + nx * in), gy = (int) Math.floor(pos[a * 3 + 1] + y + ny * in), gz = (int) Math.floor(pos[a * 3 + 2] + z + nz * in);
                    float g = terrain.friction(gx, gy, gz);
                    if (g >= 0) two = g;
                    rest = Math.max(rest, terrain.bounce(gx, gy, gz));
                }
            } else {
                two = friction[b];
                if (t.surfaced()) {
                    x += (float) (pos[a * 3] - pos[b * 3]) + nx * in;
                    y += (float) (pos[a * 3 + 1] - pos[b * 3 + 1]) + ny * in;
                    z += (float) (pos[a * 3 + 2] - pos[b * 3 + 2]) + nz * in;
                    t.touch(q[0] * x + q[3] * y + q[6] * z, q[1] * x + q[4] * y + q[7] * z, q[2] * x + q[5] * y + q[8] * z,
                            -(q[0] * nx + q[3] * ny + q[6] * nz), -(q[1] * nx + q[4] * ny + q[7] * nz), -(q[2] * nx + q[5] * ny + q[8] * nz), k);
                    if (k[0] >= 0) two = k[0];
                    rest = Math.max(rest, k[1]);
                }
            }
            mu += (float) Math.sqrt(one * two);
        }
        f[w + FRICTION] = mu / cnt;
        f[w + REST] = rest;
    }

    private final float[] tread = new float[2];

    /** 物体表面上这一点（相对质心，世界轴）的摩擦，轮子问的。 */
    float friction(int i, float x, float y, float z, float nx, float ny, float nz) {
        Shape s = shape[i];
        if (!s.surfaced()) return friction[i];
        int o = i * 9;
        s.touch(rot[o] * x + rot[o + 3] * y + rot[o + 6] * z, rot[o + 1] * x + rot[o + 4] * y + rot[o + 7] * z, rot[o + 2] * x + rot[o + 5] * y + rot[o + 8] * z,
                rot[o] * nx + rot[o + 3] * ny + rot[o + 6] * nz, rot[o + 1] * nx + rot[o + 4] * ny + rot[o + 7] * nz, rot[o + 2] * nx + rot[o + 5] * ny + rot[o + 8] * nz, tread);
        return tread[0] >= 0 ? tread[0] : friction[i];
    }

    private float spin(int v) {
        return (float) Math.sqrt(vel[v + 3] * vel[v + 3] + vel[v + 4] * vel[v + 4] + vel[v + 5] * vel[v + 5]);
    }

    /** 从上一步的同一对物体里找法线差不多、位置差不多的点，接着用它的冲量。 */
    private void match(int a, int b, int old, float[] f, int w, int cnt) {
        int best = -1;
        float near = 0.9F;
        for (int k = old; k < prevCount && pa[k] == a && pb[k] == b; k++) {
            if (pn[k] == 0) continue;
            int o = k * REC;
            if (pf[o+MEDIUM] != f[w+MEDIUM]) continue;
            float d = pf[o] * f[w] + pf[o + 1] * f[w + 1] + pf[o + 2] * f[w + 2];
            if (d > near) {
                near = d;
                best = k;
            }
        }
        if (best < 0) return;
        int o = best * REC, used = 0;
        for (int p = 0; p < cnt; p++) {
            int l = w + LOCAL + p * 3, hit = -1;
            float min = 0.01F;
            for (int k = 0; k < pn[best]; k++) {
                if ((used >> k & 1) != 0) continue;
                int m = o + LOCAL + k * 3;
                float x = pf[m] - f[l], y = pf[m + 1] - f[l + 1], z = pf[m + 2] - f[l + 2], d = x * x + y * y + z * z;
                if (d < min) {
                    min = d;
                    hit = k;
                }
            }
            if (hit < 0) continue;
            used |= 1 << hit;
            f[w + IMPULSE + p] = pf[o + IMPULSE + hit];
        }
        if (used != 0) System.arraycopy(pf, o + TANGENT, f, w + TANGENT, 4);
    }

    /** 两个形状在给定姿态下的接触。{@code t == null} 是地形。 */
    static void shapes(Grid terrain, Out o, Shape s, double[] at, float[] ra, Shape t, double[] bt, float[] rb, float margin) {
        Collide c = o.c;
        double dx = at[0] - bt[0], dy = at[1] - bt[1], dz = at[2] - bt[2];
        // 对方各片方块在世界里的朝向
        float[][] turned = null;
        if (t != null) for (int k = 0; k < t.parts.length; k++) if (t.parts[k].rot != null) {
            if (turned == null) turned = new float[t.parts.length][];
            mul(rb, t.parts[k].rot, 0, turned[k] = new float[9]);
        }
        for (int i = 0; i < s.n; i++) {
            float x = s.center[i * 3], y = s.center[i * 3 + 1], z = s.center[i * 3 + 2];
            float ax = ra[0] * x + ra[1] * y + ra[2] * z, ay = ra[3] * x + ra[4] * y + ra[5] * z, az = ra[6] * x + ra[7] * y + ra[8] * z;
            float[] wa = ra;
            if (s.rot != null) mul(ra, s.rot, i * 9, wa = o.m);
            Form f = s.form(i);
            int cover = s.covered == null ? 0 : s.covered[i];
            if (t == null) {
                c.grid(wa, ax, ay, az, s.half, i * 3, f, cover, rb, terrain, dx + ax, dy + ay, dz + az, margin);
                continue;
            }
            for (int k = 0; k < t.parts.length; k++) {
                Shape.Part p = t.parts[k];
                float[] wb = turned == null || turned[k] == null ? rb : turned[k];
                // 片的原点相对对方质心，转到世界
                double ox = p.at[0] - t.com[0], oy = p.at[1] - t.com[1], oz = p.at[2] - t.com[2];
                double px = dx + ax - (rb[0] * ox + rb[1] * oy + rb[2] * oz), py = dy + ay - (rb[3] * ox + rb[4] * oy + rb[5] * oz), pz = dz + az - (rb[6] * ox + rb[7] * oy + rb[8] * oz);
                c.grid(wa, ax, ay, az, s.half, i * 3, f, cover, wb, p.grid, wb[0] * px + wb[3] * py + wb[6] * pz, wb[1] * px + wb[4] * py + wb[7] * pz,
                        wb[2] * px + wb[5] * py + wb[8] * pz, margin);
            }
            float ha = (float) Math.sqrt(s.half[i * 3] * s.half[i * 3] + s.half[i * 3 + 1] * s.half[i * 3 + 1] + s.half[i * 3 + 2] * s.half[i * 3 + 2]);
            boolean batch=c.geometry!=null && f==null && t.forms==null && t.rot==null && t.solo>=8 && t.solo<=512;
            if (batch) c.beginBoxes(wa,rb,s.half,i*3,margin,t.solo);
            for (int j = 0; j < t.solo; j++) {
                x = t.center[j * 3]; y = t.center[j * 3 + 1]; z = t.center[j * 3 + 2];
                float bx = (float) (rb[0] * x + rb[1] * y + rb[2] * z - dx), by = (float) (rb[3] * x + rb[4] * y + rb[5] * z - dy), bz = (float) (rb[6] * x + rb[7] * y + rb[8] * z - dz);
                float hb = (float) Math.sqrt(t.half[j * 3] * t.half[j * 3] + t.half[j * 3 + 1] * t.half[j * 3 + 1] + t.half[j * 3 + 2] * t.half[j * 3 + 2]);
                float ex = bx - ax, ey = by - ay, ez = bz - az, reach = ha + hb + margin;
                if (ex * ex + ey * ey + ez * ez > reach * reach) continue;
                float[] wb = rb;
                if (t.rot != null) mul(rb, t.rot, j * 9, wb = new float[9]);
                Form g = t.form(j);
                if (batch) c.queueBox(rb,ax,ay,az,bx,by,bz,t.half,j*3);
                else if (f == null && g == null) c.boxes(wa, ax, ay, az, s.half, i * 3, 0, wb, bx, by, bz, t.half, j * 3, 0, margin);
                else c.solids(wa, ax, ay, az, s.half, i * 3, f, cover, wb, bx, by, bz, t.half, j * 3, g, 0, margin);
            }
            if (batch) c.endBoxes(rb);
        }
    }

    private static void mul(float[] a, float[] b, int o, float[] out) {
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) out[i * 3 + j] = a[i * 3] * b[o + j] + a[i * 3 + 1] * b[o + 3 + j] + a[i * 3 + 2] * b[o + 6 + j];
    }

    // ==================== 分块和准备 ====================

    private void prepare(float dt, Crew crew) {
        int m = manifolds;
        if (color.length < m) {
            color = new int[ma.length];
            lane = new int[ma.length];
        }
        Arrays.fill(mask, 0, size, 0);
        int[] count = new int[COLORS + 1];
        for (int k = 0; k < m; k++) {
            int a = ma[k], b = mb[k];
            boolean da = invM[a] > 0, db = invM[b] > 0;
            long u = (da ? mask[a] : 0) | (db ? mask[b] : 0);
            int c = Math.min(COLORS, Long.numberOfTrailingZeros(~u));
            if (c < COLORS) {
                if (da) mask[a] |= 1L << c;
                if (db) mask[b] |= 1L << c;
            }
            color[k] = c;
            lane[k] = count[c]++;
        }
        int at = 0;
        for (int c = 0; c <= COLORS; c++) {
            colorStart[c] = at;
            at += c == COLORS ? count[c] : (count[c] + Kernel.W - 1) / Kernel.W;   // 颜色不够的一条占一块，单线程做
        }
        colorStart[COLORS + 1] = blockCount = at;
        if (blocks.length < at * Kernel.SIZE) {
            int cap = at + at / 2 + 8;
            blocks = new float[cap * Kernel.SIZE];
            blockBody = new int[cap * 16];
            blockManifold = new int[cap * 8];
        }
        Arrays.fill(blockManifold, 0, at * 8, -1);
        for (int k = 0; k < m; k++) {
            int c = color[k];
            blockManifold[c == COLORS ? (colorStart[c] + lane[k]) * 8 : colorStart[c] * 8 + lane[k]] = k;
        }
        float h = dt / passes;
        float[] soft = soft(Math.min(30, 0.25F / h), 10, h), stiff = soft(Math.min(60, 0.5F / h), 10, h);
        crew.run((at + 7) / 8, t -> {
            for (int b = t * 8; b < Math.min(blockCount, t * 8 + 8); b++) fill(b, soft, stiff);
        });
        for (Joint j : joints) if (live(j)) j.prepare(this, h);
        rolling.clear();
        for (Wheel w : wheels) if (where[w.a] >= 0) {
            w.prepare(this, h);
            rolling.add(w);
        }
        if (yielding) {
            for (int k = 0; k < manifolds; k++) {
                boolean reverse = mb[k] != 0 && yieldingParts.get(ma[k]);
                int part = reverse ? ma[k] : mb[k];
                if (part != 0 && !yieldingParts.get(part)) {
                    if (pairOverload != null && !ghost[ma[k]] && !ghost[part]
                            && group[ma[k]] != LIVING && group[part] != LIVING) gatherPair(k);
                    continue;
                }
                int a = reverse ? mb[k] : ma[k], w = k * REC, c = color[k];
                if (ghost[a] || group[a] == LIVING) continue;
                int o = c == COLORS ? (colorStart[c] + lane[k]) * Kernel.SIZE
                        : (colorStart[c] + lane[k] / Kernel.W) * Kernel.SIZE + lane[k] % Kernel.W;
                int cnt = mn[k];
                float mx = 0, my = 0, mz = 0;
                if (part == 0 && cnt > 1) {
                    for (int j = 0; j < cnt; j++) {
                        int v = w + POINT + j * 4;
                        mx += mf[v]; my += mf[v + 1]; mz += mf[v + 2];
                    }
                    float inv = 1F / cnt;
                    mx *= inv; my *= inv; mz *= inv;
                }
                for (int j = 0; j < cnt; j++) {
                    int v = w + POINT + j * 4;
                    int x, y, z;
                    if (part != 0) {
                        x = (int) Math.floor(pos[part * 3]);
                        y = (int) Math.floor(pos[part * 3 + 1]);
                        z = (int) Math.floor(pos[part * 3 + 2]);
                    } else {
                        // Contact coordinates are midpoints. Project back to the face of B,
                        // especially when the lower half of the body has sunk past the surface.
                        float in = (mf[w+MEDIUM]!=0 ? mf[v+3]*.5F : Math.max(0,mf[v+3])) + .05F;
                        double px = pos[a * 3] + mf[v] + mf[w] * in;
                        double py = pos[a * 3 + 1] + mf[v + 1] + mf[w + 1] * in;
                        double pz = pos[a * 3 + 2] + mf[v + 2] + mf[w + 2] * in;
                        x = (int) Math.floor(px);
                        y = (int) Math.floor(py);
                        z = (int) Math.floor(pz);
                        if (!hasBearing(x, y, z)) {
                            boolean found = false;
                            if (cnt > 1) {
                                double dx = mx - mf[v], dy = my - mf[v + 1], dz = mz - mf[v + 2];
                                double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                                if (len > 1e-4) {
                                    double s = Math.min(0.08, len * 0.5) / len;
                                    int cx = (int) Math.floor(px + dx * s);
                                    int cy = (int) Math.floor(py + dy * s);
                                    int cz = (int) Math.floor(pz + dz * s);
                                    if (hasBearing(cx, cy, cz)) { x = cx; y = cy; z = cz; found = true; }
                                }
                            }
                            if (!found && Math.abs(mf[w + 1]) < 0.5F && py - y > 0.94 && hasBearing(x, y + 1, z)) {
                                y += 1;
                                found = true;
                            }
                            if (!found && !terrain.solid(x, y, z)) {
                                int sx = (int) Math.floor(pos[a * 3] + mf[v] * .9999 + mf[w] * in);
                                int sy = (int) Math.floor(pos[a * 3 + 1] + mf[v + 1] * .9999 + mf[w + 1] * in);
                                int sz = (int) Math.floor(pos[a * 3 + 2] + mf[v + 2] * .9999 + mf[w + 2] * in);
                                if (terrain.solid(sx, sy, sz)) { x = sx; y = sy; z = sz; found = true; }
                                else if (mf[v + 3] < 0) {
                                    int bx = (int) Math.floor(pos[a * 3] + mf[v] - mf[w] * .05F);
                                    int by = (int) Math.floor(pos[a * 3 + 1] + mf[v + 1] - mf[w + 1] * .05F);
                                    int bz = (int) Math.floor(pos[a * 3 + 2] + mf[v + 2] - mf[w + 2] * .05F);
                                    if (terrain.solid(bx, by, bz)) { x = bx; y = by; z = bz; found = true; }
                                }
                                if (!found && mf[w+MEDIUM]==0) continue;
                            }
                        }
                    }
                    if (part == 0 && terrain.hasMedia) {
                        boolean mediumContact = mf[w+MEDIUM] != 0;
                        if (mediumContact != (terrain.mediumRow(x,1,y,z) != 0)) {
                            if (!mediumContact) continue;
                            boolean found = false;
                            for (int corner=0;corner<8;corner++) {
                                int sx=(int)Math.floor(pos[a*3]+mf[v]+mf[w]*(mf[v+3]*.5F+.05F)+((corner&1)==0?.02:-.02));
                                int sy=(int)Math.floor(pos[a*3+1]+mf[v+1]+mf[w+1]*(mf[v+3]*.5F+.05F)+((corner&2)==0?.02:-.02));
                                int sz=(int)Math.floor(pos[a*3+2]+mf[v+2]+mf[w+2]*(mf[v+3]*.5F+.05F)+((corner&4)==0?.02:-.02));
                                if (terrain.mediumRow(sx,1,sy,sz)!=0) { x=sx; y=sy; z=sz; found=true; break; }
                            }
                            if (!found) continue;
                        }
                    }
                    pressure.add(terrain, x, y, z, reverse ? -a : a, o, j, null, k, part);
                }
            }
            for (Wheel wheel : rolling) {
                int g = wheel.ground;
                if (g == 0) pressure.add(terrain, wheel.cell[0], wheel.cell[1], wheel.cell[2], wheel.a, 0, 0, wheel, -1, 0);
                else if (g > 0 && yieldingParts.get(g))
                    pressure.add(terrain, (int)Math.floor(pos[g*3]), (int)Math.floor(pos[g*3+1]),
                            (int)Math.floor(pos[g*3+2]), wheel.a, 0, 0, wheel, -1, g);
            }
            pressure.prepare(this, blocks, vel, h, manifolds, dt);
        }
    }

    private void gatherPair(int k) {
        int a = ma[k], b = mb[k], w = k * REC, c = color[k];
        if (shape[a].parts.length == 0 && shape[b].parts.length == 0) return;
        int offset = c == COLORS ? (colorStart[c] + lane[k]) * Kernel.SIZE
                : (colorStart[c] + lane[k] / Kernel.W) * Kernel.SIZE + lane[k] % Kernel.W;
        for (int j = 0; j < mn[k]; j++) {
            int v = w + POINT + j * 4;
            for (int side = 0; side < 2; side++) {
                int i = side == 0 ? a : b, o = i * 9;
                if (shape[i].parts.length == 0) continue;
                float sign = side == 0 ? 1 : -1;
                float nx = mf[w]*sign, ny = mf[w+1]*sign, nz = mf[w+2]*sign;
                float x = (float)(pos[a*3]-pos[i*3])+mf[v];
                float y = (float)(pos[a*3+1]-pos[i*3+1])+mf[v+1];
                float z = (float)(pos[a*3+2]-pos[i*3+2])+mf[v+2];
                // Reconstruct the material face instead of sampling the midpoint deep inside a layer.
                float offsetToSurface = -.5F*mf[v+3];
                x += nx*offsetToSurface;
                y += ny*offsetToSurface;
                z += nz*offsetToSurface;
                shape[i].press(pressure,a,b,offset,j,k,
                        rot[o]*x+rot[o+3]*y+rot[o+6]*z, rot[o+1]*x+rot[o+4]*y+rot[o+7]*z, rot[o+2]*x+rot[o+5]*y+rot[o+8]*z,
                        rot[o]*nx+rot[o+3]*ny+rot[o+6]*nz, rot[o+1]*nx+rot[o+4]*ny+rot[o+7]*nz, rot[o+2]*nx+rot[o+5]*ny+rot[o+8]*nz);
            }
        }
    }

    private boolean hasBearing(int x, int y, int z) {
        if (!terrain.solid(x, y, z)) return false;
        Grid.Section s = terrain.loaded(x, y, z);
        return s != null && s.bearings[(y & 15) << 8 | (z & 15) << 4 | x & 15] != null;
    }

    private static float[] soft(float hertz, float zeta, float h) {
        float om = 2 * (float) Math.PI * hertz, a1 = 2 * zeta + h * om, a2 = h * om * a1, a3 = 1 / (1 + a2);
        return new float[]{om / a1, a2 * a3, a3};
    }

    private boolean live(Joint h) {
        return where[h.a] >= 0 || where[h.b] >= 0;
    }

    private void fill(int block, float[] soft, float[] stiff) {
        final int W = Kernel.W, P = Kernel.P, PS = Kernel.PS;
        float[] c = blocks;
        int base = block * Kernel.SIZE;
        Arrays.fill(c, base, base + Kernel.SIZE, 0);
        for (int l = 0; l < W; l++) {
            int k = blockManifold[block * 8 + l], o = base + l;
            if (k < 0) {
                blockBody[block * 16 + l] = blockBody[block * 16 + 8 + l] = 0;
                continue;
            }
            int a = ma[k], b = mb[k], w = k * REC, cnt = mn[k], ia = a * 6, ib = b * 6;
            blockBody[block * 16 + l] = a;
            blockBody[block * 16 + 8 + l] = b;
            float[] f = mf;
            float nx = f[w], ny = f[w + 1], nz = f[w + 2], m = invM[a] + invM[b];
            float bx = (float) (pos[a * 3] - pos[b * 3]), by = (float) (pos[a * 3 + 1] - pos[b * 3 + 1]), bz = (float) (pos[a * 3 + 2] - pos[b * 3 + 2]);
            c[o] = nx; c[o + W] = ny; c[o + 2 * W] = nz;
            float x1, y1, z1;
            if (Math.abs(nx) < 0.57735F) { x1 = 0; y1 = nz; z1 = -ny; } else { x1 = ny; y1 = -nx; z1 = 0; }
            float len = 1 / (float) Math.sqrt(x1 * x1 + y1 * y1 + z1 * z1);
            x1 *= len; y1 *= len; z1 *= len;
            float x2 = ny * z1 - nz * y1, y2 = nz * x1 - nx * z1, z2 = nx * y1 - ny * x1;
            c[o + 3 * W] = x1; c[o + 4 * W] = y1; c[o + 5 * W] = z1;
            c[o + 6 * W] = x2; c[o + 7 * W] = y2; c[o + 8 * W] = z2;
            c[o + Kernel.MA * W] = invM[a];
            c[o + Kernel.MB * W] = invM[b];
            c[o + Kernel.MU * W] = f[w + FRICTION];
            float[] s = invM[a] == 0 || invM[b] == 0 ? stiff : soft;
            // 地形的穿透偏差只在位置通道解，标量和 SIMD 共用这份参数。
            c[o + Kernel.RATE * W] = b == 0 ? 0 : s[0];
            c[o + Kernel.MS * W] = s[1];
            c[o + Kernel.IS * W] = s[2];
            float mx = 0, my = 0, mz = 0;
            for (int p = 0; p < cnt; p++) {
                int v = w + POINT + p * 4, t = o + (P + p * PS) * W;
                float px = f[v], py = f[v + 1], pz = f[v + 2];
                mx += px; my += py; mz += pz;
                float k0 = row(c, t, W, px, py, pz, px + bx, py + by, pz + bz, nx, ny, nz, ia, ib, m, b == 0);
                c[t + Kernel.S0 * W] = f[v + 3];
                c[t + Kernel.EM * W] = k0 > 0 ? 1 / k0 : 0;
                c[t + Kernel.LIMIT * W] = Float.POSITIVE_INFINITY;
                c[t + Kernel.JN * W] = f[w + IMPULSE + p];
            }
            float inv = 1F / cnt;
            mx *= inv; my *= inv; mz *= inv;
            for (int p = 0; p < cnt; p++) {
                int v = w + POINT + p * 4;
                float x = f[v] - mx, y = f[v + 1] - my, z = f[v + 2] - mz;
                c[o + (Kernel.ARM + p) * W] = (float) Math.sqrt(x * x + y * y + z * z);
            }
            float tx = f[w + TANGENT], ty = f[w + TANGENT + 1], tz = f[w + TANGENT + 2];
            for (int d = 0; d < 2; d++) {
                int t = o + (Kernel.F + d * Kernel.FS) * W;
                float x = d == 0 ? x1 : x2, y = d == 0 ? y1 : y2, z = d == 0 ? z1 : z2;
                float k0 = row(c, t, W, mx, my, mz, mx + bx, my + by, mz + bz, x, y, z, ia, ib, m, b == 0);
                c[t + Kernel.EMT * W] = k0 > 0 ? 1 / k0 : 0;
                c[t + Kernel.JT * W] = tx * x + ty * y + tz * z;
            }
            int t = o + Kernel.TW * W;
            float[] i = invI;
            float ux = i[ia] * nx + i[ia + 3] * ny + i[ia + 4] * nz, uy = i[ia + 3] * nx + i[ia + 1] * ny + i[ia + 5] * nz, uz = i[ia + 4] * nx + i[ia + 5] * ny + i[ia + 2] * nz;
            float vx = i[ib] * nx + i[ib + 3] * ny + i[ib + 4] * nz, vy = i[ib + 3] * nx + i[ib + 1] * ny + i[ib + 5] * nz, vz = i[ib + 4] * nx + i[ib + 5] * ny + i[ib + 2] * nz;
            c[t] = ux; c[t + W] = uy; c[t + 2 * W] = uz; c[t + 3 * W] = vx; c[t + 4 * W] = vy; c[t + 5 * W] = vz;
            float kw = (ux + vx) * nx + (uy + vy) * ny + (uz + vz) * nz;
            c[o + Kernel.EMW * W] = kw > 0 ? 1 / kw : 0;
            c[o + Kernel.JW * W] = f[w + TWIST];
        }
    }

    /** 一行约束的力臂叉积和乘过惯量的版本，返回 1/有效质量。 */
    private float row(float[] c, int t, int W, float ax, float ay, float az, float bx, float by, float bz, float x, float y, float z, int ia, int ib, float m, boolean ground) {
        float[] i = invI;
        float px = ay * z - az * y, py = az * x - ax * z, pz = ax * y - ay * x;
        float ux = i[ia] * px + i[ia + 3] * py + i[ia + 4] * pz, uy = i[ia + 3] * px + i[ia + 1] * py + i[ia + 5] * pz, uz = i[ia + 4] * px + i[ia + 5] * py + i[ia + 2] * pz;
        c[t] = px; c[t + W] = py; c[t + 2 * W] = pz;
        c[t + 6 * W] = ux; c[t + 7 * W] = uy; c[t + 8 * W] = uz;
        m += px * ux + py * uy + pz * uz;
        if (ground) return m;
        px = by * z - bz * y; py = bz * x - bx * z; pz = bx * y - by * x;
        ux = i[ib] * px + i[ib + 3] * py + i[ib + 4] * pz;
        uy = i[ib + 3] * px + i[ib + 1] * py + i[ib + 5] * pz;
        uz = i[ib + 4] * px + i[ib + 5] * py + i[ib + 2] * pz;
        c[t + 3 * W] = px; c[t + 4 * W] = py; c[t + 5 * W] = pz;
        c[t + 9 * W] = ux; c[t + 10 * W] = uy; c[t + 11 * W] = uz;
        return m + px * ux + py * uy + pz * uz;
    }

    // ==================== 求解 ====================

    /** 这一步要算的轮子。 */
    private final List<Wheel> rolling = new ArrayList<>();

    @FunctionalInterface public interface ContactSink {
        void sample(int a,int b,double x,double y,double z,float nx,float ny,float nz,double impulse,
                    double ax,double ay,double az,double bx,double by,double bz);
    }
    public ContactSink contactSink;

    // Sample the final constrained impulse once per substep, never once per solver iteration.
    private double contactLocal(int body,int axis,double x,double y,double z) {
        int i=3*body,r=9*body+axis;
        return rot[r]*(x-pos[i])+rot[r+3]*(y-pos[i+1])+rot[r+6]*(z-pos[i+2]);
    }

    private void reportContacts(ContactSink sink) {
        final int W=Kernel.W;
        for(int k=0;k<manifolds;k++) {
            int a=ma[k],b=mb[k],w=k*REC,c=color[k];
            if(ghost[a] || ghost[b] || group[a]==LIVING || group[b]==LIVING) continue;
            int o=c==COLORS ? (colorStart[c]+lane[k])*Kernel.SIZE
                    : (colorStart[c]+lane[k]/W)*Kernel.SIZE+lane[k]%W;
            double total=0,x=0,y=0,z=0;
            for(int j=0;j<mn[k];j++) {
                double impulse=blocks[o+(Kernel.P+j*Kernel.PS+Kernel.JN)*W];
                if(!(impulse>0)) continue;
                int v=w+POINT+j*4;
                x+=mf[v]*impulse; y+=mf[v+1]*impulse; z+=mf[v+2]*impulse;
                total+=impulse;
            }
            if(total<=0) continue;
            x=pos[3*a]+x/total; y=pos[3*a+1]+y/total; z=pos[3*a+2]+z/total;
            sink.sample(a,b,x,y,z,mf[w+NORMAL],mf[w+NORMAL+1],mf[w+NORMAL+2],total,
                    contactLocal(a,0,x,y,z),contactLocal(a,1,x,y,z),contactLocal(a,2,x,y,z),
                    contactLocal(b,0,x,y,z),contactLocal(b,1,x,y,z),contactLocal(b,2,x,y,z));
        }
    }

    private boolean imbalanced(Joint joint) {
        float a=invM[joint.a], b=invM[joint.b];
        return a>0 && b>0 && Math.max(a,b)>64*Math.min(a,b);
    }

    private int[] schedule = new int[0];
    private boolean[] coupled = new boolean[0];

    // No constraint may read an isolated body's intermediate state. Keep the original
    // arithmetic (including speed caps and gyro substeps), but run it in one worker job.
    private int integrateFree(float h, Crew crew) {
        if (!adaptive || awakeCount < 64 || passes < 2) return awakeCount;
        if (schedule.length < awake.length) {
            schedule = new int[awake.length];
            coupled = new boolean[awake.length];
        }
        for (int k=0; k<awakeCount; ++k) {
            int i=awake[k];
            coupled[i] = jointed[i] || ghost[i];
        }
        for (int k=0; k<manifolds; ++k) coupled[ma[k]] = coupled[mb[k]] = true;
        for (Wheel w : rolling) {
            coupled[w.a] = true;
            if (w.ground >= 0) coupled[w.ground] = true;
        }
        for (Mirror m : mirrors) coupled[m.a] = coupled[m.b] = true;
        int front=0, back=awakeCount;
        for (int k=0; k<awakeCount; ++k) {
            int i=awake[k];
            if (coupled[i]) schedule[front++] = i;
            else schedule[--back] = i;
        }
        if (awakeCount-front < 32) return awakeCount;
        final int start = front;
        crew.run((awakeCount-start+63)/64, block -> {
            int limit = Math.min(awakeCount,start+(block+1)*64);
            for (int k=start+block*64; k<limit; ++k) {
                int i = schedule[k];
                for (int s=0; s<passes; ++s) {
                    push(i,h);
                    move(i,h);
                }
            }
        });
        return front;
    }

    // A whole ordered pass, never one JNI call per lane. Resolve once, after mod construction.
    static java.lang.invoke.MethodHandle[] dynamics() { return OptionalDynamics.OPS; }
    private static final boolean NATIVE_CCD=Boolean.getBoolean("lordera.physics.nativeCcd");
    private static final class OptionalDynamics {
        static final java.lang.invoke.MethodHandle[] OPS = bindDynamics();
    }
    private static java.lang.invoke.MethodHandle[] bindDynamics() {
        if (!Boolean.getBoolean("lordera.physics.nativeDynamics")) return null;
        try {
            var provider=Class.forName("com.gaodynasty.lordera.performance.Performance");
            var ops=(java.lang.invoke.MethodHandle[])provider.getMethod("bindDynamicsV1").invoke(null);
            return ops!=null && ops.length==3 ? ops : null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return null;
        }
    }
    java.lang.invoke.MethodHandle[] activeDynamics() { return nativeRejected ? null : dynamics(); }

    private static java.lang.invoke.MethodHandle[] bindGeometry() {
        if (!Boolean.getBoolean("lordera.physics.nativeGeometry")) return null;
        try {
            var provider=Class.forName("com.gaodynasty.lordera.performance.Performance");
            var ops=(java.lang.invoke.MethodHandle[])provider.getMethod("bindGeometryV1").invoke(null);
            return ops!=null && ops.length==3 ? ops : null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return null;
        }
    }

    private static final class OptionalContacts {
        static final java.lang.invoke.MethodHandle[] GEOMETRY = bindGeometry();
        static final java.lang.invoke.MethodHandle HANDLE = bindContacts();
    }

    private static java.lang.invoke.MethodHandle bindContacts() {
        if (!Boolean.getBoolean("lordera.physics.nativeContacts") || Kernel.SIZE != 952) return null;
        try {
            var provider = Class.forName("com.gaodynasty.lordera.performance.Performance");
            return (java.lang.invoke.MethodHandle) provider.getMethod("bindContactsV2").invoke(null);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return null;
        }
    }

    long nativePasses, nativeGroups;
    private boolean[] accepted = new boolean[0];
    private boolean nativeRejected;
    private static final int WARM = 2, BIASED = 1, RELAX = 0;

    private boolean tryRange(int start, int count, float inv, int phase) {
        int status;
        try {
            status = (int) OptionalContacts.HANDLE.invokeExact(blocks, blockBody, vel, dlt, start, count, inv, phase);
        } catch (UnsatisfiedLinkError | java.lang.invoke.WrongMethodTypeException unavailable) {
            return false;
        } catch (Throwable failure) {
            throw new IllegalStateException("Contact pass interrupted", failure);
        }
        if (status < 0) throw new IllegalStateException("Partial native contact pass");
        return status == 1;
    }

    private void javaRange(Kernel kernel, int start, int end, float inv, int phase) {
        for (int b=start; b<end; b++) {
            if (phase==WARM) kernel.warm(blocks, blockBody, b, vel);
            else kernel.solve(blocks, blockBody, b, vel, dlt, inv, phase==BIASED);
        }
    }

    private void orderedRange(Kernel kernel, int start, int end, float inv, int phase) {
        for (int b=start; b<end; b+=1024) {
            if (nativeRejected || !tryRange(b, Math.min(1024,end-b), inv, phase)) {
                nativeRejected = true;
                javaRange(kernel,b,end,inv,phase);
                break;
            }
        }
    }

    // Colors are barriers. Combine small, consecutive colors into an ordered JNI call.
    // Only split a single color, where each dynamic body is owned by one lane.
    private void contactPass(Crew crew, Kernel kernel, float inv, int phase) {
        if (blockCount == 0) return;
        if (OptionalContacts.HANDLE == null || nativeRejected) {
            if (phase==WARM) pass(crew, b -> kernel.warm(blocks, blockBody, b, vel));
            else pass(crew, b -> kernel.solve(blocks, blockBody, b, vel, dlt, inv, phase==BIASED));
            return;
        }
        int cursor=0, workers=crew.parallelism();
        if (workers>1 && blockCount>=40) for (int c=0; c<COLORS; c++) {
            int first=colorStart[c], end=colorStart[c+1], n=end-first;
            if (n<40) continue;
            orderedRange(kernel,cursor,first,inv,phase);
            if (nativeRejected) { cursor=first; break; }
            int width=Math.min(1024,Math.max(12,(n+workers*2-1)/(workers*2)));
            int jobs=(n+width-1)/width;
            if (accepted.length<jobs) accepted=new boolean[jobs];
            crew.run(jobs, j -> {
                int start=first+j*width;
                accepted[j]=tryRange(start,Math.min(width,end-start),inv,phase);
            });
            // If a JVM provided copies instead of pins, retry only untouched chunks
            // after all workers have released their arrays.
            for (int j=0; j<jobs; j++) if (!accepted[j]) {
                nativeRejected=true;
                int start=first+j*width;
                javaRange(kernel,start,Math.min(start+width,end),inv,phase);
            }
            cursor=end;
            if (nativeRejected) break;
            nativeGroups++;
        }
        orderedRange(kernel,cursor,blockCount,inv,phase);
        if (!nativeRejected) nativePasses++;
    }

    private void solve(float dt, Crew crew) {
        float h = dt / passes, inv = 1 / h;
        int constrained = integrateFree(h,crew);
        int[] active = constrained == awakeCount ? awake : schedule;
        int bodies = (constrained + 127) / 128, extra = hard();
        // Extra relaxation only for active high-ratio constraints. Keep the normal iteration
        // count for balanced assemblies, without changing mass or force limits.
        boolean refine=false;
        for (var joint:joints) if (live(joint) && imbalanced(joint)) { refine=true; break; }
        // SIMD 写法没热好之前是解释执行，慢几十倍；两种写法结果逐位一样，随时能换
        Kernel kernel = this.kernel.ready() ? this.kernel : plain;
        for (int s = 0; s < passes; s++) {
            crew.run(bodies, c -> {
                for (int k = c * 128; k < Math.min(constrained, c * 128 + 128); k++) push(active[k], h);
            });
            if (yielding) pressure.resist(this,blocks);
            for (Joint[] g : jointColors) joints(crew, g, this::warm);
            for (Wheel w : rolling) warm(w);
            contactPass(crew, kernel, inv, WARM);
            for (int n = 0; n < jointPasses; n++) for (Joint[] g : jointColors) joints(crew, g, j -> j.solve(this, inv, true));
            if (refine) for (Joint[] g:jointColors) joints(crew,g,j->{ if (imbalanced(j)) j.solve(this,inv,true); });
            for (int n = 0; n < 2; n++) for (Wheel w : rolling) w.solve(this, inv, true);
            contactPass(crew, kernel, inv, BIASED);
            for (int n = 0; n < extra; n++) hardPass(crew, b -> kernel.solve(blocks, blockBody, b, vel, dlt, inv, true));
            join();
            crew.run(bodies, c -> {
                for (int k = c * 128; k < Math.min(constrained, c * 128 + 128); k++) move(active[k], h);
            });
            for (int n = 0; n < jointRelax; n++) for (Joint[] g : jointColors) joints(crew, g, j -> j.solve(this, inv, false));
            if (refine) for (Joint[] g:jointColors) joints(crew,g,j->{ if (imbalanced(j)) j.solve(this,inv,false); });
            for (Joint[] g : jointColors) for (Joint j : g) if ((j.breakForce > 0 || j.breakTorque > 0 || j.watched) && live(j)) j.tally(passes);
            for (int n = 0; n < 2; n++) for (Wheel w : rolling) w.solve(this, inv, false);
            for (Wheel w : rolling) w.move(h);
            contactPass(crew, kernel, inv, RELAX);
            for (int n = 0; n < extra; n++) hardPass(crew, b -> kernel.solve(blocks, blockBody, b, vel, dlt, inv, false));
            // 先完成全部速度约束，再投影，避免同一子步的重复求解把位置修正反馈成速度。
            for (Wheel w : rolling) w.tallyMotor();
            if (yielding) pressure.sample(this,blocks,vel);
            if (contactSink!=null) reportContacts(contactSink);
            if (wear != null) {
                boolean last = s == passes - 1;
                sliding(s == 0, last);
                for (Wheel w : rolling) w.wear(this, last);
            }
            pass(crew, this::separateGround);
            join();
        }
    }

    /**
     * 高速撞上来时一遍解不完，几处接触各给一份冲量，加起来过头就弹飞了，要多解几遍。
     * 只挑迎面速度过了 12 格/秒的物体碰着的那几块，速度每翻一倍多四遍；别处照常一遍，一大堆里撞进来一个不会拖着全堆重算。
     */
    private int hard() {
        java.util.Arrays.fill(hardStart, 0);
        float most = 0;
        for (int k = 0; k < manifolds; k++) {
            float v = closing(k);
            float a=invM[ma[k]], b=invM[mb[k]];
            boolean imbalanced=a>0 && b>0 && Math.max(a,b)>64*Math.min(a,b);
            if (v < (mb[k] == 0 ? 2.5F : imbalanced ? .5F : 12F)) continue;
            most = Math.max(most, imbalanced ? Math.max(v,12F) : v);
            if (hardBody == null) hardBody = new java.util.BitSet();
            if (ma[k] != 0 && invM[ma[k]] > 0) hardBody.set(ma[k]);
            if (mb[k] != 0 && invM[mb[k]] > 0) hardBody.set(mb[k]);
        }
        if (most == 0) return 0;
        if (hardBlocks.length < blockCount) hardBlocks = new int[blockCount * 2];
        int n = 0;
        for (int c = 0; c <= COLORS; c++) {
            hardStart[c] = n;
            for (int b = colorStart[c]; b < colorStart[c + 1]; b++) for (int l = 0; l < 16; l++) if (hardBody.get(blockBody[b * 16 + l])) {
                hardBlocks[n++] = b;
                break;
            }
        }
        hardStart[COLORS + 1] = n;
        hardBody.clear();
        return most < 12 ? 2 : Math.min(24, 4 * (32 - Integer.numberOfLeadingZeros((int) (most / 12))));
    }

    /** 每子步一次位置投影。逐点重算剩余穿透，不把伪冲量写入速度、热启动或受力记录。 */
    private void separateGround(int block) {
        final int w = Kernel.W;
        for (int lane = 0; lane < w; lane++) {
            int a = blockBody[block * 16 + lane];
            if (a == 0 || blockBody[block * 16 + w + lane] != 0 || invM[a] == 0) continue;
            int o = block * Kernel.SIZE + lane, i = a * 8;
            float nx = blocks[o], ny = blocks[o + w], nz = blocks[o + 2 * w];
            float rx = 0, ry = 0, rz = 0, budget = groundShift[a], angle = groundTurn[a];
            for (int p = 0; p < 4 && budget > 0; p++) {
                int t = o + (Kernel.P + p * Kernel.PS) * w;
                float mass = blocks[t + Kernel.EM * w];
                if (mass <= 0) continue;
                float depth = dlt[i] * nx + dlt[i + 1] * ny + dlt[i + 2] * nz
                        + dlt[i + 3] * blocks[t] + dlt[i + 4] * blocks[t + w] + dlt[i + 5] * blocks[t + 2 * w]
                        - blocks[t + Kernel.S0 * w] - 0.005F;
                if (blocks[t + Kernel.JN * w] >= blocks[t + Kernel.LIMIT * w]
                        || yielding && pressure.embedded(blockManifold[block*8+lane],p)) continue;
                if (depth <= 0) continue;
                float correction = Math.min(budget, 0.35F * depth);
                budget -= correction;
                float j = -mass * correction, shift = invM[a] * j;
                dlt[i] += nx * shift;
                dlt[i + 1] += ny * shift;
                dlt[i + 2] += nz * shift;
                float x = j * blocks[t + 6 * w], y = j * blocks[t + 7 * w], z = j * blocks[t + 8 * w];
                float turnLength = (float)Math.sqrt(x*x + y*y + z*z);
                if (turnLength > angle) {
                    float scale = angle / turnLength;
                    x *= scale; y *= scale; z *= scale;
                    angle = 0;
                } else angle -= turnLength;
                dlt[i + 3] += x; dlt[i + 4] += y; dlt[i + 5] += z;
                rx += x; ry += y; rz += z;
            }
            groundShift[a] = budget;
            groundTurn[a] = angle;
            if (rx != 0 || ry != 0 || rz != 0) {
                turn(a, rx, ry, rz, q, a * 4);
                pose(a);
            }
        }
    }

    private float closing(int k) {
        int w = k * REC, a = ma[k] * 8, b = mb[k] * 8;
        return (vel[a] - vel[b]) * mf[w] + (vel[a + 1] - vel[b + 1]) * mf[w + 1] + (vel[a + 2] - vel[b + 2]) * mf[w + 2];
    }

    private void hardPass(Crew crew, java.util.function.IntConsumer f) {
        for (int c = 0; c <= COLORS; c++) {
            int from = hardStart[c], n = hardStart[c + 1] - from;
            if (n == 0) continue;
            if (c == COLORS || n <= 8) for (int b = from; b < from + n; b++) f.accept(hardBlocks[b]);
            else crew.run((n + 7) / 8, t -> {
                for (int b = from + t * 8; b < Math.min(from + n, from + t * 8 + 8); b++) f.accept(hardBlocks[b]);
            });
        }
    }

    // ==================== 受力记录 ====================

    private Loads[] loads = new Loads[0];
    private int[] watched = new int[4];
    private int watchedCount;

    /** 接下来的每一步都把这个物体受的力记进 {@code to}，null 是不记了。 */
    public void watch(int i, Loads to) {
        if (loads.length < shape.length) loads = Arrays.copyOf(loads, shape.length);
        if (loads[i] == null && to != null) {
            if (watchedCount == watched.length) watched = Arrays.copyOf(watched, watchedCount * 2);
            watched[watchedCount++] = i;
        } else if (loads[i] != null && to == null) {
            for (int k = 0; k < watchedCount; k++) if (watched[k] == i) watched[k] = watched[--watchedCount];
        }
        loads[i] = to;
    }

    private Loads loads(int i) {
        return i < loads.length ? loads[i] : null;
    }

    /** 每种连接给两头多少力不用各写一份：看它预先给的那一下让两头的速度变了多少。 */
    private void warm(Joint j) {
        Loads a = loads(j.a), b = loads(j.b);
        if (a == null && b == null) {
            j.warm(this);
            return;
        }
        float[] va = Arrays.copyOfRange(vel, j.a * 8, j.a * 8 + 6), vb = Arrays.copyOfRange(vel, j.b * 8, j.b * 8 + 6);
        j.warm(this);
        if (a != null) felt(j.a, a, va, j.la);
        if (b != null) felt(j.b, b, vb, j.lb);
    }

    private void warm(Wheel w) {
        int g = Math.max(0, w.ground);
        Loads a = loads(w.a), b = loads(g);
        if (a == null && b == null) {
            w.warm(this);
            return;
        }
        float[] va = Arrays.copyOfRange(vel, w.a * 8, w.a * 8 + 6), vb = Arrays.copyOfRange(vel, g * 8, g * 8 + 6);
        w.warm(this);
        if (a != null) felt(w.a, a, va, w.at);
        if (b == null) return;
        // 轮子压在地上的那一点，换成被压的物体的坐标
        float[] r = new float[3];
        rotate(q, w.a * 4, w.at, r);
        double[] c = back(g * 9, r[0] + pos[w.a * 3] - pos[g * 3], r[1] + pos[w.a * 3 + 1] - pos[g * 3 + 1], r[2] + pos[w.a * 3 + 2] - pos[g * 3 + 2]);
        felt(g, b, vb, new float[]{(float) c[0], (float) c[1], (float) c[2]});
    }

    /** 物体自己的方向：力矩 {@code torque} 让它的角速度每秒变多少，和现在的角速度。 */
    public void angular(int i, double[] torque, double[] out, double[] spin) {
        int k = i * 6;
        float[] l = invLocal;
        out[0] = l[k] * torque[0] + l[k + 3] * torque[1] + l[k + 4] * torque[2];
        out[1] = l[k + 3] * torque[0] + l[k + 1] * torque[1] + l[k + 5] * torque[2];
        out[2] = l[k + 4] * torque[0] + l[k + 5] * torque[1] + l[k + 2] * torque[2];
        System.arraycopy(back(i * 9, vel[i * 8 + 3], vel[i * 8 + 4], vel[i * 8 + 5]), 0, spin, 0, 3);
    }

    private void felt(int i, Loads to, float[] was, float[] at) {
        if (invM[i] == 0) return;
        int o = i * 8, k = i * 6, m = i * 9;
        double[] v = new double[6];
        boolean any = false;
        for (int d = 0; d < 6; d++) any |= (v[d] = vel[o + d] - was[d]) != 0;
        if (!any) return;
        double jx = v[0] / invM[i], jy = v[1] / invM[i], jz = v[2] / invM[i];
        // 角冲量 = 惯量 × 角速度的变化
        double xx = invI[k], yy = invI[k + 1], zz = invI[k + 2], xy = invI[k + 3], xz = invI[k + 4], yz = invI[k + 5];
        double cx = yy * zz - yz * yz, cy = xz * yz - xy * zz, cz = xy * yz - xz * yy, det = xx * cx + xy * cy + xz * cz;
        double lx = 0, ly = 0, lz = 0;
        if (det > 0) {
            lx = (cx * v[3] + cy * v[4] + cz * v[5]) / det;
            ly = (cy * v[3] + (xx * zz - xz * xz) * v[4] + (xy * xz - xx * yz) * v[5]) / det;
            lz = (cz * v[3] + (xy * xz - xx * yz) * v[4] + (xx * yy - xy * xy) * v[5]) / det;
        }
        to.joints[0] += jx;
        to.joints[1] += jy;
        to.joints[2] += jz;
        double[] f = back(m, jx, jy, jz), t = back(m, lx, ly, lz);
        double s = to.share / watchDt;
        to.add(at[0], at[1], at[2], f[0] * s, f[1] * s, f[2] * s,
                (t[0] - (at[1] * f[2] - at[2] * f[1])) * s, (t[1] - (at[2] * f[0] - at[0] * f[2])) * s, (t[2] - (at[0] * f[1] - at[1] * f[0])) * s);
    }

    private double watchDt;

    /** 世界方向换成物体自己的。 */
    private double[] back(int m, double x, double y, double z) {
        return new double[]{rot[m] * x + rot[m + 3] * y + rot[m + 6] * z, rot[m + 1] * x + rot[m + 4] * y + rot[m + 7] * z, rot[m + 2] * x + rot[m + 5] * y + rot[m + 8] * z};
    }

    private void watchStart(float dt) {
        watchDt = dt;
        for (int k = 0; k < watchedCount; k++) {
            int i = watched[k];
            Loads l = loads[i];
            Arrays.fill(l.joints, 0);
            l.mark();
            for (int d = 0; d < 3; d++) {
                l.start[d] = vel[i * 8 + d];
                l.pushed[d] = force[i * 6 + d];
            }
        }
    }

    /**
     * 接触一共给了多少，用速度变化减去别的来源得到：撞上来的那一下可能只在其中一个小步里，看最后剩下的冲量会漏掉。
     * 每个接触点先算自己法线方向的那份（下面往上顶、上面往下压，不能混在一起），剩下的（摩擦、漏掉的撞击）再按冲量分。
     */
    private void watchEnd(float dt) {
        if (watchedCount == 0) return;
        float sub = passes / dt;
        for (int k = 0; k < watchedCount; k++) {
            loads[watched[k]].pressed = 0;
            Arrays.fill(loads[watched[k]].along, 0);
        }
        for (int pass = 0; pass < 2; pass++) for (int k = 0; k < manifolds; k++) for (int side = 0; side < 2; side++) {
            int i = side == 0 ? ma[k] : mb[k];
            Loads l = loads(i);
            if (l == null || mn[k] == 0 || where[i] < 0) continue;
            int w = k * REC, m = i * 9;
            if (pass == 0) {
                for (int p = 0; p < mn[k]; p++) {
                    if (!yielding || pressure.impulse(k,p) < 0) l.pressed += mf[w + IMPULSE + p] + 1e-6;
                    for (int d = 0; d < 3; d++) l.along[d] += mf[w + NORMAL + d] * (side == 0 ? -sub : sub) * normalImpulse(k,p);
                }
                continue;
            }
            double t = l.pressed > 0 ? 1 / l.pressed : 0, inv = 1 / invM[i];
            double[] f = new double[3];
            for (int d = 0; d < 3; d++) f[d] = ((vel[i * 8 + d] - l.start[d]) * inv - l.joints[d]) / dt - l.pushed[d] - l.along[d];
            f[1] -= gravity * gravityScale[i] * inv;
            f = back(m, f[0], f[1], f[2]);
            float to = side == 0 ? -sub : sub;
            double[] g = back(m, mf[w + NORMAL] * to, mf[w + NORMAL + 1] * to, mf[w + NORMAL + 2] * to);
            for (int p = 0; p < mn[k]; p++) {
                double s = yielding && pressure.impulse(k,p) >= 0 ? 0 : (mf[w + IMPULSE + p] + 1e-6) * t, x = mf[w + LOCAL + p * 3], y = mf[w + LOCAL + p * 3 + 1], z = mf[w + LOCAL + p * 3 + 2];
                if (side == 1) {   // 点记的是 A 的坐标
                    float[] r = new float[3];
                    rotate(q, ma[k] * 4, new float[]{(float) x, (float) y, (float) z}, r);
                    double[] c = back(m, r[0] + pos[ma[k] * 3] - pos[i * 3], r[1] + pos[ma[k] * 3 + 1] - pos[i * 3 + 1], r[2] + pos[ma[k] * 3 + 2] - pos[i * 3 + 2]);
                    x = c[0];
                    y = c[1];
                    z = c[2];
                }
                double own = normalImpulse(k,p);
                l.add(x, y, z, (f[0] * s + g[0] * own) * l.share, (f[1] * s + g[1] * own) * l.share, (f[2] * s + g[2] * own) * l.share, 0, 0, 0);
            }
        }
    }

    private void joints(Crew crew, Joint[] g, java.util.function.Consumer<Joint> f) {
        boolean serial = g.length > 0 && g[0].color == 63;
        int per = serial ? g.length : 8;
        crew.run((g.length + per - 1) / Math.max(1, per), c -> {
            for (int k = c * per; k < Math.min(g.length, c * per + per); k++) if (live(g[k])) f.accept(g[k]);
        });
    }

    /** 一种颜色接一种颜色地做；同色的块互不相干，几个线程分。 */
    private void pass(Crew crew, java.util.function.IntConsumer f) {
        for (int c = 0; c < COLORS; c++) {
            int from = colorStart[c], n = colorStart[c + 1] - from;
            if (n == 0) break;
            int per = 8;
            crew.run((n + per - 1) / per, t -> {
                for (int b = from + t * per; b < Math.min(from + n, from + t * per + per); b++) f.accept(b);
            });
        }
        for (int b = colorStart[COLORS]; b < blockCount; b++) f.accept(b);
    }

    private static float cap(float v, float m) {
        return v > m ? m : v < -m ? -m : v;   // 非数原样留着，好查
    }

    private void push(int i, float h) {
        groundShift[i] = Math.min(0.15F, 18F * h);
        groundTurn[i] = Math.min(0.025F, 3F * h);
        int o = i * 8, k = i * 6;
        for (int d = 0; d < 3; d++) {
            vel[o + d] = cap(vel[o + d], MAX_SPEED);
            vel[o + 3 + d] = cap(vel[o + 3 + d], MAX_SPIN);
        }
        float m = invM[i];
        vel[o] += h * m * force[k];
        vel[o + 1] += h * (m * force[k + 1] + (float) gravity * gravityScale[i]);
        vel[o + 2] += h * m * force[k + 2];
        if (yielding && terrain.hasMedia && m>0 && !ghost[i] && group[i]!=LIVING && (ignore[i]&TERRAIN)==0)
            pressure.interior(this,i,h);
        float x = force[k + 3], y = force[k + 4], z = force[k + 5];
        if (x != 0 || y != 0 || z != 0) {
            vel[o + 3] += h * (invI[k] * x + invI[k + 3] * y + invI[k + 4] * z);
            vel[o + 4] += h * (invI[k + 3] * x + invI[k + 1] * y + invI[k + 5] * z);
            vel[o + 5] += h * (invI[k + 4] * x + invI[k + 5] * y + invI[k + 2] * z);
        }
        if (spins[i]) {
            // Refine only the local Euler equation when angular travel is high.
            // Constraint impulses and wheel forces retain the same physical time step.
            float xw = vel[o + 3], yw = vel[o + 4], zw = vel[o + 5];
            float angle2 = (xw*xw + yw*yw + zw*zw) * h*h;
            int parts = angle2 <= 0.0225F ? 1 : angle2 <= 0.09F ? 2 : 4;
            for (int n = 0; n < parts; n++) gyro(i, h / parts);
        }
    }

    /** 陀螺力矩：在物体坐标里隐式解一步牛顿，长条物体乱翻时不会凭空加能量。 */
    private void gyro(int i, float h) {
        int o = i * 8, k = i * 6;
        float wx = vel[o + 3], wy = vel[o + 4], wz = vel[o + 5];
        if (wx * wx + wy * wy + wz * wz < 1e-4F) return;
        float qx = -q[i * 4], qy = -q[i * 4 + 1], qz = -q[i * 4 + 2], qw = q[i * 4 + 3];
        float tx = 2 * (qy * wz - qz * wy), ty = 2 * (qz * wx - qx * wz), tz = 2 * (qx * wy - qy * wx);
        float x = wx + qw * tx + qy * tz - qz * ty, y = wy + qw * ty + qz * tx - qx * tz, z = wz + qw * tz + qx * ty - qy * tx;
        float a = inertia[k], b = inertia[k + 1], c = inertia[k + 2], d = inertia[k + 3], e = inertia[k + 4], f = inertia[k + 5];
        float lx = a * x + d * y + e * z, ly = d * x + b * y + f * z, lz = e * x + f * y + c * z;
        float fx = h * (y * lz - z * ly), fy = h * (z * lx - x * lz), fz = h * (x * ly - y * lx);
        // J = I + h * (skew(w) I - skew(I w))
        float j0 = a + h * (y * e - z * d), j1 = d + h * (y * f - z * b + lz), j2 = e + h * (y * c - z * f - ly);
        float j3 = d + h * (z * a - x * e - lz), j4 = b + h * (z * d - x * f), j5 = f + h * (z * e - x * c + lx);
        float j6 = e + h * (x * d - y * a + ly), j7 = f + h * (x * b - y * d - lx), j8 = c + h * (x * f - y * e);
        float c0 = j4 * j8 - j5 * j7, c1 = j5 * j6 - j3 * j8, c2 = j3 * j7 - j4 * j6, det = j0 * c0 + j1 * c1 + j2 * c2;
        if (Math.abs(det) < 1e-20F) return;
        det = 1 / det;
        x -= det * (c0 * fx + (j2 * j7 - j1 * j8) * fy + (j1 * j5 - j2 * j4) * fz);
        y -= det * (c1 * fx + (j0 * j8 - j2 * j6) * fy + (j2 * j3 - j0 * j5) * fz);
        z -= det * (c2 * fx + (j1 * j6 - j0 * j7) * fy + (j0 * j4 - j1 * j3) * fz);
        qx = -qx; qy = -qy; qz = -qz;
        tx = 2 * (qy * z - qz * y); ty = 2 * (qz * x - qx * z); tz = 2 * (qx * y - qy * x);
        vel[o + 3] = x + qw * tx + qy * tz - qz * ty;
        vel[o + 4] = y + qw * ty + qz * tx - qx * tz;
        vel[o + 5] = z + qw * tz + qx * ty - qy * tx;
    }

    private void move(int i, float h) {
        int o = i * 8, k = i * 4;
        float a = vel[o + 3] * h, b = vel[o + 4] * h, c = vel[o + 5] * h;
        dlt[o] += vel[o] * h; dlt[o + 1] += vel[o + 1] * h; dlt[o + 2] += vel[o + 2] * h;
        dlt[o + 3] += a; dlt[o + 4] += b; dlt[o + 5] += c;
        // A normalized first-order quaternion under-rotates at high RPM.
        // Use the same exponential map as CCD for large increments.
        if (a*a + b*b + c*c > 0.0025F) turn(i, a, b, c, q, k);
        else {
            a *= 0.5F; b *= 0.5F; c *= 0.5F;
            float x = q[k], y = q[k + 1], z = q[k + 2], w = q[k + 3];
            q[k] = x + a*w + b*z - c*y;
            q[k+1] = y + b*w + c*x - a*z;
            q[k+2] = z + c*w + a*y - b*x;
            q[k+3] = w - a*x - b*y - c*z;
        }
        float l = 1 / (float)Math.sqrt(q[k]*q[k]+q[k+1]*q[k+1]+q[k+2]*q[k+2]+q[k+3]*q[k+3]);
        q[k] *= l; q[k+1] *= l; q[k+2] *= l; q[k+3] *= l;
        // 甩得快的链节一步能转十几度，惯量不跟着转铰链就会歪
        if (jointed[i] && spins[i]) pose(i);
    }

    // ==================== 收尾 ====================

    private float[] stop = new float[0];

    private void finish(float dt, Crew crew) {
        final int W = Kernel.W;
        boolean bouncy = false;
        for (int k = 0; k < manifolds; k++) bouncy |= mf[k * REC + REST] > 0;
        if (bouncy) for (int k = 0; k < manifolds; k++) if (mf[k * REC + REST] > 0) bounce(k);
        crew.run((blockCount + 15) / 16, t -> {
            for (int b = t * 16; b < Math.min(blockCount, t * 16 + 16); b++) for (int l = 0; l < W; l++) {
                int k = blockManifold[b * 8 + l], o = b * Kernel.SIZE + l;
                if (k < 0) continue;
                int w = k * REC;
                for (int p = 0; p < 4; p++) mf[w + IMPULSE + p] = blocks[o + (Kernel.P + p * Kernel.PS + Kernel.JN) * W];
                float j1 = blocks[o + (Kernel.F + Kernel.JT) * W], j2 = blocks[o + (Kernel.F + Kernel.FS + Kernel.JT) * W];
                for (int d = 0; d < 3; d++) mf[w + TANGENT + d] = j1 * blocks[o + (3 + d) * W] + j2 * blocks[o + (6 + d) * W];
                mf[w + TWIST] = blocks[o + Kernel.JW * W];
            }
        });
        for (int k = 0; k < manifolds; k++) if (roll(ma[k]) > 0 || roll(mb[k]) > 0) brake(k);
        // 走得太快的：从起点扫到终点，撞上就停在撞上的地方，下一步再弹开
        if (stop.length < size) stop = new float[shape.length];
        int fastCount = fastBodies();
        if (fastCount > 0) {
            indexSweeps(fastCount);
            // Scratch belongs to a task, not a body. Bound the retained memory after explosions.
            var ops=NATIVE_CCD ? activeDynamics() : null;
            int stride = Math.max(ops!=null && fastCount>=32 ? 16 : 1,(fastCount + 63) / 64);
            int tasks = (fastCount + stride - 1) / stride;
            if (outs.length < tasks) {
                int old = outs.length;
                outs = Arrays.copyOf(outs, tasks);
                for (int i = old; i < tasks; i++) outs[i] = new Out();
            }
            crew.run(tasks, k -> {
                int end = Math.min(fastCount, (k+1)*stride);
                Out o=outs[k];
                o.c.geometry=nativeRejected ? null : OptionalContacts.GEOMETRY;
                int start=k*stride, count=end-start;
                boolean batch=false;
                if (ops!=null && count>=8 && count<=128) {
                    if (o.sweepA==null || o.sweepA.length<count*48+1) {
                        o.sweepA=new int[count*48+1];
                        o.sweepB=new int[count*48+1];
                    }
                    batch=broad.swept(ops[2],box,envelopes,start,count,o.sweepA)
                            && crossings.swept(ops[2],envelopes,envelopes,start,count,o.sweepB);
                    if (batch) o.sweepQueries+=count;
                }
                for (int j=start;j<end;j++) stop[fast[j]]=sweep(j,o,dt,fastCount,batch ? j-start : -1);
            });
            for (int index = 0; index < fastCount; index++) {
                int i = fast[index];
                if (stop[i] >= 1) continue;
                swept++;
                float f = stop[i], back = f - 1;
                int o = i * 8;
                // 旋转退回去：绕总转角反着转
                turn(i, dlt[o + 3] * back, dlt[o + 4] * back, dlt[o + 5] * back, q, i * 4);
                for (int d = 0; d < 3; d++) dlt[o + d] *= f;
            }
        }
        for (int k = 0; k < awakeCount; k++) {
            int i = awake[k], o = i * 8;
            for (int d = 0; d < 3; d++) pos[i * 3 + d] += dlt[o + d];
            Arrays.fill(dlt, o, o + 8, 0);
            Arrays.fill(force, i * 6, i * 6 + 6, 0);
        }
        for (Wheel w : rolling) w.finish();
        List<Joint> gone = null;
        for (Joint h : joints) {
            if (!live(h)) continue;
            h.finish();
            if (h.broken) (gone == null ? gone = new ArrayList<>() : gone).add(h);
        }
        if (gone != null) for (Joint h : gone) remove(h);
        sleep(dt);
    }

    private float roll(int i) {
        return i == 0 ? 0 : shape[i].roll;
    }

    /** 圆的东西滚起来有一点阻力，不然平地上永远停不下来。力矩和压力成正比，最多让它俩转得一样快。 */
    private void brake(int k) {
        int a = ma[k], b = mb[k], va = a * 8 + 3, vb = b * 8 + 3, w = k * REC;
        float x = vel[va] - vel[vb], y = vel[va + 1] - vel[vb + 1], z = vel[va + 2] - vel[vb + 2], s = (float) Math.sqrt(x * x + y * y + z * z);
        if (s < 1e-5F) return;
        x /= s; y /= s; z /= s;
        float j = (mf[w + IMPULSE] + mf[w + IMPULSE + 1] + mf[w + IMPULSE + 2] + mf[w + IMPULSE + 3]) * passes * ROLLING * Math.max(roll(a), roll(b)) * (1 + mf[w + FRICTION]);
        float weight = Joint.quad(invI, a * 6, b * 6, x, y, z, x, y, z);
        if (!(j > 0 && weight > 0)) return;
        j = Math.min(j, s / weight);
        for (int side = 0; side < 2; side++) {
            int i = (side == 0 ? a : b) * 6, v = side == 0 ? va : vb;
            float m = side == 0 ? -j : j;
            vel[v] += m * (invI[i] * x + invI[i + 3] * y + invI[i + 4] * z);
            vel[v + 1] += m * (invI[i + 3] * x + invI[i + 1] * y + invI[i + 5] * z);
            vel[v + 2] += m * (invI[i + 4] * x + invI[i + 5] * y + invI[i + 2] * z);
        }
    }

    private void bounce(int k) {
        int a = ma[k], b = mb[k], w = k * REC, va = a * 8, vb = b * 8, ia = a * 6, ib = b * 6;
        int c = color[k], o = c == COLORS ? (colorStart[c] + lane[k]) * Kernel.SIZE : (colorStart[c] + lane[k] / 8) * Kernel.SIZE + lane[k] % 8;
        float nx = mf[w], ny = mf[w + 1], nz = mf[w + 2];
        for (int p = 0; p < mn[k]; p++) {
            float before = approach[k * 4 + p];
            if (before > -BOUNCE) continue;
            int t = o + (Kernel.P + p * Kernel.PS) * Kernel.W, W = Kernel.W;
            float vn = (vel[vb] - vel[va]) * nx + (vel[vb + 1] - vel[va + 1]) * ny + (vel[vb + 2] - vel[va + 2]) * nz
                    + vel[vb + 3] * blocks[t + 3 * W] + vel[vb + 4] * blocks[t + 4 * W] + vel[vb + 5] * blocks[t + 5 * W]
                    - vel[va + 3] * blocks[t] - vel[va + 4] * blocks[t + W] - vel[va + 5] * blocks[t + 2 * W];
            if (blocks[t + Kernel.JN * W] >= blocks[t + Kernel.LIMIT * W]
                    || yielding && pressure.embedded(k,p)) continue;
            if (vn < before * 0.5F) continue;   // 这一步没真撞上
            float j = Math.max(0, -blocks[t + Kernel.EM * W] * (vn + mf[w + REST] * before));
            vel[va] -= j * invM[a] * nx; vel[va + 1] -= j * invM[a] * ny; vel[va + 2] -= j * invM[a] * nz;
            for (int d = 0; d < 3; d++) vel[va + 3 + d] -= j * blocks[t + (6 + d) * W];
            if (b == 0) continue;
            vel[vb] += j * invM[b] * nx; vel[vb + 1] += j * invM[b] * ny; vel[vb + 2] += j * invM[b] * nz;
            for (int d = 0; d < 3; d++) vel[vb + 3 + d] += j * blocks[t + (9 + d) * W];
        }
    }

    private float[] approach = new float[0];

    /** 求解前调：有弹性的接触先记下撞之前的速度。 */
    private void remember() {
        boolean any = false;
        for (int k = 0; k < manifolds && !any; k++) any = mf[k * REC + REST] > 0;
        if (!any) return;
        if (approach.length < manifolds * 4) approach = new float[ma.length * 4];
        for (int k = 0; k < manifolds; k++) {
            int w = k * REC, va = ma[k] * 8, vb = mb[k] * 8;
            if (mf[w + REST] <= 0) continue;
            for (int p = 0; p < mn[k]; p++) {
                int v = w + POINT + p * 4;
                float ax = mf[v], ay = mf[v + 1], az = mf[v + 2];
                float bx = ax + (float) (pos[ma[k] * 3] - pos[mb[k] * 3]), by = ay + (float) (pos[ma[k] * 3 + 1] - pos[mb[k] * 3 + 1]), bz = az + (float) (pos[ma[k] * 3 + 2] - pos[mb[k] * 3 + 2]);
                float x = vel[vb] + vel[vb + 4] * bz - vel[vb + 5] * by - vel[va] - vel[va + 4] * az + vel[va + 5] * ay;
                float y = vel[vb + 1] + vel[vb + 5] * bx - vel[vb + 3] * bz - vel[va + 1] - vel[va + 5] * ax + vel[va + 3] * az;
                float z = vel[vb + 2] + vel[vb + 3] * by - vel[vb + 4] * bx - vel[va + 2] - vel[va + 3] * ay + vel[va + 4] * ax;
                approach[k * 4 + p] = x * mf[w] + y * mf[w + 1] + z * mf[w + 2];
            }
        }
    }

    // ==================== 高速扫掠 ====================

    private float travel(int i) {
        int o = i * 8;
        return (float) Math.sqrt(dlt[o] * dlt[o] + dlt[o + 1] * dlt[o + 1] + dlt[o + 2] * dlt[o + 2]);
    }

    private int[] fast = new int[0];

    // Upper bound on the distance travelled by an extremity during this step.
    private float arc(int i) {
        if (i == 0) return 0;
        int v = i * 8;
        float x = dlt[v+3], y = dlt[v+4], z = dlt[v+5];
        return shape[i].radius * (float)Math.sqrt(x*x+y*y+z*z);
    }

    private int fastBodies() {
        if (fast.length < awakeCount) fast = new int[Integer.highestOneBit(awakeCount) * 2];
        int n = 0;
        for (int k = 0; k < awakeCount; k++) {
            int i = awake[k];
            if (!ghost[i] && travel(i) + arc(i) > shape[i].sweepThin * 0.5F) fast[n++] = i;
        }
        return n;
    }

    /** 绕世界轴的小转角乘到四元数上（{@code out} 可以是 q 自己）。 */
    private void turn(int i, float x, float y, float z, float[] out, int o) {
        float a = (float) Math.sqrt(x * x + y * y + z * z), s = a < 1e-6F ? 0.5F : (float) Math.sin(a * 0.5F) / a, w = (float) Math.cos(a * 0.5F);
        x *= s; y *= s; z *= s;
        int k = i * 4;
        float qx = q[k], qy = q[k + 1], qz = q[k + 2], qw = q[k + 3];
        out[o] = w * qx + x * qw + y * qz - z * qy;
        out[o + 1] = w * qy - x * qz + y * qw + z * qx;
        out[o + 2] = w * qz + x * qy - y * qx + z * qw;
        out[o + 3] = w * qw - x * qx - y * qy - z * qz;
    }

    /** 物体走到这一步的 {@code f} 处时的姿态。 */
    private void at(int i, float f, double[] p, float[] r, float[] tmp) {
        int o = i * 8;
        for (int d = 0; d < 3; d++) p[d] = pos[i * 3 + d] + dlt[o + d] * (double) f;
        turn(i, dlt[o + 3] * (f - 1), dlt[o + 4] * (f - 1), dlt[o + 5] * (f - 1), tmp, 0);
        matrix(tmp[0], tmp[1], tmp[2], tmp[3], r, 0);
    }

    /** 返回能走到的比例，1 = 一路没撞。 */
    private final Broad crossings = new Broad();
    private double[] envelopes = new double[0];

    // The ordinary tree only pads each body's initial bounds by one thickness.
    // Two fast bodies can cross midway without either path reaching the other's start.
    private void indexSweeps(int count) {
        if (envelopes.length < count * 6) envelopes = new double[fast.length * 6];
        for (int k = 0; k < count; k++) {
            int i = fast[k], b = i * 6, v = i * 8;
            double pad = Math.min(2 * shape[i].radius, arc(i));
            for (int d = 0; d < 3; d++) {
                envelopes[k*6+d] = box[b+d] + Math.min(0, dlt[v+d]) - pad;
                envelopes[k*6+3+d] = box[b+3+d] + Math.max(0, dlt[v+d]) + pad;
            }
        }
        if (count > 1) crossings.rebuild(count, envelopes);
    }

    private float sweep(int index, Out o, float dt, int count, int slot) {
        int i = fast[index];
        Shape s = shape[i];
        double[] lo = o.lo, hi = o.hi;
        System.arraycopy(envelopes, index*6, lo, 0, 3);
        System.arraycopy(envelopes, index*6+3, hi, 0, 3);
        float yieldForce = yielding && invM[i] > 0 && dt > 0 ? 0.25F * travel(i) / (invM[i] * dt * dt) : 0;
        float best = (ignore[i] & TERRAIN) != 0 || open(lo, hi) ? 1 : sweep(i, 0, s, null, o, 1, yieldForce);
        int n = slot<0 ? broad.query(box, lo[0], lo[1], lo[2], hi[0], hi[1], hi[2], o.found) : o.sweepA[slot+1];
        for (int h = slot<0 ? 0 : o.sweepA[slot]; h < n; h++) {
            int j = slot<0 ? o.found[0][h] : o.sweepA[h];
            if (j == i || skips(i, j)) continue;
            if (yieldForce > 0 && yieldingParts.get(j) && canYieldPart(j, yieldForce)) continue;
            best = sweepPair(i, j, o, best);
        }
        if (count > 1 && best > 0) {
            n = slot<0 ? crossings.query(envelopes, lo[0], lo[1], lo[2], hi[0], hi[1], hi[2], o.found) : o.sweepB[slot+1];
            for (int h = slot<0 ? 0 : o.sweepB[slot]; h < n; h++) {
                int j = fast[slot<0 ? o.found[0][h] : o.sweepB[h]], b = j*6;
                if (j == i || skips(i, j)) continue;
                // Already examined by the ordinary query.
                if (box[b] <= hi[0] && box[b+3] >= lo[0] && box[b+1] <= hi[1] && box[b+4] >= lo[1]
                        && box[b+2] <= hi[2] && box[b+5] >= lo[2]) continue;
                best = sweepPair(i, j, o, best);
            }
        }
        return best;
    }

    private float sweepPair(int i, int j, Out o, float best) {
        Shape s = shape[i], t = shape[j];
        boolean flip = s.parts.length > 0 && (t.parts.length == 0 || t.n < s.n);
        return Math.min(best, flip ? sweep(j, i, t, s, o, best, 0) : sweep(i, j, s, t, o, best, 0));
    }

    private boolean canYieldPart(int part, float yieldForce) {
        int x = (int) Math.floor(pos[part * 3]), y = (int) Math.floor(pos[part * 3 + 1]), z = (int) Math.floor(pos[part * 3 + 2]);
        Grid.Section sec = terrain.loaded(x, y, z);
        if (sec == null) return false;
        Grid.Bearing mat = sec.bearings[(y & 15) << 8 | (z & 15) << 4 | x & 15];
        return mat != null && mat.force() < yieldForce;
    }

    /** 这一片里一格方块都没有：在天上飞的不用细扫。太大的不看，当作有。 */
    private boolean open(double[] lo, double[] hi) {
        int x0 = (int) Math.floor(lo[0] - 0.01), y0 = (int) Math.floor(lo[1] - 0.01), z0 = (int) Math.floor(lo[2] - 0.01);
        int x1 = (int) Math.floor(hi[0] + 0.01), y1 = (int) Math.floor(hi[1] + 0.01), z1 = (int) Math.floor(hi[2] + 0.01);
        if ((x1 - x0 + 1L) * (y1 - y0 + 1L) * (z1 - z0 + 1L) > 1000) return false;
        for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++)
            for (int x = x0; x <= x1; x += 64)
                if (terrain.row(x, Math.min(64, x1-x+1), y, z) != 0) return false;
        return true;
    }

    private float sweep(int a, int b, Shape s, Shape t, Out o, float end, float yieldForce) {
        int va = a * 8, vb = b * 8;
        float x = dlt[va] - dlt[vb], y = dlt[va + 1] - dlt[vb + 1], z = dlt[va + 2] - dlt[vb + 2];
        float thin = Math.min(s.sweepThin, t == null ? 0.5F : t.sweepThin), far = (float) Math.sqrt(x * x + y * y + z * z) + arc(a) + arc(b);
        float begin = 0;
        // Intersect relative center motion with the enclosing spheres before sampling
        // thin shapes. Rotation cannot take a point outside its shape radius.
        if (b != 0 && far * end > 4 * thin) {
            double dx = pos[a*3] - pos[b*3], dy = pos[a*3+1] - pos[b*3+1], dz = pos[a*3+2] - pos[b*3+2];
            double r = (double)s.radius + t.radius + 0.001;
            double c = dx*dx + dy*dy + dz*dz - r*r;
            double dot = dx*x + dy*y + dz*z;
            double vv = (double)x*x + (double)y*y + (double)z*z;
            if (c > 0 && dot >= 0) return 1;
            if (vv > 1e-12) {
                double disc = dot*dot - vv*c;
                if (disc < 0) return 1;
                double root = Math.sqrt(disc);
                begin = Math.max(0, (float)((-dot-root)/vv) - 1e-5F);
                end = Math.min(end, (float)((-dot+root)/vv) + 1e-5F);
                if (end <= begin) return 1;
            }
        }
        // Cheap cases keep the existing sample count. Spend the extra budget only after
        // the broad phase and relative sphere interval have failed to exclude a thin pair.
        int cap=thin<.025F ? 1024 : 256;
        int n=Math.min(cap,(int)Math.ceil(far*(end-begin)/thin));
        if (n < 1) return 1;
        // A fixed centimetre of allowed overlap can completely swallow a millimetre-scale plate.
        float limit = -Math.min(.25F*thin,Math.max(0.01F,0.1F*thin));
        // 开头已经陷着的（上一步扫掠停在表面上、转得太快退不回原来的朝向）不许再往里走
        limit = Math.min(limit, depth(a, b, s, t, o, 0, yieldForce) - 0.1F * thin);
        for (int k = 1; k <= n; k++) {
            float f = begin + (end-begin) * k / n;
            if (depth(a, b, s, t, o, f, yieldForce) >= limit) continue;
            float lo = begin + (end-begin) * (k - 1) / n, hi = f;
            for (int c = 0; c < 8; c++) {
                float m = (lo + hi) * 0.5F;
                if (depth(a, b, s, t, o, m, yieldForce) < limit) hi = m;
                else lo = m;
            }
            return lo;
        }
        return 1;
    }

    private float depth(int a, int b, Shape s, Shape t, Out o, float f, float yieldForce) {
        float[] tmp = o.m;
        at(a, f, o.at, o.ra, tmp);
        at(b, f, o.bt, o.rb, tmp);
        o.c.begin();
        o.c.skipYieldForce = b == 0 ? yieldForce : 0;
        o.c.cut(pairCut(a,b), pairCut(b,a), o.at);
        shapes(terrain, o, s, o.at, o.ra, t, o.bt, o.rb, 0);
        return o.c.deepest;
    }
}
