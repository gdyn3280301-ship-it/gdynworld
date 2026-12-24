package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.internal.physics.Forms;
import com.gaodynasty.gdynworld.internal.physics.solver.Shape;
import com.gaodynasty.gdynworld.internal.physics.solver.Touch;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** 拿一个形状去试碰没碰着。只在服务端主线程用，读的是这一刻的位置，和哪个后端无关。 */
public final class Probe {
    private static final Touch TOUCH = new Touch();
    /** 刚好贴着不算碰着。 */
    private static final float SLACK = 1e-3F;
    private static final float[] SAME = {1, 0, 0, 0, 1, 0, 0, 0, 1};

    private Probe() {}

    /** 摆在世界里的一个形状。 */
    record Placed(Shape shape, double[] at, float[] turn, double radius, @Nullable RigidBody body) {
        static Placed of(Shape s, Colliders.Pose p, double radius, @Nullable RigidBody body) {
            double[] c = s.centerOfMass();
            Vec3 at = p.world(new Vec3(c[0], c[1], c[2]));
            return new Placed(s, new double[]{at.x, at.y, at.z}, Forms.matrix(p), radius, body);
        }

        static Placed of(AABB b) {
            Vec3 c = b.getCenter();
            double x = Math.max(b.getXsize(), 0.002) / 2, y = Math.max(b.getYsize(), 0.002) / 2, z = Math.max(b.getZsize(), 0.002) / 2;
            return new Placed(Shape.box(x, y, z, 1), new double[]{c.x, c.y, c.z}, SAME, Math.sqrt(x * x + y * y + z * z), null);
        }

        float gap(Placed o, float margin) {
            double x = at[0] - o.at[0], y = at[1] - o.at[1], z = at[2] - o.at[2], r = radius + o.radius + margin;
            return x * x + y * y + z * z > r * r ? Float.MAX_VALUE : TOUCH.gap(shape, at, turn, o.shape, o.at, o.turn, margin);
        }

        boolean touches(Placed o) {
            return gap(o, 0) < -SLACK;
        }
    }

    /** 形状离质心最远有多远。 */
    static double radius(Shape s, List<Colliders.Box> boxes) {
        double[] c = s.centerOfMass();
        Vec3 m = new Vec3(c[0], c[1], c[2]);
        double r = 0;
        for (var b : boxes) r = Math.max(r, b.local().position().distanceTo(m) + b.size().length() / 2);
        return r;
    }

    static Placed place(List<Colliders.Box> boxes, Colliders.Pose p) {
        Shape s = Forms.shape(boxes);
        return Placed.of(s, p, radius(s, boxes), null);
    }

    static List<Placed> bodies(ServerLevel level, Vec3 center, double radius, @Nullable Predicate<RigidBody> filter) {
        List<Placed> out = new ArrayList<>(0);
        for (BodyBase b : Backends.of(level).all(level)) {
            double r = b.radius + radius;
            if (!b.active() || b.boxes().isEmpty() || b.position().distanceToSqr(center) > r * r || filter != null && !filter.test(b)) continue;
            out.add(b.placed());
        }
        return out;
    }

    public static List<RigidBody> touching(ServerLevel level, Colliders.Shape shape, Colliders.Pose at) {
        Placed me = place(Forms.solid(shape).boxes(), at);
        List<RigidBody> out = new ArrayList<>(0);
        for (Placed o : bodies(level, new Vec3(me.at[0], me.at[1], me.at[2]), me.radius, null)) if (me.touches(o)) out.add(o.body);
        return out;
    }

    /** 分成比形状自己薄一半的小步走，碰着了再往回找准。 */
    public static Bodies.@Nullable SweepHit sweep(ServerLevel level, Colliders.Shape shape, Colliders.Pose from, Vec3 move, @Nullable Predicate<RigidBody> filter) {
        double far = move.length();
        if (!(far <= 128)) throw new IllegalArgumentException("A sweep covers at most 128 blocks");
        var boxes = Forms.solid(shape).boxes();
        Shape s = Forms.shape(boxes);
        double radius = radius(s, boxes), thin = Double.MAX_VALUE;
        for (var b : boxes) thin = Math.min(thin, Math.min(b.size().x, Math.min(b.size().y, b.size().z)));
        Placed start = Placed.of(s, from, radius, null);
        Vec3 c = new Vec3(start.at[0], start.at[1], start.at[2]);
        List<Placed> all = bodies(level, c.add(move.scale(0.5)), radius + far / 2, filter);
        int n = Math.max(1, (int) Math.ceil(far / Math.max(0.05, thin * 0.5)));
        // 方块按段取，斜着扫很远也不会把整个大盒子里的方块都翻一遍
        int per = Math.max(1, (int) (4 / Math.max(1e-6, far / n)));
        List<Placed> near = List.of();
        for (int k = 0; k <= n; k++) {
            if (k % per == 0) {
                Vec3 a = c.add(move.scale((double) k / n)), b = c.add(move.scale(Math.min(1, (double) (k + per) / n)));
                AABB area = new AABB(a, b).inflate(radius);
                near = new ArrayList<>(all);
                for (var v : level.getBlockCollisions(null, area)) for (AABB x : v.toAabbs()) near.add(Placed.of(x));
            }
            Placed hit = first(start, move.scale((double) k / n), near);
            if (hit == null) continue;
            double lo = Math.max(0, k - 1) / (double) n, hi = k / (double) n;
            for (int i = 0; i < 12 && k > 0; i++) {
                double m = (lo + hi) / 2;
                Placed h = first(start, move.scale(m), near);
                if (h == null) lo = m;
                else {
                    hi = m;
                    hit = h;
                }
            }
            moved(start, move.scale(hi)).gap(hit, 0.01F);
            double[] p = TOUCH.point, d = TOUCH.normal;
            Vec3 point = new Vec3(p[0], p[1], p[2]);
            return new Bodies.SweepHit(hit.body, k == 0 ? 0 : lo, new Colliders.Pose(from.position().add(move.scale(k == 0 ? 0 : lo)), from.rotation()), point,
                    new Vec3(-d[0], -d[1], -d[2]), hit.body == null ? "" : hit.body.partAt(point));
        }
        return null;
    }

    private static Placed moved(Placed p, Vec3 by) {
        return new Placed(p.shape, new double[]{p.at[0] + by.x, p.at[1] + by.y, p.at[2] + by.z}, p.turn, p.radius, null);
    }

    private static @Nullable Placed first(Placed start, Vec3 by, List<Placed> all) {
        Placed me = moved(start, by), out = null;
        float deep = -SLACK;
        for (Placed o : all) {
            float g = me.gap(o, 0);
            if (g < deep) {
                deep = g;
                out = o;
            }
        }
        return out;
    }

    /** 两块东西插进去多深，没碰着是 0。 */
    static double depth(Colliders.Pose a, Colliders.Box x, Colliders.Pose b, Colliders.Box y) {
        return Math.max(0, -place(List.of(x), a).gap(place(List.of(y), b), 0));
    }

    public static boolean overlaps(Colliders.Pose a, Colliders.Box x, Colliders.Pose b, Colliders.Box y) {
        return depth(a, x, b, y) > SLACK;
    }
}
