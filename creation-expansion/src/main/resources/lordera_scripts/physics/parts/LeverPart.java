package physics.parts;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.function.Consumer;

/**
 * 物理拉杆：一根真的杆子，前后（±Z）扳。中间是死点，弹簧把它往两头推，所以推过一半自己会倒过去，推不到一半会弹回来。
 * 右键扳、人撞、箱子砸都算。就是铰链加一条弹簧曲线。
 */
public class LeverPart extends BodyPart {
    private static final double THROW = 35;
    final Vec3 at;
    final BlockState look;
    /** 要多大的力矩才扳得过去。 */
    public double stiffness = 1.2;
    private RigidBody stick;
    private Joints.Hinge joint;
    private Boolean was;
    private Consumer<Boolean> action = on -> {};

    /** @param at 杆子的根 */
    public LeverPart(Vec3 at, BlockState look) {
        this.at = at;
        this.look = look;
    }

    @Override public void attach(RigidBody body) {
        stick = child(() -> Bodies.create(script(), body.level(), Colliders.capsule(0.08, 0.8).moved(new Colliders.Pose(new Vec3(0, 0.4, 0))))
                .at(body.pose().world(at)).rotation(body.orientation(new Quaterniond())).mass(0.15).look(look).keep(body.tag()).spawn());
        if (stick == null) return;
        if (Joints.between(body, stick) instanceof Joints.Hinge h) joint = h;
        else {
            joint = Joints.hinge(script(), body, stick, body.pose().world(at), body.pose().rotate(new Vec3(1, 0, 0)));
            joint.limits(-THROW, THROW).spring(-THROW, THROW, a -> stiffness * Math.tanh(a / 6), 0.03);
            push(-1);
        }
        stick.onTouch(script(), t -> {
            if (!t.attack()) flip();
        });
    }

    /** 往前倒是开。 */
    public boolean on() {
        return joint != null && joint.active() && joint.angle() > 0;
    }

    public RigidBody stick() {
        return stick;
    }

    /** 每次扳过去时调。 */
    public void onFlip(Consumer<Boolean> action) {
        this.action = action;
    }

    public void flip() {
        push(on() ? -1 : 1);
    }

    private void push(int way) {
        if (!stick.active()) return;
        stick.pushAt(stick.pose().world(new Vec3(0, 0.75, 0)), body().pose().rotate(new Vec3(0, 0, way * stiffness * 0.7)));
    }

    @Update(interval = 1)
    public void watch(RigidBody body) {
        if (joint == null || !joint.active() || Math.abs(joint.angle()) < 10) return;   // 过了死点一截才算，不会来回跳
        boolean now = on();
        if (was != null && was != now) {
            Vec3 p = stick.position();
            stick.level().playSound(null, p.x, p.y, p.z, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4F, now ? 0.6F : 0.5F);
            action.accept(now);
        }
        was = now;
    }
}
