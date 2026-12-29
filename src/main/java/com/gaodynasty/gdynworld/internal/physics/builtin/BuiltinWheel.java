package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.physics.backend.Prop;
import com.gaodynasty.gdynworld.internal.physics.solver.Wheel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/** 车轮的设置和这一刻抄出来的状态。跟着脚本走，车身冻住时从求解器里拿掉。 */
final class BuiltinWheel implements Joints.Wheel {
    final BuiltinBody body;
    private final ScriptBase owner;
    private final Vec3 hub;
    private final double radius, width;
    private Wheel wheel;
    private Prop prop;
    private boolean closed;
    // 设置
    private double travel = 0.3, stiffness, damping, inertia, grip = 1, steer, speed, force, brake;
    private float[] curve = {1};
    // 状态
    private double spin, angle, slip, load, press, motorTorque;
    private boolean grounded;
    private BlockPos ground;

    BuiltinWheel(BuiltinBody body, ScriptBase owner, Vec3 hub, double radius, double width) {
        this.body = body;
        this.owner = owner;
        this.hub = hub;
        this.radius = radius;
        this.width = width;
        // 不写的话按四个轮子撑一辆车：压下去三成行程，来回一两下就停
        stiffness = body.mass() / 4 * body.world.solver.gravity * -1 / (travel * 0.35);
        damping = 0.9 * 2 * Math.sqrt(stiffness * body.mass() / 4);
        inertia = 0.004 * body.mass() * radius * radius;
        body.wheels.add(this);
        owner.own(this);
        body.world.later(this::insert);
    }

    /** Only for wheels owned outside a persistent body attachment. */
    void transferTo(BuiltinBody target) {
        var next=new BuiltinWheel(target,owner,hub,radius,width);
        next.travel=travel;
        next.stiffness=stiffness;
        next.damping=damping;
        next.inertia=inertia;
        next.grip=grip;
        next.steer=steer;
        next.speed=speed;
        next.force=force;
        next.brake=brake;
        next.curve=curve.clone();
        next.spin=spin;
        next.angle=angle;
        if (prop!=null) next.prop(prop.block(),prop.model());
    }

    void insert() {
        if (closed || wheel != null || body.index == 0) return;
        // 排队期间车身又走了一刻：按求解器里现在的姿态装
        var solver = body.world.solver;
        double[] c = new double[3];
        float[] q = new float[4];
        solver.position(body.index, c);
        solver.rotation(body.index, q);
        var p = new Colliders.Pose(new Vec3(c[0], c[1], c[2]), q[0], q[1], q[2], q[3]);
        Vec3 at = p.world(hub.subtract(body.cx, body.cy, body.cz)), up = p.rotate(new Vec3(0, 1, 0)), axle = p.rotate(new Vec3(1, 0, 0));
        wheel = body.world.solver.wheel(body.index, at.x, at.y, at.z, up.x, up.y, up.z, axle.x, axle.y, axle.z);
        fill();
        wheel.restoreRotation((float)spin,(float)angle);
    }

    /** 车身从求解器里拿掉时轮子跟着没了。 */
    void lost() {
        wheel = null;
        grounded = false;
        load = slip = 0;
    }

    private void fill() {
        if (wheel == null) return;
        var w = wheel;
        w.radius = (float) radius;
        w.width = (float) width;
        w.travel = (float) travel;
        w.stiffness = (float) stiffness;
        w.damping = (float) damping;
        w.inertia = (float) inertia;
        w.grip = (float) grip;
        w.curve = curve;
        w.steer = (float) Math.toRadians(steer);
        w.speed = (float) (speed / radius);
        w.torque = (float) (force * radius);
        w.brake = (float) (brake * radius);
    }

    private Joints.Wheel changed(boolean size) {
        body.world.later(() -> {
            fill();
            if (wheel == null) return;
            if (size) body.world.solver.resize(wheel);
            body.world.solver.wake(body.index);
        });
        return this;
    }

    private void require(double... values) {
        body.world.thread();
        if (closed) throw new IllegalStateException("Closed wheel");
        for (double v : values) if (!Double.isFinite(v)) throw new IllegalArgumentException("Invalid wheel setting");
    }

    /** 每刻开头抄一次，车身的姿态已经是新的。 */
    void sample() {
        motorTorque = wheel == null ? 0 : wheel.takeMotorTorque();
        if (wheel != null && !body.sleeping) {
            spin = wheel.spin();
            angle = wheel.angle();
            slip = wheel.slip();
            load = wheel.load();
            press = wheel.compression();
            grounded = wheel.ground() >= 0;
            ground = wheel.ground() == 0 ? new BlockPos(wheel.cell[0], wheel.cell[1], wheel.cell[2]) : null;
        }
        if (prop == null) return;
        prop.show(body.simulated());
        if (body.sleeping && prop.settled) return;
        prop.settled = body.sleeping;
        Vec3 at = hub();
        var p = body.pose();
        // 先绕轮轴滚，再绕悬挂方向转向，最后跟车身。右手系里往前滚是绕 +X 正转
        var q = new Quaterniond(p.x(), p.y(), p.z(), p.w()).rotateY(Math.toRadians(steer)).rotateX(angle);
        prop.move(at, q);
    }

    @Override public Joints.Wheel suspension(double travel, double stiffness, double damping) {
        require(travel, stiffness, damping);
        if (!(travel > 0 && stiffness > 0 && damping >= 0)) throw new IllegalArgumentException("Invalid suspension");
        this.travel = travel;
        this.stiffness = stiffness;
        this.damping = damping;
        return changed(true);
    }

    @Override public Joints.Wheel tyre(double grip, DoubleUnaryOperator bySlip) {
        require(grip);
        float[] c = new float[33];
        for (int i = 0; i < c.length; i++) {
            c[i] = (float) bySlip.applyAsDouble(i / 32.0);
            if (!(c[i] >= 0) || c[i] > 100) throw new IllegalArgumentException("Invalid tyre curve");
        }
        this.grip = Math.max(0, grip);
        curve = c;
        return changed(false);
    }

    @Override public Joints.Wheel inertia(double inertia) {
        require(inertia);
        if (!(inertia > 0)) throw new IllegalArgumentException("Invalid wheel inertia");
        this.inertia = inertia;
        return changed(false);
    }

    @Override public Joints.Wheel steer(double degrees) {
        require(degrees);
        if (steer == degrees) return this;
        steer = degrees;
        return changed(false);
    }

    @Override public Joints.Wheel drive(double speed, double force) {
        require(speed, force);
        if (this.speed == speed && this.force == force) return this;   // 没变就不吵醒停着的车
        this.speed = speed;
        this.force = Math.max(0, force);
        return changed(false);
    }

    @Override public Joints.Wheel brake(double force) {
        require(force);
        if (brake == force) return this;
        brake = Math.max(0, force);
        return changed(false);
    }

    @Override public double speed() { return spin * radius; }
    @Override public double slip() { return slip; }
    @Override public double driveTorque() { return motorTorque; }
    @Override public double load() { return load; }
    @Override public double compression() { return press; }
    @Override public boolean grounded() { return grounded; }
    @Override public @Nullable BlockPos ground() { return grounded ? ground : null; }

    @Override public Vec3 hub() {
        return body.pose().world(hub.add(0, press, 0));
    }

    private void prop(@Nullable BlockState block, @Nullable ScriptModel model) {
        require();
        if (prop == null) {
            // 四个盒子转着叠成正八边形，宽度错开一点免得面重合着闪
            List<Colliders.Box> boxes = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                double a = Math.PI / 4 * i / 2;
                boxes.add(new Colliders.Box(new Colliders.Pose(Vec3.ZERO, Math.sin(a), 0, 0, Math.cos(a)),
                        new Vec3(width * (1 - 0.012 * i), 2 * radius * Math.cos(Math.PI / 8), 2 * radius * Math.sin(Math.PI / 8))));
            }
            prop = new Prop(body.level(), new Colliders.Shape(boxes, List.of()), hub(), body.pose());
            body.world.props.add(prop);
        }
        prop.look(block, model);
    }

    @Override public Joints.Wheel look(BlockState block) {
        prop(block, null);
        return this;
    }

    @Override public Joints.Wheel look(ScriptModel model) {
        prop(null, model);
        return this;
    }

    @Override public boolean active() {
        return !closed;
    }

    @Override public void close() {
        if (closed) return;
        body.world.thread();
        closed = true;
        body.wheels.remove(this);
        owner.disown(this);
        if (prop != null) body.world.props.remove(prop);
        body.world.later(() -> {
            if (wheel != null) body.world.solver.remove(wheel);
            wheel = null;
        });
    }
}
