package physics.parts;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Wing;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.List;

/**
 * 螺旋桨：真的在转的桨叶，每一段桨叶就是一小片机翼，推力和阻力按它转多快、迎着风多快、扭了多少角度算出来。
 * 桨叶是能变角度的：飞得越快角度越大，不然快到一定程度就推不动了；角度太大会失速。
 * 发动机拧着桨转，机体受一样大的反扭。打到地上桨会飞掉。
 */
public class PropellerPart extends BodyPart {
    private final Vec3 at, way;
    final double radius, chord;
    final int blades;
    final BlockState look;
    /** 最快转多少（弧度/秒），发动机多大劲。 */
    public double most = 45, torque = 400;
    /** 桨叶迎着气流的角度（弧度），油门满时的。 */
    public double bite = 0.19;
    public double breakForce = 1500, breakTorque = 900;
    final HumPart hum = new HumPart("lordera_creation.builtin:sounds/rotor", 1.6);
    private double throttle, thrust, pitch;
    private boolean fresh = true;
    private Joints.Hinge joint;
    private RigidBody rotor;
    private AutoCloseable air, wash;

    public PropellerPart(Vec3 at, Vec3 way, double radius, int blades, double chord, BlockState look) {
        this.at = at;
        this.way = way.normalize();
        this.radius = radius;
        this.blades = blades;
        this.chord = chord;
        this.look = look;
    }

    @Override public void plan(BodyPlan plan) {
        plan.box(at.subtract(way.scale(0.3)), new Vec3(0.5, 0.5, 0.5), 0.5);
    }

    /** 桨叶是 +Z 朝前摆的。 */
    private Colliders.Shape shape() {
        List<Colliders.Box> out = new ArrayList<>();
        out.add(new Colliders.Box(new Colliders.Pose(Vec3.ZERO), new Vec3(0.35, 0.35, 0.3)));
        for (int i = 0; i < blades; i++) {
            var turn = new Quaterniond().rotationZ(Math.PI * 2 * i / blades);
            var mid = turn.transform(new org.joml.Vector3d(0, radius / 2 + 0.05, 0));
            out.add(new Colliders.Box(new Colliders.Pose(new Vec3(mid.x, mid.y, mid.z), turn.rotateY(0.45)), new Vec3(chord, radius - 0.1, 0.07)));
        }
        return new Colliders.Shape(out);
    }

    @Override public void attach(RigidBody body) {
        rotor = child(() -> Bodies.create(script(), body.level(), shape()).at(body.pose().world(at))
                .rotation(body.orientation(new Quaterniond()).mul(new Quaterniond().rotationTo(0, 0, 1, way.x, way.y, way.z)))
                .velocity(body.velocityAt(body.pose().world(at)), body.spin()).mass(0.35 * blades).look(look).keep(body.tag()).spawn());
        if (rotor == null) return;
        rotor.drag(0);   // 桨叶的力在下面自己算
        joint = Joints.between(body, rotor) instanceof Joints.Hinge h ? h : Joints.hinge(script(), body, rotor, body.pose().world(at), body.pose().rotate(way));
        joint.breakAt(breakForce, breakTorque).onBreak(this::off);
        air = script().own(Physics.attach(rotor, (b, out) -> {
            double[] f = blow();
            Vec3 w = this.body().pose().rotate(way);
            out.force(rotor.center(), w.scale(f[0]));
            out.torque(w.scale(f[1]));
        }));
        wash = Physics.wind(script(), body.level(), () -> {
            Vec3 p = rotor.center();
            return new AABB(p, p.subtract(this.body().pose().rotate(way).scale(Math.signum(thrust) * radius * 8))).inflate(radius);
        }, this::wash);
        throttle(throttle);
    }

    /** 桨后面的风：推力越大吹得越快，越远越散。吹到尾翼上，停着也打得动舵。 */
    private Vec3 wash(Vec3 at) {
        if (Math.abs(thrust) < 0.01) return Vec3.ZERO;
        Vec3 p = rotor.center(), w = body().pose().rotate(way).scale(-Math.signum(thrust)), d = at.subtract(p);
        double along = d.dot(w), off = d.subtract(w.scale(along)).length() / radius;
        if (along < 0.4 || along > radius * 8 || off > 1) return Vec3.ZERO;
        double fast = Math.sqrt(2 * Math.abs(thrust) / Math.max(1e-6, Wing.air(rotor.level(), p.y) * Math.PI * radius * radius));
        return w.scale(Math.min(60, fast) * (1 - along / (radius * 8)) * (1 - 0.5 * off * off));
    }

    /** 连不住了没有。别的脚本把连接拆了也算掉了。 */
    private boolean gone() {
        if (joint != null && !joint.active()) off();
        return joint == null;
    }

    /** 推力和绕轴的力矩。把桨叶分四段，每段按机翼算。 */
    private double[] blow() {
        Vec3 p = rotor.center(), w = body().pose().rotate(way);
        double spin = rotor.spin().subtract(body().spin()).dot(w), into = rotor.velocity().subtract(Physics.wind(rotor.level(), p)).dot(w);
        double air = Wing.air(rotor.level(), p.y), t = 0, q = 0, sign = Math.signum(spin);
        thrust = 0;
        if (Math.abs(spin) < 0.5) return new double[]{0, 0};
        double mid = radius * 0.75, want = Math.atan2(into, Math.abs(spin) * mid) + bite * Math.signum(throttle);
        pitch = fresh ? want : pitch + Math.clamp(want - pitch, -0.03, 0.03);   // 变角度要一点时间
        fresh = false;
        double twist = Math.tan(Math.clamp(pitch, -1.2, 1.2)) * mid;
        int n = 4;
        double from = radius * 0.2, step = (radius - from) / n;
        for (int i = 0; i < n; i++) {
            double r = from + (i + 0.5) * step, flow = Math.atan2(into, Math.abs(spin) * r), bite = Math.atan2(twist, r) - flow;
            double v2 = into * into + spin * spin * r * r, push = 0.5 * air * v2 * chord * step * blades;
            var f = Wing.foil(bite, radius / chord);
            double lift = push * f.lift() * Math.signum(bite), drag = push * f.drag();
            t += lift * Math.cos(flow) - drag * Math.sin(flow);
            q += (lift * Math.sin(flow) + drag * Math.cos(flow)) * r;
        }
        thrust = t;
        return new double[]{t, -sign * q};
    }

    /** -1～1，负的往后推。 */
    public void throttle(double t) {
        double was = throttle;
        throttle = Math.clamp(t, -1, 1);
        if (gone()) return;
        if (throttle == 0) joint.release();
        else if (was != throttle || t == 1) joint.motor(Math.toDegrees(most) * (0.3 + 0.7 * Math.abs(throttle)), torque * Math.abs(throttle));
    }

    public double throttle() {
        return throttle;
    }

    /** 上一刻真的推了多大力。 */
    public double thrust() {
        return gone() ? 0 : thrust;
    }

    public RigidBody rotor() {
        return rotor;
    }

    public boolean on() {
        return !gone();
    }

    @Update(interval = 1)
    public void sound(RigidBody body) {
        boolean on = !gone();
        double spin = on ? Math.abs(rotor.spin().subtract(body.spin()).dot(body.pose().rotate(way))) / most : 0;
        hum.run(on && (throttle != 0 || spin > 0.1), spin, Math.abs(throttle));
    }

    private void off() {
        joint = null;
        try {
            air.close();
            wash.close();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        rotor.drag(1);
        Vec3 p = rotor.position();
        rotor.level().playSound(null, p.x, p.y, p.z, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.8F, 1.4F);
        abandon();
    }
}
