package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.Joints.Axis;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import physics.parts.AnchorPart;
import physics.parts.HullPart;

/** 升降台：滑轨加弹簧，能把人和箱子抬起来。右键升降。压得太重会沉下去。 */
public class LiftPlatform extends BodyScript {
    final HullPart base = new HullPart(new Vec3(0, 0.15, 0), new Vec3(3, 0.3, 3), 10);
    final AnchorPart anchor = new AnchorPart();
    final Stage stage = new Stage();

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.POLISHED_DEEPSLATE.defaultBlockState());
    }

    @Override public void onAttach(RigidBody body) {
        body.onTouch(this, t -> stage.toggle());
    }

    static final class Stage extends BodyPart {
        private static final double HIGH = 5;
        private Joints.Custom rail;

        @Override public void attach(RigidBody body) {
            RigidBody top = child(() -> Bodies.create(script(), body.level(), Colliders.box(3, 0.2, 3)).at(body.pose().world(new Vec3(0, 0.42, 0)))
                    .rotation(body.orientation(new Quaterniond())).mass(3).look(Blocks.SMOOTH_STONE.defaultBlockState()).keep(body.tag()).spawn());
            if (top == null) return;
            if (Joints.between(body, top) instanceof Joints.Custom c) rail = c;
            else {
                rail = Joints.slider(script(), body, top, top.position(), body.pose().rotate(new Vec3(0, 1, 0))).limits(Axis.MOVE_X, 0, HIGH);
                move(false);
            }
            top.onTouch(script(), t -> toggle());
        }

        void toggle() {
            if (rail != null && rail.active()) move(!body().data().getBoolean("up"));
        }

        private void move(boolean up) {
            body().data().putBoolean("up", up);
            rail.spring(Axis.MOVE_X, up ? HIGH : 0, 600, 220, 260);
        }
    }
}
