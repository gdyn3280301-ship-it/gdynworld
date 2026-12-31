package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.physics.movement.Platforms;
import com.gaodynasty.gdynworld.internal.physics.solver.Cut;
import com.gaodynasty.gdynworld.internal.physics.solver.Mirror;
import com.gaodynasty.gdynworld.internal.portal.Door;
import com.gaodynasty.gdynworld.internal.portal.DoorNet;
import com.gaodynasty.gdynworld.internal.portal.Doors;
import com.gaodynasty.gdynworld.internal.portal.Way;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 刚体一半在传送门这边、一半在那边：靠近门面时在出口放一个分身，和本体各占一半质量，速度锁在一起（{@link Mirror}），
 * 各自只有门面前的那一截碰得到东西（{@link Cut}），重力按露出多少分。重心过了门面，两份换个主次，运动不断。
 * 连着别的东西的、装着轮子的、上面坐着人的不过门。
 */
final class Halves {
    /** 提前几秒准备：晚了会先被门后面的墙挡一下。 */
    private static final double AHEAD = 0.12, SLACK = 0.15;

    static final class Half {
        final int twin;
        private final Mirror mirror;
        Door in, out;
        Way way;
        private Colliders.@Nullable Pose placed;
        private Platforms.@Nullable Surface surface;

        /** 门框：比门洞大的过不去。0 是没有；{@code framed} 是照哪扇门摆的。 */
        private int frame;
        private @Nullable Door framed, framedOut;

        private com.gaodynasty.gdynworld.internal.portal.@Nullable Fold fold;

        com.gaodynasty.gdynworld.internal.portal.Fold fold() {
            return fold == null || fold.way() != way ? fold = new com.gaodynasty.gdynworld.internal.portal.Fold(way, new Way(way.out, way.in)) : fold;
        }

        private Half(int twin, Mirror mirror) {
            this.twin = twin;
            this.mirror = mirror;
        }
    }

    private final BuiltinWorld world;
    private final List<BuiltinBody> open = new ArrayList<>();
    private final float[] f = new float[6];
    private final double[] p = new double[3];

    Halves(BuiltinWorld world) {
        this.world = world;
    }

    /** 分身占的地方，算附近有没有生物用。 */
    void each(java.util.function.BiConsumer<BuiltinBody, Half> to) {
        for (BuiltinBody b : open) to.accept(b, b.half);
    }

    /** 分身碰到了：是谁的。 */
    @Nullable BuiltinBody owner(int index) {
        for (BuiltinBody b : open) if (b.half.twin == index) return b;
        return null;
    }

    /** 走完一步：重心过了门面的换主次。 */
    void settle() {
        for (BuiltinBody b : List.copyOf(open)) {
            Half h = b.half;
            if (h == null || h.in.front(b.center()) >= 0) continue;
            if (!h.in.within(b.center(), 0.3)) {   // 从门旁边过去的
                drop(b);
                continue;
            }
            swap(b, h);
        }
    }

    private void swap(BuiltinBody b, Half h) {
        int was = b.index;
        world.solver.watch(was, null);
        boolean framed = h.frame != 0;
        unframe(h);
        world.at(was, null);
        world.at(h.twin, b);
        b.index = h.twin;
        Half now = new Half(was, h.mirror);
        now.in = h.out;
        now.out = h.in;
        now.way = new Way(now.in, now.out);
        if (h.surface != null) h.surface.close();
        b.half = now;
        b.spatialChanged();
        if (framed) frame(b, now);
        b.jumped();
        b.copy(world.p3, f);
        b.ground = Long.MIN_VALUE;
        b.lx = b.ly = b.lz = b.ltx = b.lty = b.ltz = 0;
        PacketDistributor.sendToPlayersInDimension(world.level, new DoorNet.Body(b.net, h.in.id()));
    }

    void drop(BuiltinBody b) {
        world.exits.drop(b);
        Half h = b.half;
        if (h == null) return;
        b.half = null;
        b.spatialChanged();
        open.remove(b);
        unframe(h);
        if (h.surface != null) h.surface.close();
        world.solver.remove(h.mirror);
        world.solver.remove(h.twin);
        if (b.index == 0) return;
        world.solver.cut(b.index, null);
        world.solver.ballast(b.index, 2);
        world.solver.gravityScale(b.index, b.gravityScale);
    }

    /** 交出下一步之前：该分开的分开，不该的收掉，摆好分身。 */
    void update() {
        List<Door> doors = Doors.some ? Doors.all(world.level) : List.of();
        if (doors.isEmpty() && open.isEmpty()) return;
        Doors registry = doors.isEmpty() ? null : Doors.of(world.level);
        List<Door> scratch = doors.size() < 8 ? List.of() : new ArrayList<>();
        for (BuiltinBody b : world.all()) {
            if (b.index == 0 || b.still()) continue;
            Half h = b.half;
            if (h != null) {
                Door in = find(registry, doors, h.in.id()), out = in == null || in.to() != h.out.id() ? null : find(registry, doors, h.out.id());
                boolean moved = in != h.in || out != h.out;
                if (out == null || b.loose() <= 0 || b.world.ridden(b) || moved && in.front(b.center()) < -0.5 || !near(b, in, SLACK)) {
                    drop(b);
                    h = null;
                } else if (moved) {
                    h.in = in;
                    h.out = out;
                    h.way = new Way(in, out);
                } else if (b.sleeping) continue;
            } else if (b.sleeping) continue;
            if (h == null) {
                Door in = pick(b, registry, doors, scratch), out = in == null ? null : find(registry, doors, in.to());
                if (out == null || b.loose() <= 0 || world.ridden(b)) continue;
                h = split(b, in, out);
                if (h == null) continue;
            }
            place(b, h);
        }
    }

    private static @Nullable Door find(Doors registry, List<Door> doors, int id) {
        if (registry != null && doors == registry.list()) return registry.get(id);
        for (Door d : doors) if (d.id() == id) return d;
        return null;
    }

    private static @Nullable Door pick(BuiltinBody b, Doors registry, List<Door> doors, List<Door> scratch) {
        if (registry == null) return null;
        Vec3 center = b.center();
        double reach = b.velocity().length() * AHEAD + 0.05;
        // Bound front <= 2r+t and both in-plane margins <= r+t in any orientation.
        var local = registry.nearby(doors, center, 3*b.radius + 2*reach, scratch);
        for (Door d : local) if (d.to() != 0 && d.front(center) >= 0 && near(b, d, center, reach)) return d;
        return null;
    }

    /** 身子碰到门面了，或者马上要碰到。 */
    static boolean near(BuiltinBody b, Door d, double slack) {
        return near(b, d, b.center(), b.velocity().length() * AHEAD + slack + 0.05);
    }

    private static boolean near(BuiltinBody b, Door d, Vec3 c, double reach) {
        double front = d.front(c);
        if (front > b.radius * 2 + reach || !d.within(c, b.radius + reach)) return false;
        return front < size(b, d.normal().scale(-1)) + reach;
    }

    /** 从重心往这个方向伸出去多远。 */
    static double size(BuiltinBody b, Vec3 way) {
        double out = 0;
        Colliders.Pose pose = b.pose();
        Vec3 c = b.center(), l = pose.local(pose.position().add(way));
        double base = pose.position().subtract(c).dot(way);
        for (var x : b.boxes()) {
            Vec3 a = x.local().position(), s = x.size().scale(0.5);
            double far = a.dot(l) + Math.abs(x.local().rotate(new Vec3(s.x, 0, 0)).dot(l)) + Math.abs(x.local().rotate(new Vec3(0, s.y, 0)).dot(l)) + Math.abs(x.local().rotate(new Vec3(0, 0, s.z)).dot(l));
            out = Math.max(out, base + far);
        }
        return out;
    }

    private @Nullable Half split(BuiltinBody b, Door in, Door out) {
        Way way = new Way(in, out);
        if (!ground(b, way)) return null;   // 那边的区块没加载
        var s = world.solver;
        Vec3 c = way.rigid(b.center());
        int twin = s.add(b.solid, c.x, c.y, c.z);
        s.material(twin, b.friction, b.restitution);
        s.filter(twin, world.bits(b.groups()), world.bits(b.ignores()));
        s.ballast(b.index, 0.5);
        s.ballast(twin, 0.5 * b.heavier());
        var mirror = s.mirror(b.index, twin);
        Half h = new Half(twin, mirror);
        h.in = in;
        h.out = out;
        h.way = way;
        b.half = h;
        b.spatialChanged();
        open.add(b);
        speed(b, b.velocity(), b.spin());
        return h;
    }

    private boolean ground(BuiltinBody b, Way way) {
        Vec3 c = way.rigid(b.center());
        double r = b.radius + b.velocity().length() * 0.1 + 1.5;
        return world.terrain.need(c.x - r, c.y - r, c.z - r, c.x + r, c.y + r, c.z + r);
    }

    /** 速度改了，两份一起改。 */
    void speed(BuiltinBody b, Vec3 v, Vec3 w) {
        Half h = b.half;
        if (h == null) return;
        Vec3 a = h.way.rotate(v), s = h.way.rotate(w);
        world.solver.setVelocity(h.twin, a.x, a.y, a.z, s.x, s.y, s.z);
    }

    private void place(BuiltinBody b, Half h) {
        var s = world.solver;
        var q = h.way.turn;
        int from = h.mirror.a() == b.index ? 1 : -1;
        h.mirror.turn(q.x() * from, q.y() * from, q.z() * from, q.w());
        Vec3 c = h.way.rigid(b.center());
        Colliders.Pose pose = h.way.rigid(b.pose());
        s.position(h.twin, p);
        // 数值误差慢慢攒起来的一点点，摆正；差得很小就别动它
        if (h.placed == null || c.distanceToSqr(p[0], p[1], p[2]) > 1e-8 || Math.abs(pose.rotation().dot(turned(h.twin))) < 1 - 1e-8)
            s.shift(h.twin, c.x, c.y, c.z, (float) pose.x(), (float) pose.y(), (float) pose.z(), (float) pose.w());
        h.placed = pose;
        // 正对着门洞、还没碰到门面的时候把门框摆上；从旁边路过的、门自己挪过来罩住的不管
        if (h.frame != 0 && (h.framed != h.in || h.framedOut != h.out) || h.frame == 0 && h.in.front(b.center()) - size(b, h.in.normal().scale(-1)) > -0.05 && covers(b, h.in)) frame(b, h);
        s.cut(b.index, opening(h, false));
        s.cut(h.twin, cut(h.out, true));
        weigh(b, h.in, h.twin, h.way);
        ground(b, h.way);
        if (h.surface == null) h.surface = Platforms.half(world.level, b.boxes(), pose);
        else h.surface.follow(pose);
    }

    /** 重量一格一格地分：每格看它在门的哪边，重力就按哪边的方向拉。一头重一头轻的会往重的那头歪。 */
    void weigh(BuiltinBody b, Door in, int twin, Way way) {
        Colliders.Pose pose = b.pose();
        Vec3 c = b.center();
        double all = 0, front = 0, x = 0, y = 0, z = 0;
        for (var box : b.boxes()) {
            Vec3 s = box.size();
            int nx = parts(s.x), ny = parts(s.y), nz = parts(s.z);
            double each = s.x * s.y * s.z / (nx * ny * nz), wide = Math.max(s.x / nx, Math.max(s.y / ny, s.z / nz));
            for (int i = 0; i < nx; i++) for (int j = 0; j < ny; j++) for (int k = 0; k < nz; k++) {
                Vec3 at = pose.world(box.local().world(new Vec3(((i + 0.5) / nx - 0.5) * s.x, ((j + 0.5) / ny - 0.5) * s.y, ((k + 0.5) / nz - 0.5) * s.z)));
                double here = each * Math.clamp(0.5 + in.front(at) / wide, 0, 1);   // 正骑在门面上的那格按露出多少分，不跳变
                all += each;
                front += here;
                x += here * (at.x - c.x);
                y += here * (at.y - c.y);
                z += here * (at.z - c.z);
            }
        }
        double part = all > 0 ? front / all : 1;
        var s = world.solver;
        if (twin==0) {
            // With an exit terrain snapshot both halves share a single full-mass body.
            if (all<=0 || part>=1) return;
            Vec3 down=new Vec3(0,-b.gravity()*b.mass()*b.heavier(),0);
            Vec3 difference=new Way(way.out,way.in).rotate(down).subtract(down);
            Vec3 extra=difference.scale(1-part);
            Vec3 torque=new Vec3(x,y,z).scale(-1/all).cross(difference);
            if (extra.lengthSqr()+torque.lengthSqr()>1e-12)
                s.force(b.index,extra.x,extra.y,extra.z,torque.x,torque.y,torque.z);
            return;
        }
        s.gravity(b.index, (float) (b.gravityScale * 2 * part));
        s.gravity(twin, (float) (b.gravityScale * 2 * (1 - part)));
        if (all <= 0) return;
        double pull = -b.gravity() * b.mass() * b.heavier();
        Vec3 arm = new Vec3(x, y, z).scale(1 / all), down = new Vec3(0, pull, 0), near = arm.cross(down), far = way.rotate(arm.scale(-1)).cross(down);
        s.force(b.index, 0, 0, 0, near.x, near.y, near.z);
        s.force(twin, 0, 0, 0, far.x, far.y, far.z);
    }

    private static int parts(double size) {
        return Math.clamp((int) Math.ceil(size), 1, 16);
    }

    private org.joml.Quaterniond turned(int i) {
        world.solver.rotation(i, f);
        return new org.joml.Quaterniond(f[0], f[1], f[2], f[3]);
    }

    private void frame(BuiltinBody b, Half h) {
        unframe(h);
        h.frame = world.solver.frame(b.index, opening(h, false));
        h.framed = h.in;
        h.framedOut = h.out;
    }

    private void unframe(Half h) {
        if (h.frame != 0) world.solver.remove(h.frame);
        h.frame = 0;
    }

    /** 身子在门面上的影子和门洞有没有重叠。 */
    private static boolean covers(BuiltinBody b, Door d) {
        Vec3 off = b.center().subtract(d.at());
        for (int k = 0; k < 2; k++) {
            Vec3 way = k == 0 ? d.side() : d.up();
            double at = off.dot(way), half = (k == 0 ? d.width() : d.height()) / 2 - 0.05;
            if (at - size(b, way.scale(-1)) > half || at + size(b, way) < -half) return false;
        }
        return true;
    }

    /** 两扇门不一样大时，按小的那扇算过不过得去：刚体不跟着变大变小。 */
    private static Cut opening(Half h, boolean whole) {
        return opening(h.in,h.out,whole);
    }

    static Cut opening(Door d, Door o, boolean whole) {
        boolean own = d.width() * d.height() <= o.width() * o.height();
        float[] shape = own ? d.shape() : o.shape().clone();
        if (!own) for (int i = 0; i < shape.length; i += 2) shape[i] = -shape[i];   // 从对面看左右是反的
        return new Cut(array(d.at()), array(d.normal()), array(d.side()), array(d.up()), Math.min(d.width(), o.width()), Math.min(d.height(), o.height()), shape, whole);
    }

    private static Cut cut(Door d, boolean whole) {
        return new Cut(array(d.at()), array(d.normal()), array(d.side()), array(d.up()), d.width(), d.height(), d.shape(), whole);
    }

    static double[] array(Vec3 v) {
        return new double[]{v.x, v.y, v.z};
    }

    /** 脚下是不是分身露出来的那半：换算到本体上的射线。 */
    static Vec3 back(Half h, Vec3 at) {
        return new Way(h.out, h.in).rigid(at);
    }

    static AABB around(BuiltinBody b, Half h) {
        double r = b.radius + 1;
        Vec3 c = h.way.rigid(b.center());
        return new AABB(c.x - r, c.y - r, c.z - r, c.x + r, c.y + r, c.z + r);
    }
}
