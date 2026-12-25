package com.gaodynasty.gdynworld.internal.portal;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;

import java.util.Arrays;
import java.util.function.UnaryOperator;

/**
 * 一扇门的样子，两端都用，做好了不改。门是平的，朝向随意；从正面走进去，从另一扇的正面出来。
 * 门自己的坐标：x 是站在正面看过去的右手边，y 朝上，z 是正面朝外。
 */
public final class Door {
    private static final float[] RECT = {-0.5F, -0.5F, 0.5F, -0.5F, 0.5F, 0.5F, -0.5F, 0.5F};

    private final int id, to;
    private final Vec3 at, side, up, normal;
    private final Quaterniondc turn;
    private final double width, height;
    /** 轮廓，x、y 交替，按宽高的比例算（-0.5 到 0.5），逆时针。 */
    private final float[] shape;
    /** 穿过去的活物跟着门的大小变。 */
    private final boolean resize;
    private int @Nullable [] triangles;

    /** @param shape null 是长方形 */
    public Door(int id, Vec3 at, Quaterniondc turn, double width, double height, float @Nullable [] shape, int to, boolean resize) {
        this.id = id;
        this.at = at;
        this.turn = new Quaterniond(turn).normalize();
        this.width = width;
        this.height = height;
        this.shape = shape == null ? RECT : shape;
        this.to = to;
        this.resize = resize;
        side = axis(1, 0, 0);
        up = axis(0, 1, 0);
        normal = axis(0, 0, 1);
    }

    private Vec3 axis(double x, double y, double z) {
        Vector3d v = turn.transform(new Vector3d(x, y, z));
        return new Vec3(v.x, v.y, v.z);
    }

    public int id() { return id; }
    /** 正中间。 */
    public Vec3 at() { return at; }
    public Quaterniondc turn() { return turn; }
    public double width() { return width; }
    public double height() { return height; }
    public float[] shape() { return shape; }
    public boolean rect() { return shape == RECT; }
    /** 通往哪一扇，0 是还没连上。 */
    public int to() { return to; }
    public boolean resize() { return resize; }
    /** 正面朝外的方向。 */
    public Vec3 normal() { return normal; }
    /** 站在正面看过去的右手边。 */
    public Vec3 side() { return side; }
    public Vec3 up() { return up; }

    public Door linked(int to, boolean resize) {
        return new Door(id, at, turn, width, height, shape, to, resize);
    }

    public Door placed(Vec3 at, Quaterniondc turn, double width, double height, float @Nullable [] shape) {
        return new Door(id, at, turn, width, height, shape, to, resize);
    }

    /** 直立的门，正面朝哪边和实体的朝向同一个算法。 */
    public static Quaterniond upright(float yaw) {
        return new Quaterniond().rotationY(-Math.toRadians(yaw));
    }

    /** 正面朝 normal，头顶尽量朝 up。 */
    public static Quaterniond facing(Vec3 normal, Vec3 up) {
        Vec3 z = normal.normalize(), x = up.cross(z);
        if (x.lengthSqr() < 1e-8) x = (Math.abs(z.y) > 0.9 ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0)).cross(z);
        x = x.normalize();
        Vec3 y = z.cross(x);
        return new Matrix3d(x.x, x.y, x.z, y.x, y.y, y.z, z.x, z.y, z.z).getNormalizedRotation(new Quaterniond());
    }

    /** 离门面多远，正面是正的。 */
    public double front(Vec3 p) {
        return p.subtract(at).dot(normal);
    }

    /** 门面上的一点，x、y 按宽高的比例。 */
    public Vec3 point(double x, double y) {
        return at.add(side.scale(x * width)).add(up.scale(y * height));
    }

    /** 轮廓上的点，往后退 {@code back} 格。 */
    public Vec3[] outline(double back) {
        var out = new Vec3[shape.length / 2];
        Vec3 b = normal.scale(-back);
        for (int i = 0; i < out.length; i++) out[i] = point(shape[i * 2], shape[i * 2 + 1]).add(b);
        return out;
    }

    public AABB bounds() {
        return bounds(0, 0);
    }

    /** 门洞往后挖 {@code back} 格、四边放宽 {@code edge} 格，整个在哪个范围里。 */
    public AABB bounds(double back, double edge) {
        float x0 = 1, y0 = 1, x1 = -1, y1 = -1;
        for (int i = 0; i < shape.length; i += 2) {
            x0 = Math.min(x0, shape[i]);
            x1 = Math.max(x1, shape[i]);
            y0 = Math.min(y0, shape[i + 1]);
            y1 = Math.max(y1, shape[i + 1]);
        }
        double ex = edge / width, ey = edge / height;
        Vec3 a = point(x0 - ex, y0 - ey), b = a;
        for (int i = 0; i < 8; i++) {
            Vec3 p = point((i & 1) == 0 ? x0 - ex : x1 + ex, (i & 2) == 0 ? y0 - ey : y1 + ey).subtract(normal.scale((i & 4) == 0 ? 0 : back));
            a = new Vec3(Math.min(a.x, p.x), Math.min(a.y, p.y), Math.min(a.z, p.z));
            b = new Vec3(Math.max(b.x, p.x), Math.max(b.y, p.y), Math.max(b.z, p.z));
        }
        return new AABB(a, b);
    }

    /** 三个轴都顺着格子。 */
    public boolean straight() {
        return straight(side) && straight(up);
    }

    private static boolean straight(Vec3 v) {
        return Math.max(Math.abs(v.x), Math.max(Math.abs(v.y), Math.abs(v.z))) > 0.99999;
    }

    /** 这一点正对着门洞。 */
    public boolean within(Vec3 p, double edge) {
        Vec3 off = p.subtract(at);
        double x = off.dot(side) / width, y = off.dot(up) / height;
        if (Math.abs(x) > 0.5 + edge / width || Math.abs(y) > 0.5 + edge / height) return false;
        if (rect()) return true;
        boolean in = false;
        double near = Double.MAX_VALUE;
        for (int i = 0, j = shape.length - 2; i < shape.length; j = i, i += 2) {
            double ax = shape[i], ay = shape[i + 1], bx = shape[j], by = shape[j + 1];
            if (ay > y != by > y && x < (bx - ax) * (y - ay) / (by - ay) + ax) in = !in;
            if (edge > 0) near = Math.min(near, away((x - ax) * width, (y - ay) * height, (bx - ax) * width, (by - ay) * height));
        }
        return in || near <= edge * edge;
    }

    private static double away(double px, double py, double dx, double dy) {
        double t = Mth.clamp((px * dx + py * dy) / Math.max(1e-12, dx * dx + dy * dy), 0, 1);
        return Mth.square(px - dx * t) + Mth.square(py - dy * t);
    }

    /** 从 a 走到 b，从正面穿过门洞的那一点；没穿过是 null。门自己也在动的话，{@code was} 是它上一刻的样子。 */
    public @Nullable Vec3 hit(Door was, Vec3 a, Vec3 b) {
        if (was != this) {   // 站到门上看：门不动，东西从原来相对的位置过来
            Vec3 off = a.subtract(was.at);
            a = at.add(side.scale(off.dot(was.side))).add(up.scale(off.dot(was.up))).add(normal.scale(off.dot(was.normal)));
        }
        double from = front(a), to = front(b);
        if (from < 0 || to >= 0) return null;
        Vec3 p = a.lerp(b, from / (from - to));
        return within(p, 0) ? p : null;
    }

    /** 从 a 走到 b 最先穿过哪一扇连着的门，没有是 null。门可以交错，先碰到的算。 */
    public static @Nullable Door first(Iterable<Door> doors, UnaryOperator<Door> was, Vec3 a, Vec3 b) {
        Door best = null;
        double near = Double.MAX_VALUE;
        for (Door d : doors) {
            Vec3 p = d.to == 0 ? null : d.hit(was.apply(d), a, b);
            if (p == null || p.distanceToSqr(a) >= near) continue;
            near = p.distanceToSqr(a);
            best = d;
        }
        return best;
    }

    /** 门面切成的三角形，是 {@link #outline} 里的序号。 */
    public int[] triangles() {
        if (triangles == null) triangles = cut(shape);
        return triangles;
    }

    /** 一个一个削耳朵。 */
    private static int[] cut(float[] s) {
        int n = s.length / 2, made = 0;
        int[] left = new int[n], out = new int[(n - 2) * 3];
        for (int i = 0; i < n; i++) left[i] = i;
        while (n > 2) {
            int pick = -1;
            for (int i = 0; i < n && pick < 0; i++) {
                int a = left[(i + n - 1) % n], b = left[i], c = left[(i + 1) % n];
                if (cross(s, a, b, c) <= 0) continue;
                boolean clear = true;
                for (int k = 0; k < n && clear; k++) {
                    int p = left[k];
                    clear = p == a || p == b || p == c || cross(s, a, b, p) < 0 || cross(s, b, c, p) < 0 || cross(s, c, a, p) < 0;
                }
                if (clear) pick = i;
            }
            if (pick < 0) pick = 0;   // 自己和自己交叉的轮廓，随便切
            out[made++] = left[(pick + n - 1) % n];
            out[made++] = left[pick];
            out[made++] = left[(pick + 1) % n];
            n--;
            System.arraycopy(left, pick + 1, left, pick, n - pick);
        }
        return out;
    }

    private static double cross(float[] s, int a, int b, int c) {
        return ((double) s[b * 2] - s[a * 2]) * ((double) s[c * 2 + 1] - s[a * 2 + 1]) - ((double) s[b * 2 + 1] - s[a * 2 + 1]) * ((double) s[c * 2] - s[a * 2]);
    }

    /** a 到 b 中间的样子。 */
    public static Door between(Door a, Door b, double t) {
        if (a == b || a.id != b.id) return b;
        float[] s = b.shape;
        if (s != a.shape && s.length == a.shape.length) {
            s = s.clone();
            for (int i = 0; i < s.length; i++) s[i] = (float) Mth.lerp(t, a.shape[i], s[i]);
        }
        return new Door(b.id, a.at.lerp(b.at, t), new Quaterniond(a.turn).slerp(b.turn, t), Mth.lerp(t, a.width, b.width), Mth.lerp(t, a.height, b.height), s, b.to, b.resize);
    }

    public boolean same(Door d) {
        return at.equals(d.at) && turn.equals(d.turn) && width == d.width && height == d.height && to == d.to && resize == d.resize && Arrays.equals(shape, d.shape);
    }
}
