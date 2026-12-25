package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Curve;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.gaodynasty.gdynworld.api.script.PerLevel;

/** 把控制点连成一条条轨道。控制点变了就整个重算，车自己找新的那条扣上去。 */
public final class Tracks {
    /** 一段是哪一种：只管往前推的（链条、弹射）和只管减速的（刹车）。 */
    public record Zone(double from, double to, int kind, double speed, double power) {
        public static final int FREE = 0, CHAIN = 1, BRAKE = 2, LAUNCH = 3;
    }

    /** 一整条。{@code on} 是装在哪个物体上，曲线用它的坐标；装在世界上是 null，曲线就是世界坐标。 */
    public static final class Run {
        public final RigidBody on;
        public final Curve curve;
        public final List<Zone> zones;
        public final AABB bounds;
        public final List<UUID> anchors;
        boolean stale;

        Run(RigidBody on, Curve curve, List<Zone> zones, List<UUID> anchors) {
            this.on = on;
            this.curve = curve;
            this.zones = zones;
            this.anchors = anchors;
            AABB b = AABB.ofSize(curve.at(0), 0, 0, 0);
            for (double s = 0; s < curve.length(); s += 1) b = b.minmax(AABB.ofSize(curve.at(s), 0, 0, 0));
            bounds = b.inflate(1.5);
        }

        public boolean stale() {
            return stale || on != null && !on.active();
        }

        private Colliders.Pose pose() {
            return on == null ? new Colliders.Pose(Vec3.ZERO) : on.pose();
        }

        public Vec3 local(Vec3 world) {
            return pose().local(world);
        }

        public Vec3 world(double s) {
            return pose().world(curve.at(s));
        }

        public Vec3 way(double s) {
            return pose().rotate(curve.way(s));
        }

        public Vec3 up(double s) {
            return pose().rotate(curve.up(s));
        }

        public Curve now() {
            return on == null ? curve : curve.moved(on.pose());
        }

        public Zone zone(double s) {
            for (Zone z : zones) if (s >= z.from && s < z.to) return z;
            return null;
        }
    }

    private static final class State {
        int sign;
        List<Run> runs = List.of();
    }

    private static final Map<ServerLevel, State> LEVELS = PerLevel.map();

    private Tracks() {}

    public static List<Run> of(ServerLevel level) {
        State s = LEVELS.get(level);
        return s == null ? List.of() : s.runs;
    }

    /** 控制点装在哪个物体上，装在世界上或者正被抓着是 null。 */
    public static RigidBody base(RigidBody anchor) {
        for (var j : Joints.of(anchor)) {
            RigidBody o = j.first() == anchor ? j.second() : j.first();
            if (o != null) return o;
        }
        return null;
    }

    private static Colliders.Pose place(RigidBody anchor, RigidBody base) {
        Colliders.Pose p = anchor.pose();
        if (base == null) return p;
        Colliders.Pose b = base.pose();
        return new Colliders.Pose(b.local(p.position()), new org.joml.Quaterniond(b.rotation()).conjugate().mul(p.rotation()));
    }

    /** 有没有变，变了就重算。返回变了没有。 */
    public static boolean refresh(ServerLevel level) {
        List<RigidBody> all = Bodies.kept(level, TrackAnchor.TAG);
        int sign = 1;
        Map<UUID, RigidBody> byId = new HashMap<>();
        Map<UUID, RigidBody> bases = new HashMap<>();
        for (RigidBody a : all) {
            RigidBody base = base(a);
            byId.put(a.id(), a);
            bases.put(a.id(), base);
            Colliders.Pose p = place(a, base);
            Vec3 f = p.rotate(new Vec3(1, 0, 0)), u = p.rotate(new Vec3(0, 1, 0));
            for (double v : new double[]{p.position().x, p.position().y, p.position().z, f.x, f.y, f.z, u.x, u.y, u.z}) sign = sign * 31 + Math.round((float) (v * 200));
            sign = sign * 31 + a.id().hashCode() + 7 * a.data().hashCode() + (base == null ? 0 : base.id().hashCode());
        }
        State s = LEVELS.computeIfAbsent(level, k -> new State());
        if (s.sign == sign) return false;
        s.sign = sign;
        for (Run r : s.runs) r.stale = true;
        Map<UUID, UUID> next = new HashMap<>();
        Set<UUID> led = new HashSet<>();
        for (RigidBody a : all) {
            if (!a.data().hasUUID("next")) continue;
            UUID to = a.data().getUUID("next");
            if (!byId.containsKey(to) || to.equals(a.id()) || bases.get(to) != bases.get(a.id()) || !led.add(to)) continue;
            next.put(a.id(), to);
        }
        List<Run> runs = new ArrayList<>();
        Set<UUID> done = new HashSet<>();
        for (int pass = 0; pass < 2; pass++) for (RigidBody a : all) {   // 先走有头的，剩下的都是圈
            if (pass == 0 && led.contains(a.id()) || done.contains(a.id()) || !next.containsKey(a.id())) continue;
            List<RigidBody> line = new ArrayList<>();
            UUID at = a.id();
            while (at != null && done.add(at)) {
                line.add(byId.get(at));
                at = next.get(at);
            }
            Run r = build(line, bases.get(a.id()), pass == 1);
            if (r != null) runs.add(r);
        }
        s.runs = List.copyOf(runs);
        return true;
    }

    private static Run build(List<RigidBody> line, RigidBody base, boolean loop) {
        int n = line.size();
        if (n < 2) return null;
        List<Curve.Knot> knots = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Colliders.Pose p = place(line.get(i), base);
            // 两边隔得不一样远时按近的来，不会绕出小圈
            double near = 1e9;
            if (i > 0 || loop) near = Math.min(near, place(line.get((i + n - 1) % n), base).position().distanceTo(p.position()));
            if (i < n - 1 || loop) near = Math.min(near, place(line.get((i + 1) % n), base).position().distanceTo(p.position()));
            if (near < 0.2) return null;
            knots.add(new Curve.Knot(p.position(), p.rotate(new Vec3(1, 0, 0)).scale(near * 1.15), p.rotate(new Vec3(0, 1, 0))));
        }
        Curve c = Curve.through(knots, loop);
        List<Zone> zones = new ArrayList<>();
        for (int i = 0; i < (loop ? n : n - 1); i++) {
            RigidBody a = line.get(i);
            int kind = (int) Props.get(a, "zone");
            if (kind != Zone.FREE) zones.add(new Zone(c.mark(i), c.mark(i + 1), kind, Props.zoneSpeed(a), Props.zonePower(a)));
        }
        return new Run(base, c, zones, line.stream().map(RigidBody::id).toList());
    }

    /** 离一点最近的轨道和位置，{@code far} 格内没有是 null。 */
    public record Near(Run run, double at, double far) {}

    public static Near near(ServerLevel level, Vec3 p, double far) {
        Near best = null;
        for (Run r : of(level)) {
            Vec3 q = r.local(p);
            if (r.stale() || !r.bounds.inflate(far).contains(q)) continue;
            double s = r.curve.nearest(q), d = r.curve.at(s).distanceTo(q);
            if (d < (best == null ? far : best.far)) best = new Near(r, s, d);
        }
        return best;
    }

    /** 视线擦过的轨道。 */
    public static Near look(ServerLevel level, Vec3 eye, Vec3 way, double reach) {
        for (double d = 0; d < reach; d += 0.5) {
            Near n = near(level, eye.add(way.scale(d)), 0.7);
            if (n != null) return n;
        }
        return null;
    }

    static ListTag pack(ServerLevel level) {
        var out = new ListTag();
        for (Run r : of(level)) {
            if (r.stale()) continue;
            var t = new CompoundTag();
            t.put("curve", r.curve.save());
            t.putInt("on", r.on == null ? -1 : r.on.syncId());
            var z = new ListTag();
            for (Zone x : r.zones) {
                var q = new CompoundTag();
                q.putDouble("from", x.from);
                q.putDouble("to", x.to);
                q.putInt("kind", x.kind);
                z.add(q);
            }
            t.put("zones", z);
            out.add(t);
        }
        return out;
    }
}
