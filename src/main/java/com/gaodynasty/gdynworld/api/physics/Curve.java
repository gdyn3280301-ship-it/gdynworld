package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * 空间里的一条曲线：给 {@link Joints#rail} 当轨道，也能自己拿来摆东西、画东西。不会变，要改就再造一条。
 * 曲线上的位置用「从起点走了多少格」表示；每一点还有朝前和朝上两个方向。
 */
public final class Curve {
    /** 控制点：经过哪里、朝哪走、哪边是上。{@code way} 越长，曲线在这一点附近越直。 */
    public record Knot(Vec3 at, Vec3 way, Vec3 up) {}

    /** 采样间隔最多这么长。 */
    private static final double STEP = 0.2;
    private static final int MOST = 40000;

    private final List<Knot> knots;
    private final boolean loop;
    private final double length, step;
    /** 每个采样点：位置 3，朝向 4（X 朝前，Y 朝上）。 */
    private final double[] at;
    private final float[] turn;
    private final int n;
    /** 每个控制点在哪。 */
    private final double[] marks;

    private Curve(List<Knot> knots, boolean loop) {
        this.knots = List.copyOf(knots);
        this.loop = loop;
        List<Vec3> path = new ArrayList<>(), ups = new ArrayList<>();
        int spans = loop ? knots.size() : knots.size() - 1;
        int[] starts = new int[spans];
        for (int i = 0; i < spans; i++) {
            starts[i] = path.size();
            span(knots.get(i), knots.get((i + 1) % knots.size()), path, ups);
        }
        Knot last = knots.get(loop ? 0 : knots.size() - 1);
        path.add(last.at);
        ups.add(last.up.normalize());
        double[] far = new double[path.size()];
        for (int i = 1; i < far.length; i++) far[i] = far[i - 1] + path.get(i).distanceTo(path.get(i - 1));
        length = far[far.length - 1];
        marks = new double[spans + 1];
        for (int i = 0; i < spans; i++) marks[i] = far[starts[i]];
        marks[spans] = length;
        if (!(length > 0.1)) throw new IllegalArgumentException("Curve is too short");
        n = Math.max(2, (int) Math.ceil(length / STEP) + 1);
        if (n > MOST) throw new IllegalArgumentException("Curve is too long");
        step = length / (n - 1);
        at = new double[n * 3];
        turn = new float[n * 4];
        Vec3[] up = new Vec3[n];
        for (int i = 0, k = 1; i < n; i++) {
            double s = i * step;
            while (k < far.length - 1 && far[k] < s) k++;
            double t = Math.clamp((s - far[k - 1]) / Math.max(1e-9, far[k] - far[k - 1]), 0, 1);
            Vec3 p = path.get(k - 1).lerp(path.get(k), t);
            at[i * 3] = p.x;
            at[i * 3 + 1] = p.y;
            at[i * 3 + 2] = p.z;
            up[i] = ups.get(k - 1).lerp(ups.get(k), t);
        }
        for (int i = 0; i < n; i++) {
            int a = loop && i == 0 ? n - 2 : Math.max(0, i - 1), b = loop && i == n - 1 ? 1 : Math.min(n - 1, i + 1);
            Vec3 f = point(b).subtract(point(a)).normalize();
            Vec3 u = up[i].subtract(f.scale(up[i].dot(f))).normalize(), r = f.cross(u);
            var q = new Quaterniond().setFromNormalized(new Matrix3d(f.x, f.y, f.z, u.x, u.y, u.z, r.x, r.y, r.z));
            if (i > 0 && q.x * turn[i * 4 - 4] + q.y * turn[i * 4 - 3] + q.z * turn[i * 4 - 2] + q.w * turn[i * 4 - 1] < 0) q.set(-q.x, -q.y, -q.z, -q.w);
            turn[i * 4] = (float) q.x;
            turn[i * 4 + 1] = (float) q.y;
            turn[i * 4 + 2] = (float) q.z;
            turn[i * 4 + 3] = (float) q.w;
        }
    }

    /** 穿过这些点的光滑曲线，{@code loop} 是首尾相接。 */
    public static Curve through(List<Knot> knots, boolean loop) {
        if (knots.size() < 2) throw new IllegalArgumentException("A curve needs two knots");
        for (Knot k : knots) {
            double a = k.at.lengthSqr() + k.way.lengthSqr() + k.up.lengthSqr();
            if (!Double.isFinite(a) || k.way.lengthSqr() < 1e-9 || k.way.normalize().cross(k.up.normalize()).lengthSqr() < 1e-6) throw new IllegalArgumentException("Invalid curve knot");
        }
        return new Curve(knots, loop);
    }

    /** 直线。 */
    public static Curve line(Vec3 from, Vec3 to) {
        Vec3 d = to.subtract(from), up = Math.abs(d.normalize().y) > 0.95 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        return through(List.of(new Knot(from, d, up), new Knot(to, d, up)), false);
    }

    /** 两个控制点之间，不含终点。上方向跟着曲线走，最后和终点差的那点扭转均匀摊开。 */
    private static void span(Knot a, Knot b, List<Vec3> path, List<Vec3> ups) {
        int m = Math.clamp((int) (a.at.distanceTo(b.at) * 8) + 8, 8, 4000);
        Vec3[] p = new Vec3[m + 1], f = new Vec3[m + 1], u = new Vec3[m + 1];
        for (int i = 0; i <= m; i++) {
            double t = (double) i / m, t2 = t * t, t3 = t2 * t;
            p[i] = a.at.scale(2 * t3 - 3 * t2 + 1).add(a.way.scale(t3 - 2 * t2 + t)).add(b.at.scale(-2 * t3 + 3 * t2)).add(b.way.scale(t3 - t2));
            Vec3 d = a.at.scale(6 * t2 - 6 * t).add(a.way.scale(3 * t2 - 4 * t + 1)).add(b.at.scale(-6 * t2 + 6 * t)).add(b.way.scale(3 * t2 - 2 * t));
            f[i] = d.lengthSqr() < 1e-12 ? i == 0 ? a.way.normalize() : f[i - 1] : d.normalize();
        }
        u[0] = level(a.up, f[0]);
        for (int i = 1; i <= m; i++) {
            Vec3 axis = f[i - 1].cross(f[i]);
            double s = axis.length();
            u[i] = level(s < 1e-9 ? u[i - 1] : spin(u[i - 1], axis.scale(1 / s), Math.atan2(s, f[i - 1].dot(f[i]))), f[i]);
        }
        Vec3 want = level(b.up, f[m]);
        double twist = Math.atan2(u[m].cross(want).dot(f[m]), u[m].dot(want));
        for (int i = 0; i < m; i++) {
            double t = (double) i / m;
            path.add(p[i]);
            ups.add(spin(u[i], f[i], twist * t * t * (3 - 2 * t)));
        }
    }

    private static Vec3 level(Vec3 up, Vec3 f) {
        return up.subtract(f.scale(up.dot(f))).normalize();
    }

    private static Vec3 spin(Vec3 v, Vec3 axis, double angle) {
        var o = new Vector3d(v.x, v.y, v.z).rotateAxis(angle, axis.x, axis.y, axis.z);
        return new Vec3(o.x, o.y, o.z);
    }

    private Vec3 point(int i) {
        return new Vec3(at[i * 3], at[i * 3 + 1], at[i * 3 + 2]);
    }

    /** 第 {@code i} 个控制点在曲线的哪里。首尾相接的，最后再多一个，是绕回起点那里。 */
    public double mark(int i) {
        return marks[i];
    }

    public double length() {
        return length;
    }

    public boolean loop() {
        return loop;
    }

    public List<Knot> knots() {
        return knots;
    }

    /** 首尾相接的绕回来，不接的停在两头。 */
    public double wrap(double s) {
        return loop ? s - Math.floor(s / length) * length : Math.clamp(s, 0, length);
    }

    public Vec3 at(double s) {
        double x = wrap(s) / step;
        int i = Math.min(n - 2, (int) x);
        return point(i).lerp(point(i + 1), x - i);
    }

    /** 这一点的朝向：X 朝前，Y 朝上，Z 朝右。 */
    public Quaternionf turn(double s, Quaternionf out) {
        double x = wrap(s) / step;
        int i = Math.min(n - 2, (int) x), a = i * 4, b = a + 4;
        float t = (float) (x - i), o = 1 - t;
        return out.set(turn[a] * o + turn[b] * t, turn[a + 1] * o + turn[b + 1] * t, turn[a + 2] * o + turn[b + 2] * t, turn[a + 3] * o + turn[b + 3] * t).normalize();
    }

    private Vec3 axis(double s, float x, float y) {
        var v = turn(s, new Quaternionf()).transform(new org.joml.Vector3f(x, y, 0));
        return new Vec3(v.x, v.y, v.z);
    }

    public Vec3 way(double s) {
        return axis(s, 1, 0);
    }

    public Vec3 up(double s) {
        return axis(s, 0, 1);
    }

    /** 离这一点最近的地方。 */
    public double nearest(Vec3 p) {
        double best = Double.MAX_VALUE;
        int k = 0;
        for (int i = 0; i < n; i++) {
            double x = at[i * 3] - p.x, y = at[i * 3 + 1] - p.y, z = at[i * 3 + 2] - p.z, d = x * x + y * y + z * z;
            if (d >= best) continue;
            best = d;
            k = i;
        }
        return follow(p, k * step);
    }

    /** 已经知道大概在 {@code s} 附近，往前后挪一点找准。很快。 */
    public double follow(Vec3 p, double s) {
        for (int i = 0; i < 3; i++) s = wrap(s + Math.clamp(p.subtract(at(s)).dot(way(s)), -2, 2));
        return s;
    }

    /** 换到另一套坐标里：整条搬到 {@code p} 上。 */
    public Curve moved(Colliders.Pose p) {
        return new Curve(knots.stream().map(k -> new Knot(p.world(k.at), p.rotate(k.way), p.rotate(k.up))).toList(), loop);
    }

    public CompoundTag save() {
        var t = new CompoundTag();
        long[] l = new long[knots.size() * 9];
        int i = 0;
        for (Knot k : knots) for (Vec3 v : new Vec3[]{k.at, k.way, k.up}) {
            l[i++] = Double.doubleToRawLongBits(v.x);
            l[i++] = Double.doubleToRawLongBits(v.y);
            l[i++] = Double.doubleToRawLongBits(v.z);
        }
        t.putLongArray("knots", l);
        t.putBoolean("loop", loop);
        return t;
    }

    public static Curve load(CompoundTag t) {
        long[] l = t.getLongArray("knots");
        List<Knot> out = new ArrayList<>();
        for (int i = 0; i + 9 <= l.length; i += 9) out.add(new Knot(vec(l, i), vec(l, i + 3), vec(l, i + 6)));
        return through(out, t.getBoolean("loop"));
    }

    private static Vec3 vec(long[] l, int i) {
        return new Vec3(Double.longBitsToDouble(l[i]), Double.longBitsToDouble(l[i + 1]), Double.longBitsToDouble(l[i + 2]));
    }
}
