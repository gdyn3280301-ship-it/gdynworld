package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.internal.physics.solver.Stress;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 受力弯了的一片方块：每个格子角挪到哪。画面、站立、点击都用它；物体之间互相撞还是按直的算，所以有个上限（{@link Stress.Bend#most}）。
 * 角上取旁边几格的平均，格子里面按角插值，所以弯过去是一条顺的弧，不会裂开。
 */
public final class Bender {
    private final Long2IntOpenHashMap corners;
    private final float[] move;

    /** 弯得看不出来是 null。{@code at} 每格 x y z，{@code field} 每格的转角和平移（{@link Stress#field}）。 */
    public static Bender of(int[] at, double[] field, double most) {
        int n = at.length / 3;
        var index = new Long2IntOpenHashMap(n * 2);
        index.defaultReturnValue(-1);
        float[] sum = new float[n * 8 * 4];
        for (int i = 0; i < n; i++) for (int k = 0; k < 8; k++) {
            int x = at[i * 3] + (k & 1), y = at[i * 3 + 1] + (k >> 1 & 1), z = at[i * 3 + 2] + (k >> 2);
            long key = BlockPos.asLong(x, y, z);
            int c = index.get(key), o = i * 6;
            if (c < 0) index.put(key, c = index.size());
            sum[c * 4] += (float) (field[o + 1] * z - field[o + 2] * y + field[o + 3]);
            sum[c * 4 + 1] += (float) (field[o + 2] * x - field[o] * z + field[o + 4]);
            sum[c * 4 + 2] += (float) (field[o] * y - field[o + 1] * x + field[o + 5]);
            sum[c * 4 + 3]++;
        }
        float[] move = new float[index.size() * 3];
        double far = 0;
        for (int c = 0; c < index.size(); c++) {
            double l = 0;
            for (int d = 0; d < 3; d++) {
                float v = move[c * 3 + d] = sum[c * 4 + d] / sum[c * 4 + 3];
                l += v * v;
            }
            far = Math.max(far, l);
        }
        far = Math.sqrt(far);
        if (!(far > 0.004)) return null;
        float k = (float) (most / (most + far));
        for (int i = 0; i < move.length; i++) move[i] *= k;
        return new Bender(index, move);
    }

    private Bender(Long2IntOpenHashMap corners, float[] move) {
        this.corners = corners;
        this.move = move;
    }

    /** 从 {@code a} 过渡到 {@code b}，null 当成没弯。{@code t} 是 0 到 1。 */
    public static Bender mix(@org.jetbrains.annotations.Nullable Bender a, @org.jetbrains.annotations.Nullable Bender b, float t) {
        Bender keys = b == null ? a : b, other = b == null ? null : a;
        float mine = b == null ? 1 - t : t;
        float[] move = new float[keys.move.length];
        for (int i = 0; i < move.length; i++) move[i] = keys.move[i] * mine;
        if (other != null) for (var e : keys.corners.long2IntEntrySet()) {
            int j = other.corners.get(e.getLongKey()), i = e.getIntValue();
            if (j >= 0) for (int d = 0; d < 3; d++) move[i * 3 + d] += other.move[j * 3 + d] * (1 - t);
        }
        return new Bender(keys.corners, move);
    }

    /** 断下来的那一块接着原来的样子：同样的弯，格子坐标差 {@code o}。对不上是 null。 */
    public @org.jetbrains.annotations.Nullable Bender carry(int[] at, BlockPos o) {
        var index = new Long2IntOpenHashMap();
        index.defaultReturnValue(-1);
        var out = new it.unimi.dsi.fastutil.floats.FloatArrayList();
        for (int i = 0; i < at.length; i += 3) for (int k = 0; k < 8; k++) {
            int x = at[i] + (k & 1), y = at[i + 1] + (k >> 1 & 1), z = at[i + 2] + (k >> 2), j = corners.get(BlockPos.asLong(x + o.getX(), y + o.getY(), z + o.getZ()));
            if (j < 0) return null;
            if (index.putIfAbsent(BlockPos.asLong(x, y, z), index.size()) >= 0) continue;
            for (int d = 0; d < 3; d++) out.add(move[j * 3 + d]);
        }
        return index.isEmpty() ? null : new Bender(index, out.toFloatArray());
    }

    /** 这一点（这一片的坐标）挪多少，写进 out。 */
    public void at(double x, double y, double z, float[] out) {
        int bx = (int) Math.floor(x), by = (int) Math.floor(y), bz = (int) Math.floor(z);
        if (x == bx && y == by && z == bz) {   // 整格方块的顶点都正好在角上
            int i = corners.get(BlockPos.asLong(bx, by, bz));
            if (i >= 0) {
                System.arraycopy(move, i * 3, out, 0, 3);
                return;
            }
        }
        float u = (float) (x - bx), v = (float) (y - by), w = (float) (z - bz), all = 0, a = 0, b = 0, c = 0;
        for (int k = 0; k < 8; k++) {
            float s = ((k & 1) == 0 ? 1 - u : u) * ((k & 2) == 0 ? 1 - v : v) * ((k & 4) == 0 ? 1 - w : w) + 1e-5F;   // 火把头顶没有角，就跟脚下的走
            int i = corners.get(BlockPos.asLong(bx + (k & 1), by + (k >> 1 & 1), bz + (k >> 2)));
            if (i < 0) continue;
            all += s;
            a += move[i * 3] * s;
            b += move[i * 3 + 1] * s;
            c += move[i * 3 + 2] * s;
        }
        if (all == 0) all = 1;
        out[0] = a / all;
        out[1] = b / all;
        out[2] = c / all;
    }

    public Vec3 at(Vec3 p) {
        float[] o = new float[3];
        at(p.x, p.y, p.z, o);
        return new Vec3(o[0], o[1], o[2]);
    }

    /** 和另一份比，有没有哪个角差得超过 {@code by}。null 当成没弯。 */
    public static boolean apart(@org.jetbrains.annotations.Nullable Bender a, @org.jetbrains.annotations.Nullable Bender b, float by) {
        if (a == b) return false;
        if (a == null || b == null) {
            for (float v : (a == null ? b : a).move) if (Math.abs(v) > by) return true;
            return false;
        }
        for (var e : a.corners.long2IntEntrySet()) {
            int i = e.getIntValue() * 3, j = b.corners.get(e.getLongKey()) * 3;
            for (int d = 0; d < 3; d++) if (Math.abs(a.move[i + d] - (j < 0 ? 0 : b.move[j + d])) > by) return true;
        }
        return false;
    }

    /** 弯了以后的这一点原来在哪。 */
    public Vec3 back(Vec3 p) {
        Vec3 q = p;
        for (int i = 0; i < 6; i++) q = p.subtract(at(q));
        return q;
    }

    /** 一个盒子弯成几个小盒子：弯得不多就整个转一点，对不齐了才从中间切开。 */
    public void boxes(AABB box, java.util.function.BiConsumer<AABB, Colliders.Pose> out) {
        double[] low = {box.minX, box.minY, box.minZ}, high = {box.maxX, box.maxY, box.maxZ};
        int l = 0;
        for (int d = 1; d < 3; d++) if (high[d] - low[d] > high[l] - low[l]) l = d;
        int u = (l + 1) % 3, v = (l + 2) % 3, steps = Math.max(1, (int) Math.round(high[l] - low[l])), n = (steps + 1) * 4;
        double[] mid = {(low[0] + high[0]) / 2, (low[1] + high[1]) / 2, (low[2] + high[2]) / 2}, p = new double[3], at = new double[n * 3], go = new double[n * 3], t = new double[3];
        float[] o = new float[3];
        for (int i = 0; i < n; i++) {
            p[l] = low[l] + (high[l] - low[l]) * (i >> 2) / steps;
            p[u] = (i & 1) == 0 ? low[u] : high[u];
            p[v] = (i & 2) == 0 ? low[v] : high[v];
            at(p[0], p[1], p[2], o);
            for (int d = 0; d < 3; d++) {
                at[i * 3 + d] = p[d] - mid[d];
                go[i * 3 + d] = o[d];
                t[d] += o[d] / n;
            }
        }
        double[] r = new double[3];
        for (int a = 0; a < 3; a++) {
            int b = (a + 1) % 3, c = (a + 2) % 3;
            double turn = 0, all = 0;
            for (int i = 0; i < n; i++) {
                double x = at[i * 3 + b], y = at[i * 3 + c];
                turn += x * (go[i * 3 + c] - t[c]) - y * (go[i * 3 + b] - t[b]);
                all += x * x + y * y;
            }
            r[a] = all > 0 ? turn / all : 0;
        }
        double off = 0;
        for (int i = 0; i < n; i++) for (int a = 0; a < 3; a++) {
            int b = (a + 1) % 3, c = (a + 2) % 3;
            off = Math.max(off, Math.abs(go[i * 3 + a] - t[a] - r[b] * at[i * 3 + c] + r[c] * at[i * 3 + b]));
        }
        if (off > 0.02 && steps > 1) {
            double cut = low[l] + steps / 2;
            double[] a = high.clone(), b = low.clone();
            a[l] = b[l] = cut;
            boxes(new AABB(low[0], low[1], low[2], a[0], a[1], a[2]), out);
            boxes(new AABB(b[0], b[1], b[2], high[0], high[1], high[2]), out);
            return;
        }
        out.accept(box, new Colliders.Pose(new Vec3(mid[0] + t[0], mid[1] + t[1], mid[2] + t[2]), new org.joml.Quaterniond(r[0] / 2, r[1] / 2, r[2] / 2, 1).normalize()));
    }
}
