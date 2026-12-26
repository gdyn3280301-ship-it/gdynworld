package physics.parts;

import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.world.phys.Vec3;

/**
 * 装在 {@link BearingPart} 上的线圈。转多快发多少电压（E = K·ω），电流 I = (E - 外加电压) / 总电阻，反过来拖住转轴的力矩是 K·I。
 * 拖慢转轴少掉的功率正好等于负载用掉的加线圈发热的。外加电压时它自己转，就是电动机。
 */
public class GeneratorPart extends BodyPart {
    /** 接在外面的电阻，和外加的电压。 */
    public enum Load {
        OPEN(Double.POSITIVE_INFINITY, 0), LIGHT(8, 0), HEAVY(1.5, 0), SHORT(0, 0), MOTOR(0.5, 12);

        final double ohms, volts;

        Load(double ohms, double volts) {
            this.ohms = ohms;
            this.volts = volts;
        }
    }

    private final BearingPart bearing;
    /** 每弧度/秒发多少伏，线圈自己的电阻。 */
    public double constant = 1.2, inner = 0.5;
    private Load load = Load.OPEN;
    private double current;

    public GeneratorPart(BearingPart bearing) {
        this.bearing = bearing;
    }

    private Vec3 axis() {
        return body().pose().rotate(bearing.axis);
    }

    @Override public void attach(RigidBody body) {
        RigidBody r = bearing.rotor();
        if (r == null) return;
        script().own(Physics.attach(r, (b, out) -> out.torque(axis().scale(torque = drag(r)))));
        script().own(Physics.attach(body, (b, out) -> out.torque(axis().scale(-torque))));
    }

    private double torque;

    private double drag(RigidBody r) {
        current = 0;
        if (load.ohms == Double.POSITIVE_INFINITY) return 0;
        // 一步里力矩会随转速变，照隐式算，短路时才不会来回抖
        double all = inner + load.ohms, k = constant * constant / all;
        double t = -(k * speed() - constant * load.volts / all) / (1 + k * 0.05 / inertia(r, axis()));
        current = -t / constant;
        return t;
    }

    private static double inertia(RigidBody r, Vec3 a) {
        Vec3 l = r.pose().local(r.pose().position().add(a));
        double[] i = r.inertia();
        return Math.max(1e-3, i[0] * l.x * l.x + i[1] * l.y * l.y + i[2] * l.z * l.z);
    }

    public Load load() { return load; }
    public void load(Load l) { load = l; }

    /** 转轴多快，弧度/秒。 */
    public double speed() {
        RigidBody r = bearing.rotor();
        return r == null ? 0 : r.spin().subtract(body().spin()).dot(axis());
    }

    public double current() { return current; }

    /** 负载上的功率。 */
    public double power() { return load.ohms == Double.POSITIVE_INFINITY ? 0 : current * current * load.ohms; }

    /** 线圈自己发热的功率。 */
    public double heat() { return current * current * inner; }

    /** 推一把，转速加这么多。 */
    public void kick(double w) {
        RigidBody r = bearing.rotor();
        if (r != null) r.velocity(r.velocity(), r.spin().add(axis().scale(w)));
    }
}
