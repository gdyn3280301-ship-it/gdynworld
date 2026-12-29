package com.gaodynasty.gdynworld.internal.physics.air;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.physics.WindField;
import com.gaodynasty.gdynworld.api.physics.Wing;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 空气的力。船壳：迎风的面挨压，背风的面被吸，力都沿着那一片的朝向，所以尖头的阻力小、斜面会被推偏。
 * 一格厚的平板和 {@link Wing}：小角度贴着流，升力大阻力小；太陡就失速，只剩一块板子的阻力。
 */
public final class Aero {
    /** 迎风面、背风面的压力系数，和贴着表面的摩擦。 */
    private static final double FRONT = 0.8, BACK = 0.35, SKIN = 0.01;

    /** 翼面比真的得力几倍：方块飞机太重，照真的算要跑到一百多格每秒才离地。 */
    private static final double LIFT = 2.4;

    /** 往上每高这么多格，空气稀到三分之一多一点。 */
    private static final double THIN = 300;

    /** 海平面是 1，再往下不变浓。 */
    public static double thin(Level level, double y) {
        return Math.min(1, Math.exp((level.getSeaLevel() - y) / THIN));
    }

    // ---- 风 ----

    private record Wind(java.util.function.Supplier<AABB> area, WindField field) {}

    private static final Map<Level, List<Wind>> WINDS = PerLevel.map();

    public static Handle wind(ScriptBase owner, Level level, java.util.function.Supplier<AABB> area, WindField field) {
        var w = new Wind(area, field);
        WINDS.computeIfAbsent(level, l -> new ArrayList<>()).add(w);
        return owner.own(new Handle() {
            private boolean on = true;

            @Override public void close() {
                if (!on) return;
                on = false;
                var list = WINDS.get(level);
                if (list != null) list.remove(w);
                owner.disown(this);
            }

            @Override public boolean active() {
                return on;
            }
        });
    }

    static boolean windy(Level level) {
        var list = WINDS.isEmpty() ? null : WINDS.get(level);
        return list != null && !list.isEmpty();
    }

    public static Vec3 wind(Level level, Vec3 at) {
        var list = WINDS.isEmpty() ? null : WINDS.get(level);
        Vec3 out = Vec3.ZERO;
        if (list != null) for (Wind w : List.copyOf(list)) if (w.area.get().contains(at)) {
            Vec3 v = w.field.at(at);
            if (Double.isFinite(v.lengthSqr())) out = out.add(v);
        }
        return out;
    }

    // ---- 尾流 ----

    /** 跑得快的物体身后拖着一段跟着走的空气，后面的车、飞机钻进去就省力。 */
    private record Wake(BodyBase body, Vec3 at, Vec3 way, double speed, double radius, boolean exhaust) {}

    private static final class Wakes {
        long tick = -1;
        List<Wake> now = new ArrayList<>(), last = List.of();

        void turn(long t) {
            if (t == tick) return;
            last = t == tick + 1 ? now : List.of();
            now = new ArrayList<>();
            tick = t;
        }
    }

    private static final Map<Level, Wakes> WAKES = PerLevel.map();
    private static final int TRAILS = 64;

    private static Vec3 draft(BodyBase me, Vec3 at) {
        Wakes w = WAKES.get(me.level());
        Vec3 out = Vec3.ZERO;
        if (w == null) return out;
        w.turn(me.level().getGameTime());
        for (Wake k : w.last) {
            if (k.body == me) continue;
            Vec3 d = k.at.subtract(at);
            double behind = d.dot(k.way) * (k.exhaust ? -1 : 1), reach = k.radius * 10;
            if (behind <= k.radius * 0.5 || behind > reach) continue;
            double off = Math.sqrt(Math.max(0, d.lengthSqr() - behind * behind)) / k.radius;
            if (off < 1.2) out = out.add(k.way.scale(k.speed * 0.55 * (1 - behind / reach) * (1 - off * off / 1.44)));
        }
        return out;
    }

    // ---- 贴地 ----

    private double ground = Double.POSITIVE_INFINITY;
    private int looked;

    /** 离下面的地面多高，隔几刻看一次。 */
    private double ground(Vec3 c) {
        if (looked-- > 0) return ground;
        looked = 4;
        double far = Math.min(48, body.radius() * 2.5);
        ground = Double.POSITIVE_INFINITY;
        if (!body.level().isLoaded(net.minecraft.core.BlockPos.containing(c))) return ground;
        for (var p = net.minecraft.core.BlockPos.containing(c).mutable(); c.y - p.getY() < far; p.move(0, -1, 0)) {
            var s = body.level().getBlockState(p);
            if (!s.isAir() && (s.liquid() || !s.getCollisionShape(body.level(), p).isEmpty())) return ground = Math.max(0.5, c.y - p.getY() - 1);
        }
        return ground;
    }

    // ---- 舵面 ----

    private static final class Fin implements Wing {
        final ScriptBase owner;
        final BodyBase body;
        final Vec3 at, up, forward;
        final double span, chord;
        double turn, angle;
        boolean stalled, on = true;
        Vec3 force = Vec3.ZERO;

        Fin(ScriptBase owner, BodyBase body, Vec3 at, Vec3 up, Vec3 forward, double span, double chord) {
            this.owner = owner;
            this.body = body;
            this.at = at;
            this.up = up.normalize();
            this.forward = forward.normalize();
            this.span = span;
            this.chord = chord;
        }

        @Override public void deflect(double a) {
            if (!Double.isFinite(a)) throw new IllegalArgumentException("Invalid angle");
            turn = a;
        }

        @Override public Vec3 at() { return body.pose().world(at); }
        @Override public double deflection() { return turn; }
        @Override public double angle() { return angle; }
        @Override public boolean stalled() { return stalled; }
        @Override public Vec3 force() { return force; }
        @Override public boolean active() { return on && body.active(); }

        @Override public void close() {
            if (!on) return;
            on = false;
            body.fins.remove(this);
            owner.disown(this);
        }
    }

    public static Wing wing(ScriptBase owner, BodyBase body, Vec3 at, Vec3 up, Vec3 forward, double span, double chord) {
        if (!(span > 0 && span <= 256 && chord > 0 && chord <= 256) || Math.abs(up.normalize().dot(forward.normalize())) > 0.01) throw new IllegalArgumentException("Invalid wing");
        var f = new Fin(owner, body, at, up, forward, span, chord);
        body.fins.add(f);
        return owner.own(f);
    }

    // ---- 算 ----

    private final BodyBase body;
    double fx, fy, fz, tx, ty, tz;
    private double cx, cy, cz, vx, vy, vz, wx, wy, wz, q;
    private @Nullable Waters waters;
    private Buoyancy.@Nullable Press press;
    private List<Colliders.Box> boxes = List.of();
    private List<AirMap.Face> model = List.of();
    // 一片翼面算出来的
    private double alpha;
    /** 每一片各看各的风（螺旋桨只吹到尾翼上），和贴着地面时诱导阻力剩几成。 */
    private boolean local;
    private boolean cruise;

    private boolean cruise(Vec3 center, double speed, double tip) {
        if (body.pieces().isEmpty() || local || waters != null || body.airWatched > 0
                || !body.fins.isEmpty() || !blades.isEmpty() || !GdynServerConfig.cruiseFaces()) return false;
        if (tip < 1e-8) return true;
        if (tip > Math.min(0.12, speed * 0.01) || body.level().players().isEmpty()) return false;
        double keep = body.radius() + (com.gaodynasty.gdynworld.api.script.ServerLoad.atLeast(
                com.gaodynasty.gdynworld.api.script.ServerLoad.Level.BUSY) ? 96 : 160);
        for (var player : body.level().players()) if (player.distanceToSqr(center) <= keep*keep) return false;
        return true;
    }
    private double low = 1;
    private boolean stall;
    private Vec3 out = Vec3.ZERO;
    /** 有人要看才记。 */
    private @Nullable List<com.gaodynasty.gdynworld.api.physics.RigidBody.Lift> seen;

    Aero(BodyBase body) {
        this.body = body;
    }

    /** 模型零件：六个方向各看一眼轮廓有多大。 */
    private record Blade(Vec3 at, Vec3 n, Vec3 u, Vec3 v, double span, double chord) {}
    private final List<Blade> blades = new ArrayList<>();
    private boolean resolveBlades;
    private double bladeArea;
    private Vec3 bladeForce = Vec3.ZERO;

    private void model(boolean resolve) {
        var now = body.shape().boxes();
        if (now == boxes && resolve == resolveBlades) return;
        resolveBlades = resolve;
        blades.clear();
        bladeArea = 0;
        boxes = now;
        List<AirMap.Face> list = new ArrayList<>();
        double[][] b = new double[now.size()][6];
        double[] lo = {1e9, 1e9, 1e9}, hi = {-1e9, -1e9, -1e9};
        for (int i = 0; i < b.length; i++) {
            var x = now.get(i);
            if (resolve) {
                Vec3 size = x.size();
                double[] lengths = {size.x, size.y, size.z};
                int a = size.x <= size.y && size.x <= size.z ? 0 : size.y <= size.z ? 1 : 2;
                int u = (a + 1) % 3, v = (a + 2) % 3;
                if (lengths[u] < lengths[v]) { int swap = u; u = v; v = swap; }
                if (lengths[a] <= 0.25 * lengths[v] && lengths[u] >= 0.5 && lengths[v] > 0) {
                    Vec3[] axes = {new Vec3(1,0,0), new Vec3(0,1,0), new Vec3(0,0,1)};
                    var pose = x.local();
                    blades.add(new Blade(pose.position(), pose.rotate(axes[a]), pose.rotate(axes[u]),
                            pose.rotate(axes[v]), lengths[u], lengths[v]));
                    bladeArea += lengths[u] * lengths[v];
                    b[i] = null;
                    continue;
                }
            }
            Vec3 p = x.local().position(), h = x.size().scale(0.5), ex = x.local().rotate(new Vec3(h.x, 0, 0)), ey = x.local().rotate(new Vec3(0, h.y, 0)), ez = x.local().rotate(new Vec3(0, 0, h.z));
            double[] c = {p.x, p.y, p.z}, r = {Math.abs(ex.x) + Math.abs(ey.x) + Math.abs(ez.x), Math.abs(ex.y) + Math.abs(ey.y) + Math.abs(ez.y), Math.abs(ex.z) + Math.abs(ey.z) + Math.abs(ez.z)};
            for (int k = 0; k < 3; k++) {
                lo[k] = Math.min(lo[k], b[i][k] = c[k] - r[k]);
                hi[k] = Math.max(hi[k], b[i][k + 3] = c[k] + r[k]);
            }
        }
        final int n = 24;
        for (int a = 0; a < 3 && b.length > blades.size(); a++) {
            int u = (a + 1) % 3, v = (a + 2) % 3, hit = 0;
            double su = (hi[u] - lo[u]) / n, sv = (hi[v] - lo[v]) / n, mu = 0, mv = 0;
            for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
                double x = lo[u] + (i + 0.5) * su, y = lo[v] + (j + 0.5) * sv;
                for (double[] c : b) if (c != null && x > c[u] && x < c[u + 3] && y > c[v] && y < c[v + 3]) {
                    hit++;
                    mu += x;
                    mv += y;
                    break;
                }
            }
            if (hit == 0) continue;
            for (int s = -1; s <= 1; s += 2) {
                double[] at = new double[3];
                at[a] = s > 0 ? hi[a] : lo[a];
                at[u] = mu / hit;
                at[v] = mv / hit;
                // 模型多半做成圆角的，比一堵墙少一半
                list.add(new AirMap.Face(at[0], at[1], at[2], a == 0 ? s : 0, a == 1 ? s : 0, a == 2 ? s : 0, hit * su * sv * 0.5, null));
            }
        }
        model = List.copyOf(list);
    }

    void compute(@Nullable Waters water, Buoyancy.@Nullable Press to) {
        fx = fy = fz = tx = ty = tz = 0;
        if (body.airWatched > 0) body.airWatched--;
        if (!body.lifts.isEmpty()) body.lifts = List.of();
        double rho = GdynServerConfig.airWeight() * body.drag();
        if (!(rho > 0)) return;
        Vec3 c = body.center(), v = body.velocity(), w = body.spin(), wind = wind(body.level(), c);
        boolean more = com.gaodynasty.gdynworld.api.physics.PhysicsRule.AERO.on();
        local = more && windy(body.level());
        if (local) wind = Vec3.ZERO;
        if (more) wind = wind.add(draft(body, c));
        cx = c.x; cy = c.y; cz = c.z;
        vx = v.x - wind.x; vy = v.y - wind.y; vz = v.z - wind.z;
        wx = w.x; wy = w.y; wz = w.z;
        double fast = Math.sqrt(vx * vx + vy * vy + vz * vz), tip = w.length() * body.radius();
        if (fast + tip < 0.5 && !local) return;
        waters = water;
        q = 0.5 * rho * thin(body.level(), c.y);
        model(more && GdynServerConfig.rotorAero());
        press = null;
        low = 1;
        if (more && fast > 4) {
            double h = ground(c);
            if (h < 48) {   // 离地不到半个翼展，翼尖的涡转不起来
                double k = 8 * h / Math.max(1, body.radius());
                low = Math.clamp(k * k / (1 + k * k), 0.15, 1);
            }
            var w0 = WAKES.computeIfAbsent(body.level(), l -> new Wakes());
            w0.turn(body.level().getGameTime());
            double real = v.length();
            if (real > 8 && w0.now.size() < TRAILS) w0.now.add(new Wake(body, c, v.scale(1 / real), real, Math.max(0.5, body.radius() * 0.7), false));
        }
        double ox = 0, oy = 0, oz = 0;
        cruise = cruise(c,fast,tip);
        boolean spins = tip > 0.3;
        if (spins) {   // 先看不转的时候，差出来的就是转动带来的
            double sx = wx, sy = wy, sz = wz;
            wx = wy = wz = 0;
            all();
            wx = sx; wy = sy; wz = sz;
            ox = tx; oy = ty; oz = tz;
            fx = fy = fz = tx = ty = tz = 0;
        }
        // 风压连自重的几十分之一都不到，压不坏什么，不用一面一面地记
        double most = (fast + tip) * body.radius() * 2;
        press = q * most * most > body.mass() ? to : null;
        seen = body.airWatched > 0 ? new ArrayList<>() : null;
        all();
        if (seen != null) body.lifts = List.copyOf(seen);
        seen = null;
        // 又轻又大的翼面，一刻里被空气拉回来的比原来的速度还多，直接加上去会来回猛抖。照隐式算：拉得越狠打的折越多
        double m = body.mass(), k = 1 / (1 + Math.max(0, 2 * q * fast * 4 * area * PieceAir.DT / m - 0.8));
        fx *= k; fy *= k; fz *= k;
        if (!blades.isEmpty() && tip > 4 && spins && q > 0) {
            Vec3 axis = w.normalize();
            double thrust = bladeForce.dot(axis) * k;
            double radius = Math.max(0.25, body.radius());
            double disk = Math.max(bladeArea, Math.PI * radius * radius);
            double speed = Math.min(tip, Math.sqrt(Math.abs(thrust) / (q * disk)));
            if (speed > 0.25) {
                var wakes = WAKES.computeIfAbsent(body.level(), l -> new Wakes());
                wakes.turn(body.level().getGameTime());
                if (wakes.now.size() < TRAILS)
                    wakes.now.add(new Wake(body, c, axis.scale(-Math.signum(thrust)), speed, radius, true));
            }
        }
        if (more && spins && fast > 1) magnus(w, fast);
        if (!spins) return;
        var back = body.pose();
        Vec3 calm = new Vec3(ox, oy, oz), d = turn(back, new Vec3(tx - ox, ty - oy, tz - oz)), r = turn(back, w);
        double[] in = body.inertia(), dv = {d.x, d.y, d.z}, rv = {r.x, r.y, r.z};
        for (int i = 0; i < 3; i++) if (dv[i] * rv[i] < 0) dv[i] /= 1 - dv[i] * PieceAir.DT / (in[i] * rv[i]);
        Vec3 t = calm.add(back.rotate(new Vec3(dv[0], dv[1], dv[2])));
        tx = t.x * k;
        ty = t.y * k;
        tz = t.z * k;
    }

    /** 转着飞的球、桶会拐弯。方方长长的不算。 */
    private void magnus(Vec3 w, double fast) {
        double[] in = body.inertia();
        double least = Math.min(in[0], Math.min(in[1], in[2])), most = Math.max(in[0], Math.max(in[1], in[2]));
        if (!body.fins.isEmpty() || !(least > most * 0.45)) return;
        double r = body.radius(), much = q * Math.PI * r * r * r;   // 0.5 ρ·πr²·r
        Vec3 f = w.cross(new Vec3(vx, vy, vz)).scale(much);
        double cap = q * Math.PI * r * r * fast * fast * 0.6, l = f.length();
        cap = Math.min(cap, body.mass() * 40);
        if (l > cap) f = f.scale(cap / l);
        fx += f.x;
        fy += f.y;
        fz += f.z;
    }

    private static Vec3 turn(Colliders.Pose p, Vec3 v) {
        return p.local(p.position().add(v));
    }

    /** 翼面一共多大。 */
    private double area;

    private void all() {
        area = 0;
        if (!model.isEmpty()) faces(model, body.pose());
        if (!blades.isEmpty()) {
            var pose = body.pose();
            double x = fx, y = fy, z = fz;
            for (Blade blade : blades) {
                Vec3 center = pose.world(blade.at), axis = pose.rotate(blade.u);
                Vec3 normal = pose.rotate(blade.n), chord = pose.rotate(blade.v);
                // 按翼展方向的速度梯度细分。每段保留整翼展弦比，面积只积分一次。
                double gradient = body.spin().cross(axis).length() * blade.span;
                int count = Math.clamp((int)Math.ceil(gradient / 5), 1, 12);
                for (int i = 0; i < count; i++) {
                    Vec3 at = center.add(axis.scale(((i + 0.5) / count - 0.5) * blade.span));
                    surface(at, normal, axis, chord, blade.span, blade.chord, blade.span * blade.chord / count, null);
                }
            }
            bladeForce = new Vec3(fx - x, fy - y, fz - z);
        }
        for (Piece p : body.pieces()) if (p.air.map != null) {
            var pose = p.pose();
            faces(cruise && press == null ? p.air.map.cruiseFaces() : p.air.map.faces, pose);
            for (var plate : p.air.map.plates) plate(plate, pose);
        }
        for (Wing f : List.copyOf(body.fins)) fin((Fin) f);
    }

    private void add(double x, double y, double z, double a, double b, double c, @Nullable Vec3 anchor) {
        fx += a;
        fy += b;
        fz += c;
        double rx = x - cx, ry = y - cy, rz = z - cz;
        tx += ry * c - rz * b;
        ty += rz * a - rx * c;
        tz += rx * b - ry * a;
        if (press != null && anchor != null) press.at(anchor, new Vec3(a, b, c));
    }

    private boolean under(double x, double y, double z) {
        if (waters == null) return false;
        double h = waters.at(x, z);
        return h > y;
    }

    private void faces(List<AirMap.Face> list, Colliders.Pose pose) {
        Vec3 o = pose.position(), ex = pose.rotate(new Vec3(1, 0, 0)), ey = pose.rotate(new Vec3(0, 1, 0)), ez = pose.rotate(new Vec3(0, 0, 1));
        for (int i = 0; i < list.size(); i++) {
            var f = list.get(i);
            double x = o.x + ex.x * f.x() + ey.x * f.y() + ez.x * f.z(), y = o.y + ex.y * f.x() + ey.y * f.y() + ez.y * f.z(), z = o.z + ex.z * f.x() + ey.z * f.y() + ez.z * f.z();
            double nx = ex.x * f.nx() + ey.x * f.ny() + ez.x * f.nz(), ny = ex.y * f.nx() + ey.y * f.ny() + ez.y * f.nz(), nz = ex.z * f.nx() + ey.z * f.ny() + ez.z * f.nz();
            double ax = vx + wy * (z - cz) - wz * (y - cy), ay = vy + wz * (x - cx) - wx * (z - cz), az = vz + wx * (y - cy) - wy * (x - cx);
            if (local) {
                Vec3 g = wind(body.level(), new Vec3(x, y, z));
                ax -= g.x; ay -= g.y; az -= g.z;
            }
            double into = ax * nx + ay * ny + az * nz, p = -q * f.area() * into * into * (into > 0 ? FRONT : BACK), s = q * f.area() * SKIN * Math.sqrt(ax * ax + ay * ay + az * az);
            if (p == 0 && s == 0 || under(x, y, z)) continue;
            if (into < 0) p = -p;   // 背风的往外吸
            add(x, y, z, p * nx - s * ax, p * ny - s * ay, p * nz - s * az, press == null || f.anchor() == null ? null : pose.world(f.anchor()));
        }
    }

    private void plate(AirMap.Plate l, Colliders.Pose pose) {
        int a = l.axis();
        Vec3 n = pose.rotate(new Vec3(a == 0 ? 1 : 0, a == 1 ? 1 : 0, a == 2 ? 1 : 0)), u = pose.rotate(new Vec3(a == 2 ? 1 : 0, a == 0 ? 1 : 0, a == 1 ? 1 : 0)), v = pose.rotate(new Vec3(a == 1 ? 1 : 0, a == 2 ? 1 : 0, a == 0 ? 1 : 0));
        for (var s : l.strips()) surface(pose.world(new Vec3(s.x(), s.y(), s.z())), n, u, v, s.lu(), s.lv(), s.area(), pose.world(s.anchor()));
    }

    private void fin(Fin f) {
        var pose = body.pose();
        Vec3 side = f.up.cross(f.forward);
        double c = Math.cos(f.turn), s = Math.sin(f.turn);
        Vec3 fore = f.forward.scale(c).add(f.up.scale(s)), up = f.up.scale(c).subtract(f.forward.scale(s));
        out = Vec3.ZERO;
        alpha = 0;
        stall = false;
        surface(pose.world(f.at), pose.rotate(up), pose.rotate(side), pose.rotate(fore), f.span, f.chord, f.span * f.chord, pose.world(f.at));
        f.force = out;
        f.angle = alpha;
        f.stalled = stall;
    }

    /**
     * 一片薄翼在这个迎角（弧度）下的升力系数、贴着流时多出来的阻力系数、失速了几成。{@code aspect} 是长宽比。
     * 失速的那一部分按一块平板算，力沿着法线，系数是 1.2 × sin(迎角)。
     */
    public static double[] foil(double alpha, double aspect) {
        double limit = 0.28 + Math.min(0.35, 0.18 / aspect), b = Math.clamp((Math.abs(alpha) - limit) / 0.14, 0, 1);
        b = b * b * (3 - 2 * b);
        double cl = 2 * Math.PI * aspect / (aspect + 2) * Math.abs(Math.sin(alpha)) * Math.cos(alpha), cd = LIFT * (1 - b) * cl * cl / (Math.PI * 0.8 * aspect);
        return new double[]{cl * LIFT * (1 - b), cd, b};
    }

    /** 一片平的：n 是法线，u v 是面里的两个方向，这里长 lu、宽 lv，占 area 这么大。 */
    private void surface(Vec3 at, Vec3 n, Vec3 u, Vec3 v, double lu, double lv, double area, @Nullable Vec3 anchor) {
        if (under(at.x, at.y, at.z)) return;
        double ax = vx + wy * (at.z - cz) - wz * (at.y - cy), ay = vy + wz * (at.x - cx) - wx * (at.z - cz), az = vz + wx * (at.y - cy) - wy * (at.x - cx);
        if (local) {
            Vec3 g = wind(body.level(), at);
            ax -= g.x; ay -= g.y; az -= g.z;
        }
        double vn = ax * n.x + ay * n.y + az * n.z, vu = ax * u.x + ay * u.y + az * u.z, vv = ax * v.x + ay * v.y + az * v.z, flat = Math.sqrt(vu * vu + vv * vv), all = vn * vn + flat * flat;
        if (all < 0.01) return;
        this.area += area;
        stall = false;
        double sin = Math.abs(vn) / Math.sqrt(all), cos = flat / Math.sqrt(all), shift = 0, cn = 1.2 * sin, cl = 0, cd = 0;
        alpha = Math.atan2(-vn, flat);
        if (flat > 1e-6) {
            // 横着风的方向多长，顺着的多宽
            double whole = lu * lv, du = vu / flat, dv = vv / flat, span = Math.sqrt(lu * lu * dv * dv + lv * lv * du * du), aspect = span * span / whole;
            double[] c = foil(alpha, aspect);
            double b = c[2];
            stall = b > 0.5;
            cn *= b;
            cl = c[0];
            cd = c[1] * low;
            shift = (1 - b) * whole / span * 0.25;
            at = at.add(u.scale(du * shift)).add(v.scale(dv * shift));
        }
        // 贴着流时升力垂直于来流，阻力很小；失速以后就是一块板子，力沿着法线
        double k = q * all * area, side = -Math.signum(vn), l = cl > 0 ? cl / cos : 0, p = k * side * (cn + l), v1 = Math.sqrt(all), s = k * (cd + 2 * SKIN - l * sin) / v1;
        out = new Vec3(p * n.x - s * ax, p * n.y - s * ay, p * n.z - s * az);
        if (seen != null) seen.add(new com.gaodynasty.gdynworld.api.physics.RigidBody.Lift(at, out, stall));
        add(at.x, at.y, at.z, out.x, out.y, out.z, anchor);
    }
}
