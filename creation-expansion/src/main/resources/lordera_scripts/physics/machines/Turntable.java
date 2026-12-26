package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import physics.parts.AnchorPart;
import physics.parts.BearingPart;
import physics.parts.HullPart;

/** 转盘：右键切换 停、慢、快。站上去会被带着转，快了会被甩下来。 */
public class Turntable extends BodyScript {
    final HullPart base = new HullPart(new Vec3(0, 0.4, 0), new Vec3(1, 0.8, 1), 5);
    final AnchorPart anchor = new AnchorPart();
    final BearingPart bearing = new BearingPart(new Vec3(0, 0.95, 0), new Vec3(0, 1, 0), Colliders.box(5, 0.25, 5), 4, Blocks.POLISHED_ANDESITE.defaultBlockState());

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.IRON_BLOCK.defaultBlockState());
    }

    @Override public void onAttach(RigidBody body) {
        body.onTouch(this, t -> next(body));
        if (bearing.rotor() != null) bearing.rotor().onTouch(this, t -> next(body));
    }

    private void next(RigidBody body) {
        int mode = (body.data().getInt("mode") + 1) % 3;
        body.data().putInt("mode", mode);
        if (mode == 0) bearing.release();
        else bearing.spin(mode == 1 ? 45 : 240, 30);
    }
}
