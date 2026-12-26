package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import physics.parts.AnchorPart;
import physics.parts.BearingPart;
import physics.parts.HullPart;

import java.util.List;

/** 投石机：右键底座发射一块石头，臂会自己收回来。用的就是轴承组件，换成拉向一个角度的弹簧。 */
public class Catapult extends BodyScript {
    private static final Vec3 PIVOT = new Vec3(0, 1.4, 0);
    final HullPart base = new HullPart(new Vec3(0, 0.2, 0), new Vec3(2.2, 0.4, 3), 10);
    final HullPart left = new HullPart(new Vec3(0.7, 0.95, 0), new Vec3(0.3, 1.3, 0.4), 1);
    final HullPart right = new HullPart(new Vec3(-0.7, 0.95, 0), new Vec3(0.3, 1.3, 0.4), 1);
    final AnchorPart anchor = new AnchorPart();
    /** 臂往后伸，末端有个兜。 */
    final BearingPart arm = new BearingPart(PIVOT, new Vec3(1, 0, 0), new Colliders.Shape(List.of(
            box(0, 0, -1.2, 0.3, 0.25, 3.4), box(0, 0.0, -2.9, 1, 0.15, 1), box(0, 0.25, -3.4, 1, 0.4, 0.1),
            box(0.45, 0.25, -2.9, 0.1, 0.4, 1), box(-0.45, 0.25, -2.9, 0.1, 0.4, 1)), List.of()), 1.5, Blocks.SPRUCE_PLANKS.defaultBlockState());
    private int phase;

    private static Colliders.Box box(double x, double y, double z, double w, double h, double d) {
        return new Colliders.Box(new Colliders.Pose(new Vec3(x, y, z), 0, 0, 0, 1), new Vec3(w, h, d));
    }

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState());
    }

    @Override public void onAttach(RigidBody body) {
        body.onTouch(this, t -> fire(body));
        rest();
    }

    private void rest() {
        arm.turnTo(0, 60, 20, 120);
    }

    private void fire(RigidBody body) {
        if (phase > 0 || arm.rotor() == null) return;
        Vec3 at = arm.rotor().pose().world(new Vec3(0, 0.45, -2.9));
        Bodies.create(this, body.level(), Colliders.box(0.6, 0.6, 0.6)).at(at).rotation(body.orientation(new Quaterniond())).mass(0.5)
                .look(Blocks.COBBLESTONE.defaultBlockState()).keep("lordera_creation:physics/machines/stone").spawn();
        phase = 60;
        body.level().playSound(null, at.x, at.y, at.z, SoundEvents.CROSSBOW_LOADING_END.value(), SoundSource.BLOCKS, 1, 0.6F);
    }

    @Update(interval = 1)
    public void tick(RigidBody body) {
        if (phase == 0) return;
        phase--;
        if (phase == 50) arm.turnTo(85, 900, 6, 900);   // 等石头落稳再放
        if (phase == 30) rest();
    }
}
