package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import physics.parts.AnchorPart;
import physics.parts.BearingPart;
import physics.parts.HullPart;

import java.util.ArrayList;
import java.util.List;

/** 一大一小两个齿轮：小的带马达，大的慢三倍。右键开关。 */
public class GearTrain extends BodyScript {
    final HullPart base = new HullPart(new Vec3(0, 1.75, -0.35), new Vec3(4.5, 3.5, 0.3), 8);
    final AnchorPart anchor = new AnchorPart();
    final BearingPart small = new BearingPart(new Vec3(-1.5, 1.75, 0), new Vec3(0, 0, 1), cog(0.5), 1, Blocks.COPPER_BLOCK.defaultBlockState());
    final BearingPart big = new BearingPart(new Vec3(0.5, 1.75, 0), new Vec3(0, 0, 1), cog(1.5), 4, Blocks.GOLD_BLOCK.defaultBlockState());

    /** 几根条子叠成的齿轮，只有样子像齿，咬合靠 {@link Joints#gear}。 */
    private static Colliders.Shape cog(double r) {
        List<Colliders.Box> boxes = new ArrayList<>();
        int n = r > 1 ? 6 : 3;
        for (int i = 0; i < n; i++) {
            var q = new Quaterniond().rotateZ(Math.PI * i / n);
            boxes.add(new Colliders.Box(new Colliders.Pose(Vec3.ZERO, q.x, q.y, q.z, q.w), new Vec3(2 * r, 0.3, 0.3 - i * 0.004)));
        }
        return new Colliders.Shape(boxes, List.of());
    }

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.SPRUCE_PLANKS.defaultBlockState());
    }

    @Override public void onAttach(RigidBody body) {
        body.onTouch(this, t -> {
            boolean on = !body.data().getBoolean("on");
            body.data().putBoolean("on", on);
            if (on) small.spin(180, 20);
            else small.release();
        });
        RigidBody a = small.rotor(), b = big.rotor();
        if (a == null || b == null || Joints.between(a, b) != null) return;
        var axis = Joints.Motion.turn(body.pose().rotate(new Vec3(0, 0, 1)));
        Joints.gear(this, a, axis, 0.5, b, axis, 1.5);
    }
}
