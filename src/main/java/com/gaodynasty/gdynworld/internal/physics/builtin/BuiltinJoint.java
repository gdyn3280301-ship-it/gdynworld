package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.solver.Hinge;
import com.gaodynasty.gdynworld.internal.physics.solver.Joint;
import com.gaodynasty.gdynworld.internal.physics.solver.SixAxis;
import com.gaodynasty.gdynworld.internal.physics.solver.World;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** 连接的设置都记在这里，拿掉再装回求解器时重新填。 */
abstract class BuiltinJoint implements Joints.Joint {
    /** 一个放开的方向的设置。单位和求解器一样（弧度、格）。 */
    static final class Setting {
        boolean free, limited, spring, motor;
        double lower, upper, target, stiffness, damping, pull, speed, most;
        /** 弹簧曲线，前两个数是范围，null 是直的。 */
        float[] curve;

        void fill(Joint.Drive d) {
            d.limited = limited;
            d.lower = (float) lower;
            d.upper = (float) upper;
            d.spring = spring;
            d.direct = true;
            d.stiffness = (float) stiffness;
            d.drag = (float) damping;
            d.target = (float) target;
            d.curve = curve == null ? null : java.util.Arrays.copyOfRange(curve, 2, curve.length);
            if (curve != null) {
                d.from = curve[0];
                d.to = curve[1];
            }
            d.motor = motor;
            d.speed = (float) speed;
            d.most = (float) (motor ? most : pull);
        }

        void limits(double min, double max) {
            if (!(min <= max)) throw new IllegalArgumentException("Invalid joint limits");
            free = true;
            limited = min > Double.NEGATIVE_INFINITY || max < Double.POSITIVE_INFINITY;
            lower = Math.max(min, -1e9);
            upper = Math.min(max, 1e9);
        }

        void spring(double target, double stiffness, double damping, double most) {
            if (!(stiffness >= 0 && damping >= 0 && most > 0) || !Double.isFinite(target + stiffness + damping + most)) throw new IllegalArgumentException("Invalid joint spring");
            free = spring = true;
            motor = false;
            curve = null;
            this.target = target;
            this.stiffness = stiffness;
            this.damping = damping;
            pull = most;
        }

        /** {@code unit}：曲线的横坐标 1 是这边的几（度换弧度）。 */
        void spring(double from, double to, java.util.function.DoubleUnaryOperator force, double damping, double unit) {
            if (!(to - from > 1e-6 && damping >= 0) || !Double.isFinite(from + to + damping)) throw new IllegalArgumentException("Invalid spring curve");
            float[] c = new float[SAMPLES + 3];
            c[0] = (float) (from * unit);
            c[1] = (float) (to * unit);
            for (int i = 0; i <= SAMPLES; i++) {
                double f = force.applyAsDouble(from + (to - from) * i / SAMPLES);
                if (!Double.isFinite(f)) throw new IllegalArgumentException("Invalid spring force");
                c[i + 2] = (float) f;
            }
            free = spring = true;
            motor = false;
            curve = c;
            this.damping = damping;
            pull = 1e12;
        }

        private static final int SAMPLES = 64;

        void motor(double speed, double most) {
            if (!(most > 0) || !Double.isFinite(speed + most)) throw new IllegalArgumentException("Invalid joint motor");
            free = motor = true;
            spring = false;
            this.speed = speed;
            this.most = most;
        }

        CompoundTag save() {
            var t = new CompoundTag();
            t.putByte("on", (byte) ((limited ? 1 : 0) | (spring ? 2 : 0) | (motor ? 4 : 0) | (free ? 8 : 0)));
            double[] n = {lower, upper, target, stiffness, damping, pull, speed, most};
            long[] l = new long[n.length];
            for (int i = 0; i < n.length; i++) l[i] = Double.doubleToRawLongBits(n[i]);
            t.putLongArray("set", l);
            if (curve != null) t.putIntArray("curve", bits(curve));
            return t;
        }

        void load(CompoundTag t) {
            byte on = t.getByte("on");
            limited = (on & 1) != 0;
            spring = (on & 2) != 0;
            motor = (on & 4) != 0;
            free = (on & 8) != 0;
            if (t.contains("curve")) curve = floats(t.getIntArray("curve"), SAMPLES + 3);
            long[] l = t.getLongArray("set");
            if (l.length != 8) return;
            double[] n = new double[8];
            for (int i = 0; i < 8; i++) n[i] = Double.longBitsToDouble(l[i]);
            lower = n[0]; upper = n[1]; target = n[2]; stiffness = n[3]; damping = n[4]; pull = n[5]; speed = n[6]; most = n[7];
        }
    }

    final BuiltinWorld world;
    final BuiltinBody a;
    /** null = 装在世界上。 */
    final @Nullable BuiltinBody b;
    /** 两头的安装点，和三根轴的朝向（绳子、齿轮不用）。 */
    final Vec3 onA, onB;
    final float[] frame;
    final Setting[] settings;
    /** 两头都存档时是 null，归世界。 */
    @Nullable ScriptBase owner;
    boolean closed;
    float[] frames;
    Joint joint;
    double force, torque;
    private double pulling, twisting;
    private boolean watched;
    private Runnable onBreak;

    BuiltinJoint(BuiltinWorld world, @Nullable ScriptBase owner, BuiltinBody a, @Nullable BuiltinBody b, Vec3 onA, Vec3 onB, float[] frame, int axes) {
        this.world = world;
        this.owner = owner;
        this.a = a;
        this.b = b;
        this.onA = onA;
        this.onB = onB;
        this.frame = frame;
        settings = new Setting[axes];
        for (int i = 0; i < axes; i++) settings[i] = new Setting();
        frames = new float[14];
        mount(a, onA, frame, 0);
        mount(b, onB, frame, 7);
        a.joints.add(this);
        if (b != null) b.joints.add(this);
        if (owner != null) owner.own(this);
        world.joints++;
        if(kept()) world.saves.setDirty();
    }

    /** 记成物体自己的坐标：装在哪（相对质心）、三根轴的朝向。装在世界上的就是那一点本身。 */
    private void mount(@Nullable BuiltinBody body, Vec3 at, float @Nullable [] frame, int o) {
        var f = frame == null ? new org.joml.Quaterniond() : new org.joml.Quaterniond(frame[0], frame[1], frame[2], frame[3]);
        if (body != null) {
            var turn = body.orientation(new org.joml.Quaterniond()).conjugate();
            Vec3 d = at.subtract(body.center());
            var v = turn.transform(new org.joml.Vector3d(d.x, d.y, d.z));
            frames[o] = (float) v.x;
            frames[o + 1] = (float) v.y;
            frames[o + 2] = (float) v.z;
            f = turn.mul(f);
        }
        frames[o + 3] = (float) f.x;
        frames[o + 4] = (float) f.y;
        frames[o + 5] = (float) f.z;
        frames[o + 6] = (float) f.w;
    }

    /** 物体的质心在自己坐标里挪了 d，记着的位置跟着换。 */
    void shift(BuiltinBody body, Vec3 d) {
        int o = body == a ? 0 : 7;
        frames[o] -= (float) d.x;
        frames[o + 1] -= (float) d.y;
        frames[o + 2] -= (float) d.z;
    }

    /** 齿轮记的不是点，是轴的方向。 */
    final void aim(BuiltinBody body, Vec3 axis, int o) {
        var v = body.orientation(new org.joml.Quaterniond()).conjugate().transform(new org.joml.Vector3d(axis.x, axis.y, axis.z));
        float[] f = {(float) v.x, (float) v.y, (float) v.z, 0, 0, 0, 1};
        System.arraycopy(f, 0, frames, o, 7);
    }

    @Override public abstract String kind();

    abstract Joint build(World solver, int a, int b);

    abstract void fill(Joint joint);

    /** 抄出现在的角度、长度。 */
    abstract void sample(World solver);

    boolean kept() {
        return !a.tag().isEmpty() && (b == null || !b.tag().isEmpty());
    }

    /** 两头都在求解器里才装得上。 */
    final void insert() {
        if (closed || joint != null || a.index == 0 || b != null && b.index == 0) return;
        joint = build(world.solver, a.index, b == null ? 0 : b.index);
        seat();
        refill();
    }

    /** 排队期间物体又走了一刻，安装位置用当时记下的。 */
    void seat() {
        world.solver.frames(joint, frames);
    }

    /** 装的那一点（相对质心）现在在哪。 */
    private Vec3 spot(@Nullable BuiltinBody body, int o, Vec3 ground) {
        return body == null ? ground : body.center().add(body.pose().rotate(new Vec3(frames[o], frames[o + 1], frames[o + 2])));
    }

    @Override public Vec3 at() {
        return spot(a, 0, onA);
    }

    @Override public Vec3 atSecond() {
        return spot(b, 7, onB);
    }

    @Override public Vec3 axis() {
        float x = frames[3], y = frames[4], z = frames[5], w = frames[6];
        return a.pose().rotate(new Vec3(1 - 2 * (y * y + z * z), 2 * (x * y + w * z), 2 * (x * z - w * y)));
    }

    private CompoundTag data;

    @Override public final CompoundTag data() {
        if (data == null) data = new CompoundTag();
        return data;
    }

    final void extract() {
        if (joint != null) world.solver.remove(joint);
        joint = null;
    }

    private void refill() {
        if (joint == null) return;
        fill(joint);
        joint.breakForce = (float) force;
        joint.breakTorque = (float) torque;
        joint.watched = watched;
    }

    /** 取回上一刻的受力。 */
    final void load() {
        pulling = joint.peakForce;
        twisting = joint.peakTorque;
        joint.peakForce = joint.peakTorque = 0;
    }

    private void watch() {
        if (watched || closed) return;
        watched = true;
        changed();
    }

    @Override public final double force() {
        watch();
        return pulling;
    }

    @Override public final double torque() {
        watch();
        return twisting;
    }

    final void changed() {
        if(kept()) world.saves.setDirty();
        world.later(() -> {
            refill();
            if (joint != null) world.solver.wake(a.index);
        });
    }

    final void require() {
        a.world.thread();
        if (closed) throw new IllegalStateException("Closed joint");
    }

    @Override public final RigidBody first() {
        return a;
    }

    @Override public final @Nullable RigidBody second() {
        return b;
    }

    @Override public final Joints.Joint breakAt(double force, double torque) {
        require();
        if (!(force >= 0 && torque >= 0)) throw new IllegalArgumentException("Invalid break threshold");
        this.force = force;
        this.torque = torque;
        changed();
        return this;
    }

    @Override public final Joints.Joint onBreak(Runnable action) {
        onBreak = action;
        return this;
    }

    /** 回调的脚本换掉了。 */
    final void purge(java.util.function.Predicate<Class<?>> gone) {
        if (onBreak != null && gone.test(onBreak.getClass())) onBreak = null;
        if (owner != null && gone.test(owner.getClass())) close();
    }

    /** 求解器说断了。 */
    void broke() {
        joint = null;
        close();
        lost();
    }

    /** 告诉脚本连不住了。 */
    final void lost() {
        if (onBreak != null) try {
            onBreak.run();
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().error("Joint break callback failed", t);
        }
    }

    @Override public final boolean active() {
        return !closed;
    }

    @Override public final void close() {
        if (closed) return;
        world.thread();
        closed = true;
        a.joints.remove(this);
        if (b != null) b.joints.remove(this);
        if (owner != null) owner.disown(this);
        owner = null;
        world.joints--;
        if(kept()) world.saves.setDirty();
        world.later(this::extract);
    }

    // ---- 四种 ----

    static final class Turn extends BuiltinJoint implements Joints.Hinge {
        private double angle;

        Turn(BuiltinWorld world, @Nullable ScriptBase owner, BuiltinBody a, @Nullable BuiltinBody b, Vec3 pivot, float[] frame) {
            super(world, owner, a, b, pivot, pivot, frame, 1);
        }

        @Override public String kind() { return "hinge"; }

        @Override Joint build(World solver, int a, int b) {
            // 铰链的轴就是第一根轴
            float x = frame[0], y = frame[1], z = frame[2], w = frame[3];
            return solver.hinge(a, b, onA.x, onA.y, onA.z, 1 - 2 * (y * y + z * z), 2 * (x * y + w * z), 2 * (x * z - w * y));
        }

        @Override void fill(Joint j) {
            settings[0].fill(((Hinge) j).turn);
        }

        @Override void sample(World solver) {
            angle = ((Hinge) joint).angle(solver);
        }

        @Override public Joints.Hinge limits(double min, double max) {
            require();
            if (!(min >= -180 && min <= max && max <= 180)) throw new IllegalArgumentException("Invalid hinge limits");
            settings[0].limits(min > -180 || max < 180 ? Math.toRadians(min) : Double.NEGATIVE_INFINITY, min > -180 || max < 180 ? Math.toRadians(max) : Double.POSITIVE_INFINITY);
            changed();
            return this;
        }

        @Override public Joints.Hinge servo(double degrees, double stiffness, double damping, double maxTorque) {
            require();
            if (!(Math.abs(degrees) <= 180)) throw new IllegalArgumentException("Invalid hinge servo");
            settings[0].spring(Math.toRadians(degrees), stiffness, damping, maxTorque);
            changed();
            return this;
        }

        @Override public Joints.Hinge spring(double from, double to, java.util.function.DoubleUnaryOperator torque, double damping) {
            require();
            settings[0].spring(from, to, torque, damping, Math.PI / 180);
            changed();
            return this;
        }

        @Override public Joints.Hinge motor(double degreesPerSecond, double maxTorque) {
            require();
            settings[0].motor(Math.toRadians(degreesPerSecond), maxTorque);
            changed();
            return this;
        }

        @Override public Joints.Hinge release() {
            require();
            settings[0].motor = settings[0].spring = false;
            changed();
            return this;
        }

        @Override public double angle() {
            return Math.toDegrees(angle);
        }
    }

    static final class Six extends BuiltinJoint implements Joints.Custom {
        private final double[] at = new double[6];

        Six(BuiltinWorld world, @Nullable ScriptBase owner, BuiltinBody a, @Nullable BuiltinBody b, Vec3 pivot, float[] frame) {
            super(world, owner, a, b, pivot, pivot, frame, 6);
        }

        @Override public String kind() { return "custom"; }

        @Override Joint build(World solver, int a, int b) {
            return solver.six(a, b, onA.x, onA.y, onA.z, frame);
        }

        @Override void fill(Joint j) {
            for (int i = 0; i < 6; i++) {
                if (settings[i].free) settings[i].fill(((SixAxis) j).free(i));
                else ((SixAxis) j).lock(i);
            }
        }

        @Override void sample(World solver) {
            ((SixAxis) joint).values(solver, at);
        }

        private static double in(Joints.Axis axis, double v) {
            return axis.turns() ? Math.toRadians(v) : v;
        }

        @Override public Joints.Custom free(Joints.Axis... axes) {
            require();
            for (var x : axes) settings[x.ordinal()].free = true;
            changed();
            return this;
        }

        @Override public Joints.Custom lock(Joints.Axis... axes) {
            require();
            for (var x : axes) settings[x.ordinal()] = new Setting();
            changed();
            return this;
        }

        @Override public Joints.Custom limits(Joints.Axis axis, double min, double max) {
            require();
            settings[axis.ordinal()].limits(in(axis, min), in(axis, max));
            changed();
            return this;
        }

        @Override public Joints.Custom spring(Joints.Axis axis, double target, double stiffness, double damping, double most) {
            require();
            settings[axis.ordinal()].spring(in(axis, target), stiffness, damping, most);
            changed();
            return this;
        }

        @Override public Joints.Custom spring(Joints.Axis axis, double from, double to, java.util.function.DoubleUnaryOperator force, double damping) {
            require();
            settings[axis.ordinal()].spring(from, to, force, damping, axis.turns() ? Math.PI / 180 : 1);
            changed();
            return this;
        }

        @Override public Joints.Custom motor(Joints.Axis axis, double speed, double most) {
            require();
            settings[axis.ordinal()].motor(in(axis, speed), most);
            changed();
            return this;
        }

        @Override public Joints.Custom release(Joints.Axis axis) {
            require();
            settings[axis.ordinal()].motor = settings[axis.ordinal()].spring = false;
            changed();
            return this;
        }

        @Override public double value(Joints.Axis axis) {
            double v = at[axis.ordinal()];
            return axis.turns() ? Math.toDegrees(v) : v;
        }
    }

    static final class Line extends BuiltinJoint implements Joints.Rope {
        private double length;

        Line(BuiltinWorld world, @Nullable ScriptBase owner, BuiltinBody a, @Nullable BuiltinBody b, Vec3 onA, Vec3 onB) {
            super(world, owner, a, b, onA, onB, null, 1);
            length = onA.distanceTo(onB);
            settings[0].limits(0, length);
        }

        @Override public String kind() { return "rope"; }

        @Override Joint build(World solver, int a, int b) {
            return solver.rope(a, b, onA.x, onA.y, onA.z, onB.x, onB.y, onB.z);
        }

        @Override void fill(Joint j) {
            settings[0].fill(((com.gaodynasty.gdynworld.internal.physics.solver.Rope) j).length);
        }

        @Override void sample(World solver) {
            length = ((com.gaodynasty.gdynworld.internal.physics.solver.Rope) joint).length(solver);
        }

        @Override public Joints.Rope range(double min, double max) {
            require();
            if (!(min >= 0)) throw new IllegalArgumentException("Invalid rope length");
            settings[0].limits(min, max);
            changed();
            return this;
        }

        @Override public Joints.Rope spring(double length, double stiffness, double damping, double most) {
            require();
            settings[0].spring(length, stiffness, damping, most);
            settings[0].limited = false;
            changed();
            return this;
        }

        @Override public Joints.Rope spring(double from, double to, java.util.function.DoubleUnaryOperator force, double damping) {
            require();
            settings[0].spring(from, to, force, damping, 1);
            settings[0].limited = false;
            changed();
            return this;
        }

        @Override public Joints.Rope motor(double speed, double most) {
            require();
            settings[0].motor(speed, most);
            changed();
            return this;
        }

        @Override public Joints.Rope release() {
            require();
            settings[0].motor = settings[0].spring = false;
            changed();
            return this;
        }

        @Override public double length() {
            return length;
        }
    }

    static final class Teeth extends BuiltinJoint implements Joints.Gear {
        final Joints.Motion moveA, moveB;
        final double ratioA, ratioB;
        private double most;

        Teeth(BuiltinWorld world, @Nullable ScriptBase owner, BuiltinBody a, BuiltinBody b, Joints.Motion moveA, double ratioA, Joints.Motion moveB, double ratioB) {
            super(world, owner, a, b, Vec3.ZERO, Vec3.ZERO, null, 0);
            this.moveA = moveA;
            this.moveB = moveB;
            this.ratioA = ratioA;
            this.ratioB = ratioB;
            aim(a, moveA.axis(), 0);
            aim(b, moveB.axis(), 7);
        }

        @Override void shift(BuiltinBody body, Vec3 d) {}

        @Override public Vec3 at() { return a.center(); }
        @Override public Vec3 atSecond() { return b.center(); }
        @Override public Vec3 axis() { return a.pose().rotate(new Vec3(super.frames[0], super.frames[1], super.frames[2])); }

        @Override public String kind() { return "gear"; }

        @Override Joint build(World solver, int a, int b) {
            Vec3 x = moveA.axis(), y = moveB.axis();
            return solver.gear(a, b, moveA.slides(), x.x, x.y, x.z, ratioA, moveB.slides(), y.x, y.y, y.z, ratioB);
        }

        @Override void fill(Joint j) {
            ((com.gaodynasty.gdynworld.internal.physics.solver.Gear) j).most = (float) most;
        }

        @Override void sample(World solver) {}

        @Override public Joints.Gear slipAt(double force) {
            require();
            if (!(force >= 0)) throw new IllegalArgumentException("Invalid gear slip force");
            most = force;
            changed();
            return this;
        }
    }

    /** 沿曲线滑。a 是车；求解器里反过来，轨道在前。 */
    static final class Run extends BuiltinJoint implements Joints.Rail {
        final com.gaodynasty.gdynworld.api.physics.Curve curve;
        private Joints.Grip grip = Joints.Grip.ROLL;
        private final double[] at = new double[7];
        private java.util.function.Consumer<Boolean> onLeave;

        /** {@code curve} 用轨道那头自己的坐标：铺在世界上的以 {@code origin} 为原点。 */
        Run(BuiltinWorld world, @Nullable ScriptBase owner, BuiltinBody a, @Nullable BuiltinBody b, Vec3 onA, Vec3 origin, float[] frame, com.gaodynasty.gdynworld.api.physics.Curve curve) {
            super(world, owner, a, b, onA, origin, frame, 1);
            this.curve = curve;
            settings[0].free = true;
            var home = home();
            at[0] = curve.nearest(home.local(onA));
        }

        private com.gaodynasty.gdynworld.api.physics.Colliders.Pose home() {
            return b == null ? new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(onB) : b.pose();
        }

        @Override public String kind() { return "rail"; }

        /** 轨道那头记的是曲线，不是安装点。 */
        @Override void shift(BuiltinBody body, Vec3 d) {
            if (body == a) super.shift(body, d);
            else changed();
        }

        @Override Joint build(World solver, int a, int b) {
            return solver.track(b, a, route(curve), onB.x, onB.y, onB.z, onA.x, onA.y, onA.z, frame);
        }

        private static com.gaodynasty.gdynworld.internal.physics.solver.Route route(com.gaodynasty.gdynworld.api.physics.Curve c) {
            var q = new org.joml.Quaternionf();
            return new com.gaodynasty.gdynworld.internal.physics.solver.Route() {
                @Override public double length() { return c.length(); }
                @Override public boolean loop() { return c.loop(); }
                @Override public double follow(double[] p, double s) { return c.follow(new Vec3(p[0], p[1], p[2]), s); }

                @Override public void at(double s, double[] out) {
                    Vec3 p = c.at(s);
                    out[0] = p.x;
                    out[1] = p.y;
                    out[2] = p.z;
                }

                @Override public void turn(double s, float[] out) {
                    c.turn(s, q);
                    out[0] = q.x;
                    out[1] = q.y;
                    out[2] = q.z;
                    out[3] = q.w;
                }
            };
        }

        @Override void seat() {
            float[] f = new float[14];
            f[6] = 1;
            System.arraycopy(frames, 0, f, 7, 7);
            world.solver.frames(joint, f);
            offset((com.gaodynasty.gdynworld.internal.physics.solver.Track) joint);
            world.solver.seat((com.gaodynasty.gdynworld.internal.physics.solver.Track) joint, at[0]);
        }

        private void offset(com.gaodynasty.gdynworld.internal.physics.solver.Track t) {
            if (b == null) return;
            t.ox = -b.cx;
            t.oy = -b.cy;
            t.oz = -b.cz;
        }

        @Override void fill(Joint j) {
            var t = (com.gaodynasty.gdynworld.internal.physics.solver.Track) j;
            offset(t);
            settings[0].fill(t.free(0));
            for (int i = 3; i < 6; i++) {
                if (grip == Joints.Grip.ALIGN || grip == Joints.Grip.ROLL && i == 3) t.lock(i);
                else t.free(i);
            }
        }

        @Override void sample(World solver) {
            ((SixAxis) joint).values(solver, at);
        }

        @Override void broke() {
            int left = ((com.gaodynasty.gdynworld.internal.physics.solver.Track) joint).left;
            if (left == 0 || onLeave == null) {
                super.broke();
                return;
            }
            joint = null;
            close();
            try {
                onLeave.accept(left > 0);
            } catch (Throwable t) {
                com.mojang.logging.LogUtils.getLogger().error("Rail callback failed", t);
            }
        }

        @Override public com.gaodynasty.gdynworld.api.physics.Curve curve() { return curve.moved(home()); }

        @Override public Vec3 atSecond() {
            return home().world(curve.at(at[0]));
        }

        @Override public Joints.Rail grip(Joints.Grip g) {
            require();
            grip = java.util.Objects.requireNonNull(g);
            changed();
            return this;
        }

        @Override public Joints.Rail motor(double speed, double most) {
            require();
            var s = settings[0];
            if (s.motor && s.speed == speed && s.most == most) return this;   // 每刻都写一样的，别老叫醒它
            s.motor(speed, most);
            changed();
            return this;
        }

        @Override public Joints.Rail spring(double target, double stiffness, double damping, double most) {
            require();
            settings[0].spring(target, stiffness, damping, most);
            changed();
            return this;
        }

        @Override public Joints.Rail limits(double min, double max) {
            require();
            settings[0].limits(min, max);
            changed();
            return this;
        }

        @Override public Joints.Rail release() {
            require();
            if (!settings[0].motor && !settings[0].spring) return this;
            settings[0].motor = settings[0].spring = false;
            changed();
            return this;
        }

        @Override public double position() { return at[0]; }
        @Override public double speed() { return a.asleep() ? 0 : at[6]; }

        @Override public Joints.Rail onLeave(java.util.function.Consumer<Boolean> action) {
            onLeave = action;
            return this;
        }
    }

    // ---- 存档 ----

    final CompoundTag save() {
        var t = new CompoundTag();
        t.putString("kind", kind());
        t.putUUID("a", a.id());
        if (b != null) t.putUUID("b", b.id());
        BodySaves.vec(t, "onA", onA);
        BodySaves.vec(t, "onB", onB);
        if (frame != null) t.putIntArray("frame", bits(frame));
        t.putIntArray("frames", bits(frames));
        for (int i = 0; i < settings.length; i++) t.put("axis" + i, settings[i].save());
        t.putDouble("force", force);
        t.putDouble("torque", torque);
        if (data != null && !data.isEmpty()) t.put("data", data.copy());
        if (this instanceof Run r) {
            t.put("curve", r.curve.save());
            t.putString("grip", r.grip.name());
            t.putDouble("s", r.at[0]);
        }
        if (this instanceof Teeth g) {
            BodySaves.vec(t, "axisA", g.moveA.axis());
            BodySaves.vec(t, "axisB", g.moveB.axis());
            t.putBoolean("slideA", g.moveA.slides());
            t.putBoolean("slideB", g.moveB.slides());
            t.putDouble("ratioA", g.ratioA);
            t.putDouble("ratioB", g.ratioB);
            t.putDouble("slip", g.most);
        }
        return t;
    }

    // The two mounted frames are body-local. Rotate only the world-space constructor inputs.
    static void rotateSaved(CompoundTag tag, com.gaodynasty.gdynworld.internal.portal.Way way) {
        float[] frame = floats(tag.getIntArray("frame"),4);
        if (frame != null) {
            var q = new org.joml.Quaterniond(way.turn).mul(new org.joml.Quaterniond(frame[0],frame[1],frame[2],frame[3]));
            tag.putIntArray("frame",bits(new float[]{(float)q.x,(float)q.y,(float)q.z,(float)q.w}));
        }
        if ("gear".equals(tag.getString("kind"))) {
            BodySaves.vec(tag,"axisA",way.rotate(BodySaves.vec(tag,"axisA")));
            BodySaves.vec(tag,"axisB",way.rotate(BodySaves.vec(tag,"axisB")));
        }
    }

    static void load(BuiltinWorld world, CompoundTag t, BuiltinBody a, @Nullable BuiltinBody b) {
        Vec3 onA = BodySaves.vec(t, "onA"), onB = BodySaves.vec(t, "onB");
        float[] frame = floats(t.getIntArray("frame"), 4);
        BuiltinJoint j = switch (t.getString("kind")) {
            case "hinge" -> new Turn(world, null, a, b, onA, frame);
            case "custom" -> new Six(world, null, a, b, onA, frame);
            case "rope" -> new Line(world, null, a, b, onA, onB);
            case "gear" -> {
                var g = new Teeth(world, null, a, b, new Joints.Motion(BodySaves.vec(t, "axisA"), t.getBoolean("slideA")), t.getDouble("ratioA"),
                        new Joints.Motion(BodySaves.vec(t, "axisB"), t.getBoolean("slideB")), t.getDouble("ratioB"));
                g.most = t.getDouble("slip");
                yield g;
            }
            case "rail" -> {
                var r = new Run(world, null, a, b, onA, onB, frame, com.gaodynasty.gdynworld.api.physics.Curve.load(t.getCompound("curve")));
                r.grip = Joints.Grip.valueOf(t.getString("grip"));
                r.at[0] = t.getDouble("s");
                yield r;
            }
            default -> null;
        };
        if (j == null) return;
        if (t.contains("data")) j.data = t.getCompound("data");
        float[] at = floats(t.getIntArray("frames"), 14);
        if (at != null) j.frames = at;
        for (int i = 0; i < j.settings.length; i++) if (t.contains("axis" + i, Tag.TAG_COMPOUND)) j.settings[i].load(t.getCompound("axis" + i));
        j.force = t.getDouble("force");
        j.torque = t.getDouble("torque");
    }

    private static int[] bits(float[] f) {
        int[] out = new int[f.length];
        for (int i = 0; i < f.length; i++) out[i] = Float.floatToRawIntBits(f[i]);
        return out;
    }

    private static float @Nullable [] floats(int[] v, int n) {
        if (v.length != n) return null;
        float[] out = new float[n];
        for (int i = 0; i < n; i++) out[i] = Float.intBitsToFloat(v[i]);
        return out;
    }
}
