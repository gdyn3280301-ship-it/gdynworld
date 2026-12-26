package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.physics.solver.Loads;
import com.gaodynasty.gdynworld.internal.physics.solver.Stress;
import com.gaodynasty.gdynworld.internal.physics.solver.World;
import com.gaodynasty.gdynworld.internal.physics.space.Bender;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一个物体身上的方块受力有多吃紧。力在求解时记下来，骨架和结果在后台算，主线程下一刻来看断没断。
 * 过载不会马上断：超出的那部分每刻记成最吃紧那几格的损伤（{@link com.gaodynasty.gdynworld.api.physics.Damages}），坏透了才断，两倍当场断。
 * 坏了的不会自己好，所以反复压也会断。
 */
final class Strain {
    final Loads loads = new Loads();
    private Map<Piece, Frame> frames = new IdentityHashMap<>();
    private boolean over;
    /** 画面还没跟到位。 */
    private boolean moving;
    private int round;
    /** 睡着了就不记了，结果还是睡着前的。 */
    boolean watching;
    /** 用掉了几成强度，和最吃紧的地方（物体自己的坐标）。 */
    record Peak(double use, @Nullable Vec3 worst) {}
    private static final Peak EMPTY = new Peak(0, null);
    volatile Peak peak = EMPTY;

    void clearPeak() { peak = EMPTY; }
    /** 断在哪一片、掉下来哪些格子，主线程取走。 */
    @Nullable Break broken;

    /** 每一片弯成什么样，主线程取走。 */
    final Map<Piece, Bent> bends = new IdentityHashMap<>();

    /** 零件的连接。 */
    final Rig rig = new Rig();

    record Bent(Stress.Bend bend, @Nullable Bender shape, float[] dents) {}

    /** 过载压坏的格子，主线程取走。 */
    @Nullable Wound wound;

    record Wound(Piece piece, int version, long[] cells, double much) {}

    record Break(Piece piece, int version, List<BlockPos> cells, Vec3 at) {}

    /** 替脚本记的：位置和力，物体自己的坐标。 */
    double @Nullable [] seen;
    boolean probing;
    /** 只是替脚本记，不算断不断。 */
    boolean only;

    private record Frame(int version, Object model, Stress stress, int[] at, Object[] worn) {}
    /** 主线程抄的：烧软了几成、胀了多少，没热着是 null。 */
    private final Map<Piece, float[][]> heat = new IdentityHashMap<>();
    private boolean brittle;
    private final Map<Piece, it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap> worn = new IdentityHashMap<>();

    // 这一刻开头从主线程抄的
    private List<Piece> pieces;
    private List<Colliders.Box> model;
    private Vec3 center;
    private double mass, strength;
    /** 被打了一下（{@code knock}），求解器里看不出来。 */
    boolean struck;

    void take(BuiltinBody b, int steps) {
        rig.take(b);
        struck = false;
        probing = b.probing > 0;
        seen = null;
        pieces = List.copyOf(b.pieces());
        worn.clear();
        heat.clear();
        for (Piece p : pieces) {
            worn.put(p, p.wear.copy());
            Frame f = frames.get(p);
            if (f != null && f.version == p.shape.version && com.gaodynasty.gdynworld.internal.physics.heat.HeatStore.any(p.level())) heat.put(p, heat(p, f.at));
        }
        brittle = com.gaodynasty.gdynworld.api.physics.PhysicsRule.TENSION.on();
        model = b.shape().boxes();
        center = new Vec3(b.cx, b.cy, b.cz);
        mass = b.mass();
        strength = b.strength();
        loads.clear();
        loads.share = 1F / steps;
    }

    private static float @Nullable [][] heat(Piece p, int[] at) {
        float[][] out = null;
        int n = at.length / 3;
        for (int i = 0; i < n; i++) {
            BlockPos c = new BlockPos(at[i * 3], at[i * 3 + 1], at[i * 3 + 2]), pos = p.at(c);
            var s = p.get(c);
            float swell = com.gaodynasty.gdynworld.internal.physics.heat.HeatStore.swell(p.level(), pos, s), left = com.gaodynasty.gdynworld.internal.physics.heat.HeatStore.strength(p.level(), pos, s);
            if (swell == 0 && left == 1) continue;
            if (out == null) java.util.Arrays.fill((out = new float[2][n])[0], 1);
            out[0][i] = left;
            out[1][i] = swell;
        }
        return out;
    }

    /** 快断了，别让它睡着。 */
    boolean straining() {
        return over || moving;
    }

    private Frame frame(Piece p) {
        Frame f = frames.get(p);
        if (f == null || f.version != p.shape.version || f.model != model) {
            f = build(p, model);
            f.stress.dent(p.dents);
            frames.put(p, f);
        }
        var now = worn.get(p);
        float[][] hot = heat.get(p);
        f.stress.brittle(brittle);
        if (hot != null && hot[0].length != f.at.length / 3) hot = null;
        if (now != f.worn[0] && (f.worn[0] != null || !now.isEmpty()) || hot != null || f.worn[1] != null) {
            f.worn[1] = hot;
            float[] each = new float[f.at.length / 3];
            for (int i = 0; i < each.length; i++) each[i] = now.get(BlockPos.asLong(f.at[i * 3], f.at[i * 3 + 1], f.at[i * 3 + 2]));
            f.stress.wear(each, hot == null ? null : hot[0]);
            f.stress.swell(hot == null ? null : hot[1]);
        }
        f.worn[0] = now;
        return f;
    }

    /** 刚读出来的：没人推它也该是弯的。 */
    static void dented(Piece p, List<Colliders.Box> model, double strength) {
        if (p.dents.length == 0) return;
        Frame f = build(p, model);
        f.stress.dent(p.dents);
        var now = f.stress.bend(strength);
        if (now.ids().length > 0) p.bend(now, Bender.of(f.at, f.stress.field(now), now.most()));
    }

    private static Frame build(Piece p, List<Colliders.Box> model) {
        int[] at = p.shape.strongCells();
        return new Frame(p.shape.version, model, p.shape.frame(at, c -> !model.isEmpty() && p.onModel(c, model)), at, new Object[2]);
    }

    /** 后台：这一刻的步都走完以后。 */
    void solve(World w, int index) {
        frames.keySet().retainAll(pieces);
        bends.clear();
        if (w.asleep(index)) return;
        loads.peak();
        if (probing) {
            seen = gather();
        }
        if (only) return;
        boolean show = ++round % 3 == 0;   // 画面慢慢跟，不用每刻
        if (show) moving = false;
        double[] l = new double[9], sum = new double[3], turn = new double[3], spin = new double[3], bend = new double[3];
        for (int i = 0; i < loads.count(); i++) {
            loads.get(i, l);
            for (int d = 0; d < 3; d++) sum[d] += l[3 + d] / mass;
            turn[0] += l[1] * l[5] - l[2] * l[4] + l[6];
            turn[1] += l[2] * l[3] - l[0] * l[5] + l[7];
            turn[2] += l[0] * l[4] - l[1] * l[3] + l[8];
        }
        w.angular(index, turn, bend, spin);
        rig.solve(loads, sum, bend, spin, center, mass, strength, struck || loads.sudden);
        // 后台只改局部变量，整轮结束后发布，读者不会看到中途清空的最弱点。
        double use = rig.use;
        Vec3 worst = null;
        Frame at = null;
        Piece where = null;
        boolean alone = model.isEmpty() && pieces.size() == 1;   // 有模型的话，离得远的力是模型受的
        for (Piece p : pieces) {
            if (p.shape.strong.size() < 2) continue;
            Frame f = frame(p);
            var local = p.local();
            Quaterniond back = local.rotation().conjugate();
            Vec3 c = local.local(center);
            f.stress.begin();
            f.stress.scale = strength;
            for (int i = 0; i < loads.count(); i++) {
                loads.get(i, l);
                Vec3 q = local.local(center.add(l[0], l[1], l[2]));
                int cell = alone ? f.stress.nearest(q.x, q.y, q.z) : f.stress.near(q.x, q.y, q.z);
                if (cell < 0) {   // 落在空处的力（连接的中心悬在外面）归最近的那一块，不能丢
                    cell = f.stress.nearest(q.x, q.y, q.z);
                    if (cell < 0 || gap(f, cell, q) > gap(center.add(l[0], l[1], l[2]))) continue;
                }
                double[] g = turn(back, l[3], l[4], l[5]), t = turn(back, l[6], l[7], l[8]);
                f.stress.load(cell, q.x, q.y, q.z, g[0], g[1], g[2], t[0], t[1], t[2]);
            }
            f.stress.solve(new double[]{c.x, c.y, c.z}, turn(back, sum[0], sum[1], sum[2]), turn(back, bend[0], bend[1], bend[2]), turn(back, spin[0], spin[1], spin[2]));
            if (show) {
                var now = f.stress.bend(strength);
                moving |= f.stress.moving;
                bends.put(p, new Bent(now, now.ids().length == 0 ? null : Bender.of(f.at, f.stress.field(now), now.most()), f.stress.dents()));
            }
            if (f.stress.worst / strength <= use) continue;
            use = f.stress.worst / strength;
            double[] o = f.stress.where();
            worst = local.world(new Vec3(o[0], o[1], o[2]));
            at = f;
            where = p;
        }
        Peak previous = peak;
        if (previous.use() != use || !java.util.Objects.equals(previous.worst(), worst))
            peak = use == 0 && worst == null ? EMPTY : new Peak(use, worst);
        double blocks = at == null ? 0 : use;
        over = blocks > 1;
        if (!over) return;
        double more = (blocks - 1) / (1 + 2 * at.stress.give());   // 金属先瘪再断
        int[] near = at.stress.section();
        long[] hurt = new long[near.length];
        for (int i = 0; i < near.length; i++) hurt[i] = BlockPos.asLong(at.at[near[i] * 3], at.at[near[i] * 3 + 1], at.at[near[i] * 3 + 2]);
        wound = new Wound(where, at.version, java.util.Arrays.stream(hurt).distinct().toArray(), more);
        if (at.stress.worn() + more < 0.97) return;
        List<BlockPos> cells = new ArrayList<>();
        for (int i : at.stress.broken()) cells.add(new BlockPos(at.at[i * 3], at.at[i * 3 + 1], at.at[i * 3 + 2]));
        broken = new Break(where, at.version, cells, worst);
    }

    /** 离这一格多远。 */
    private static double gap(Frame f, int cell, Vec3 q) {
        return new net.minecraft.world.phys.AABB(new BlockPos(f.at[cell * 3], f.at[cell * 3 + 1], f.at[cell * 3 + 2])).distanceToSqr(q);
    }

    /** 离模型最近的盒子多远。 */
    private double gap(Vec3 at) {
        double best = Double.MAX_VALUE;
        for (var b : model) {
            Vec3 l = b.local().local(at), h = b.size().scale(0.5);
            double x = Math.max(0, Math.abs(l.x) - h.x), y = Math.max(0, Math.abs(l.y) - h.y), z = Math.max(0, Math.abs(l.z) - h.z);
            best = Math.min(best, x * x + y * y + z * z);
        }
        return best;
    }

    /** 一刻分好多小步，每步记一份；同一处（四分之一格以内）的合成一份，位置按力的大小取平均。 */
    private double[] gather() {
        var at = new java.util.HashMap<Long, double[]>();
        double[] one = new double[9];
        for (int i = 0; i < loads.count(); i++) {
            loads.get(i, one);
            long key = 0;
            for (int d = 0; d < 3; d++) key = key << 21 | Math.round(one[d] * 4) & 0x1FFFFF;
            double[] sum = at.computeIfAbsent(key, k -> new double[7]);
            double size = Math.sqrt(one[3] * one[3] + one[4] * one[4] + one[5] * one[5]) + 1e-9;
            for (int d = 0; d < 3; d++) {
                sum[d] += one[d] * size;
                sum[3 + d] += one[3 + d];
            }
            sum[6] += size;
        }
        double[] out = new double[at.size() * 6];
        int n = 0;
        for (double[] v : at.values()) {
            out[n++] = center.x + v[0] / v[6];
            out[n++] = center.y + v[1] / v[6];
            out[n++] = center.z + v[2] / v[6];
            for (int d = 3; d < 6; d++) out[n++] = v[d];
        }
        return out;
    }

    private static double[] turn(Quaterniond q, double x, double y, double z) {
        var v = q.transform(new Vector3d(x, y, z));
        return new double[]{v.x, v.y, v.z};
    }
}
