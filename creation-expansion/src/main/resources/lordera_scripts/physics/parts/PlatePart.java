package physics.parts;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.Joints.Axis;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.function.Consumer;

/** 物理压力板：一块能往下压的板子，下面垫着弹簧，按重量算，人站上去、箱子放上去都一样。就是滑轨加弹簧。 */
public class PlatePart extends BodyPart {
    private static final double TRAVEL = 0.12;
    final Vec3 at, size;
    final BlockState look;
    /** 压得下去要多重（1 格石头、一个人都是 1）。 */
    public double weight = 0.5;
    private RigidBody plate;
    private Joints.Custom joint;
    private boolean down;
    private Consumer<Boolean> action = d -> {};

    /** @param at 板子没压时的中心 */
    public PlatePart(Vec3 at, Vec3 size, BlockState look) {
        this.at = at;
        this.size = size;
        this.look = look;
    }

    @Override public void attach(RigidBody body) {
        plate = child(() -> Bodies.create(script(), body.level(), Colliders.box(size.x, size.y, size.z)).at(body.pose().world(at))
                .rotation(body.orientation(new Quaterniond())).mass(0.2).look(look).keep(body.tag()).spawn());
        if (plate == null) return;
        if (Joints.between(body, plate) instanceof Joints.Custom c) joint = c;
        else {
            joint = Joints.slider(script(), body, plate, plate.center(), body.pose().rotate(new Vec3(0, 1, 0)));
            // 先有一点预紧，压到底时正好顶住 weight 那么重
            double full = (weight + 0.2) * 19.6;
            joint.limits(Axis.MOVE_X, -TRAVEL, 0).spring(Axis.MOVE_X, -TRAVEL, 0, x -> full * (0.5 - 0.5 * x / TRAVEL), 8);
        }
    }

    public RigidBody plate() {
        return plate;
    }

    /** 0 没压，1 压到底。 */
    public double depth() {
        return joint == null || !joint.active() ? 0 : -joint.value(Axis.MOVE_X) / TRAVEL;
    }

    public boolean pressed() {
        return down;
    }

    public void onPress(Consumer<Boolean> action) {
        this.action = action;
    }

    @Update(interval = 1)
    public void watch(RigidBody body) {
        if (joint == null) return;
        double d = depth();
        if (down ? d > 0.4 : d < 0.7) return;
        down = !down;
        Vec3 p = plate.position();
        plate.level().playSound(null, p.x, p.y, p.z, down ? SoundEvents.STONE_PRESSURE_PLATE_CLICK_ON : SoundEvents.STONE_PRESSURE_PLATE_CLICK_OFF, SoundSource.BLOCKS, 0.5F, 1);
        action.accept(down);
    }
}
