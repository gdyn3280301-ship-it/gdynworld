package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.backend.Backend;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** 内置引擎。维度里没造过刚体就什么都不建、不花时间。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class BuiltinBackend implements Backend {
    private static final Map<ServerLevel, BuiltinWorld> WORLDS = new IdentityHashMap<>();

    @Override public String id() {
        return "builtin";
    }

    @Override public boolean ready(ServerLevel level) {
        var w = WORLDS.get(level);
        return w == null || w.alive();
    }

    @Override public boolean supports(Bodies.Feature feature) {
        return true;
    }

    private static BuiltinWorld world(ServerLevel level) {
        return WORLDS.computeIfAbsent(level, BuiltinWorld::new);
    }

    /** A refused crossing must not strand the assembly behind the clipped entrance wall. */
    public static void rejected(RigidBody body,Vec3 from,com.gaodynasty.gdynworld.internal.portal.Door in) {
        if (!(body instanceof BuiltinBody root) || !root.active() || !root.world.alive()) return;
        var group=BuiltinWorld.group(root);
        for (var member:group) if (member.still() || member.half!=null || !member.active()) return;
        Vec3 shift=from.subtract(root.center());
        for (var member:group) {
            Vec3 v=member.velocity();
            member.teleport(member.position().add(shift),member.pose().rotation());
            member.velocity(v.subtract(in.normal().scale(Math.min(0,v.dot(in.normal())))),member.spin());
        }
    }

    public static RigidBody transfer(RigidBody body,ServerLevel target,Vec3 at) {
        return transfer(body,target,at,null);
    }

    public static RigidBody transfer(RigidBody body,ServerLevel target,Vec3 at,
            com.gaodynasty.gdynworld.internal.portal.Way way) {
        var root=mine(body);
        root.world.thread();
        var server=root.level().getServer();
        if(target==root.level() || target.getServer()!=server || server.getLevel(target.dimension())!=target
                || server.getLevel(root.level().dimension())!=root.level()
                || !(com.gaodynasty.gdynworld.internal.physics.backend.Backends.of(target) instanceof BuiltinBackend)
                || !Double.isFinite(at.lengthSqr()))
            throw new IllegalArgumentException("Expected another loaded built-in level on this server");
        return root.world.saves.transfer(root,world(target).saves,at,way);
    }

    @Override public RigidBody create(Bodies.Builder spec) {
        var w = world(spec.level);
        var b = BuiltinBody.of(w, spec);
        w.add(b);
        return spec.tag.isEmpty() ? spec.owner.own(b) : b;
    }

    @Override public com.gaodynasty.gdynworld.api.physics.SoftBody soft(com.gaodynasty.gdynworld.api.physics.Softs.Builder spec) {
        var w = world(spec.level);
        w.thread();
        var s = BuiltinSoft.of(w, spec);
        w.softs.add(s);
        w.changed();
        return spec.tag.isEmpty() ? spec.owner.own(s) : s;
    }

    @Override public Collection<BuiltinSoft> softs(ServerLevel level) {
        var w = WORLDS.get(level);
        return w == null ? List.of() : w.softs;
    }

    @Override public Collection<BuiltinSoft> shownSofts(ServerLevel level) {
        return softs(level);
    }

    private static BuiltinBody mine(RigidBody b) {
        if (!(b instanceof BuiltinBody x) || !x.active()) throw new IllegalArgumentException("Expected an active rigid body");
        return x;
    }

    private interface Maker<J extends BuiltinJoint> {
        J make(BuiltinWorld world, ScriptBase owner, BuiltinBody a, BuiltinBody b);
    }

    private static <J extends BuiltinJoint> J join(ScriptBase owner, RigidBody first, RigidBody second, Maker<J> maker) {
        BuiltinBody a = mine(first), b = second == null ? null : mine(second);
        if (a == b || b != null && a.world != b.world) throw new IllegalArgumentException("Expected two distinct bodies in the same level");
        a.world.thread();
        boolean kept = !a.tag().isEmpty() && (b == null || !b.tag().isEmpty());
        J j = maker.make(a.world, kept ? null : owner, a, b);
        a.world.later(j::insert);
        return j;
    }

    /** 两个物体挨着的地方（没挨着是离得最近处的中间）：焊接的力真的从这里过。 */
    private static Vec3 touching(RigidBody a, RigidBody b) {
        var one = a.shape().boxes();
        var two = b.shape().boxes();
        Colliders.Pose pa = a.pose(), pb = b.pose();
        Vec3 sum = Vec3.ZERO;
        double best = Double.MAX_VALUE;
        int n = 0;
        for (var x : one) {
            Vec3 from = pa.world(x.local().position());
            double rx = x.size().length() / 2;
            for (var y : two) {
                Vec3 to = pb.world(y.local().position());
                if (from.distanceTo(to) - rx - y.size().length() / 2 > best + 0.02) continue;
                // 两个凸的来回投影，很快就到最近的那一对点
                Vec3 q = from.lerp(to, 0.5), p = q;
                for (int i = 0; i < 12; i++) {
                    p = clamp(pa, x, q);
                    q = clamp(pb, y, p);
                }
                double d = p.distanceTo(q);
                if (d < best - 0.02) {
                    sum = Vec3.ZERO;
                    n = 0;
                }
                if (d > best + 0.02) continue;
                best = Math.min(best, d);
                sum = sum.add(p.lerp(q, 0.5));
                n++;
            }
        }
        return n == 0 ? a.center().lerp(b.center(), 0.5) : sum.scale(1.0 / n);
    }

    private static Vec3 clamp(Colliders.Pose body, Colliders.Box box, Vec3 at) {
        Vec3 l = box.local().local(body.local(at)), h = box.size().scale(0.5);
        return body.world(box.local().world(new Vec3(Math.clamp(l.x, -h.x, h.x), Math.clamp(l.y, -h.y, h.y), Math.clamp(l.z, -h.z, h.z))));
    }

    @Override public Joints.Joint fix(ScriptBase owner, RigidBody a, RigidBody b) {
        Vec3 at = b == null ? a.center() : touching(a, b);
        return join(owner, a, b, (w, o, x, y) -> new BuiltinJoint.Six(w, o, x, y, at, new float[]{0, 0, 0, 1}));
    }

    @Override public Joints.Hinge hinge(ScriptBase owner, RigidBody a, RigidBody b, Vec3 pivot, Vec3 axis) {
        float[] frame = com.gaodynasty.gdynworld.internal.physics.solver.World.along(axis.x, axis.y, axis.z);
        return join(owner, a, b, (w, o, x, y) -> new BuiltinJoint.Turn(w, o, x, y, pivot, frame));
    }

    @Override public Joints.Custom custom(ScriptBase owner, RigidBody a, RigidBody b, Vec3 pivot, org.joml.Quaterniondc frame) {
        double n = 1 / Math.sqrt(frame.lengthSquared());
        float[] f = {(float) (frame.x() * n), (float) (frame.y() * n), (float) (frame.z() * n), (float) (frame.w() * n)};
        return join(owner, a, b, (w, o, x, y) -> new BuiltinJoint.Six(w, o, x, y, pivot, f));
    }

    @Override public Joints.Rope rope(ScriptBase owner, RigidBody a, Vec3 onA, RigidBody b, Vec3 onB) {
        return join(owner, a, b, (w, o, x, y) -> new BuiltinJoint.Line(w, o, x, y, onA, onB));
    }

    @Override public Joints.Gear gear(ScriptBase owner, RigidBody a, Joints.Motion onA, double ratioA, RigidBody b, Joints.Motion onB, double ratioB) {
        if (b == null) throw new IllegalArgumentException("A gear needs two bodies");
        return join(owner, a, b, (w, o, x, y) -> new BuiltinJoint.Teeth(w, o, x, y, onA, ratioA, onB, ratioB));
    }

    @Override public Joints.Rail rail(ScriptBase owner, RigidBody body, Vec3 onBody, org.joml.Quaterniondc facing, RigidBody on, com.gaodynasty.gdynworld.api.physics.Curve curve) {
        double n = 1 / Math.sqrt(facing.lengthSquared());
        float[] f = {(float) (facing.x() * n), (float) (facing.y() * n), (float) (facing.z() * n), (float) (facing.w() * n)};
        // 轨道那头用自己的坐标记：铺在世界上的以起点为原点，离世界中心多远都一样准
        Vec3 o = curve.at(0);
        var home = on == null ? new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(o) : on.pose();
        var back = home.rotation().conjugate();
        var in = curve.moved(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(home.local(Vec3.ZERO), back));
        return join(owner, body, on, (w, k, x, y) -> new BuiltinJoint.Run(w, k, x, y, onBody, o, f, in));
    }

    @Override public Joints.Wheel wheel(ScriptBase owner, RigidBody body, Vec3 hub, double radius, double width) {
        var b = mine(body);
        b.world.thread();
        return new BuiltinWheel(b, owner, hub, radius, width);
    }

    @Override public List<? extends Joints.Wheel> wheels(RigidBody body) {
        var b=mine(body);
        b.world.thread();
        return List.copyOf(b.wheels);
    }

    @Override public Collection<? extends Joints.Joint> joints(RigidBody body) {
        return List.copyOf(mine(body).joints);
    }

    @Override public Collection<? extends com.gaodynasty.gdynworld.internal.physics.backend.Shown> shown(ServerLevel level) {
        var w = WORLDS.get(level);
        if (w == null || w.props.isEmpty()) return all(level);
        var out = new java.util.ArrayList<com.gaodynasty.gdynworld.internal.physics.backend.Shown>(w.all());
        out.addAll(w.props);
        return out;
    }

    @Override public Collection<? extends BodyBase> candidates(ServerLevel level, net.minecraft.world.phys.AABB box) {
        var world=WORLDS.get(level);
        if (world==null) return List.of();
        return level.getServer().isSameThread() ? world.grid.query(world,box) : world.all();
    }

    @Override public BodyBase bySurface(ServerLevel level,long id) {
        var world=WORLDS.get(level);
        return world==null ? null : world.grid.surface(id);
    }

    @Override public Collection<? extends BodyBase> all(ServerLevel level) {
        var w = WORLDS.get(level);
        return w == null ? List.of() : w.all();
    }

    @Override public void begin(ServerLevel level) {
        var w = WORLDS.get(level);
        if (w != null) w.begin();
    }

    @Override public void end(ServerLevel level) {
        var w = WORLDS.get(level);
        if (w != null) w.end();
    }

    @Override public void purge(Predicate<Class<?>> stale) {
        for (var w : List.copyOf(WORLDS.values())) w.purge(stale);
    }

    @Override public String stats(ServerLevel level) {
        var w = WORLDS.get(level);
        return w == null ? "bodies=0" : w.stats();
    }

    /** 测试用：把这个维度的物理存下、关掉、再从存档读回来，和退出重进一样。 */
    public static void reopen(ServerLevel level) {
        var w = WORLDS.remove(level);
        if (w != null) w.shutdown();
        world(level);
    }

    /** 方块变了（{@code LevelChunkMixin}）。 */
    public static void blockChanged(ServerLevel level, BlockPos pos) {
        if (WORLDS.isEmpty()) return;
        var w = WORLDS.get(level);
        if (w != null) w.terrain.blockChanged(pos);
    }

    @SubscribeEvent
    static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && Backends.current() instanceof BuiltinBackend
                && !(level instanceof com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel)
                && (level.getDataStorage().get(BodySaves.factory(), BodySaves.NAME) != null
                    || TransferLog.pending(level))) world(level);
    }

    @SubscribeEvent
    static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var w = WORLDS.remove(level);
            if (w != null) w.shutdown();
        }
    }
}
