package physics.parts;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.Joints.Axis;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

/**
 * 物理轴承：主体上装一个能转的东西。核心里没有「轴承」，就是一个六向连接只放开绕 {@code axis} 的转动，
 * 转子是另一个刚体，形状随便拼。
 */
public class BearingPart extends BodyPart {
    final Vec3 at, axis;
    final Colliders.Shape rotor;
    final double mass;
    final BlockState look;
    private Joints.Custom joint;
    private RigidBody turning;

    /** @param at 轴承的位置，也是转子的原点；@param axis 转轴，都按主体的坐标 */
    public BearingPart(Vec3 at, Vec3 axis, Colliders.Shape rotor, double mass, BlockState look) {
        this.at = at;
        this.axis = axis.normalize();
        this.rotor = rotor;
        this.mass = mass;
        this.look = look;
    }

    @Override public void attach(RigidBody body) {
        turning = child(() -> Bodies.create(script(), body.level(), rotor).at(body.pose().world(at)).rotation(body.orientation(new Quaterniond()))
                .mass(mass).look(look).keep(body.tag()).spawn());
        if (turning == null) return;
        // 连接和两个刚体一起存档：重载以后是原来那个
        joint = Joints.between(body, turning) instanceof Joints.Custom c ? c
                : Joints.slider(script(), body, turning, body.pose().world(at), body.pose().rotate(axis)).lock(Axis.MOVE_X).free(Axis.TURN_X);
    }

    /** 装着的转子，掉了是 null。 */
    public RigidBody rotor() {
        return turning;
    }

    private boolean on() {
        return joint != null && joint.active();
    }

    /** 转速（度/秒）和最大力矩。力矩小就慢慢加速，带不动也不会硬转。 */
    public void spin(double speed, double torque) {
        if (on()) joint.motor(Axis.TURN_X, speed, torque);
    }

    /** 拉向一个角度，像舵机。 */
    public void turnTo(double degrees, double stiffness, double damping, double torque) {
        if (on()) joint.spring(Axis.TURN_X, degrees, stiffness, damping, torque);
    }

    /** 自由转。 */
    public void release() {
        if (on()) joint.release(Axis.TURN_X);
    }

    public double angle() {
        return on() ? joint.value(Axis.TURN_X) : 0;
    }
}
