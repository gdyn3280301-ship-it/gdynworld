package creation.physics;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** 气球：往上拉，越高空气越稀拉得越少，自己会停在一个高度。绳子系在底下，一打就破。升力用调节器调。 */
public class Balloon extends BodyScript {
    /** 绳子系在这里。 */
    public static final Vec3 KNOT = new Vec3(0, -1.15, 0);

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.RED_WOOL.defaultBlockState()).material(0.4, 0.6);
        plan.shape(Vec3.ZERO, Colliders.sphere(1), 0.3);
        plan.box(KNOT.add(0, 0.1, 0), new Vec3(0.2, 0.2, 0.2), 0.05);
    }

    @Override public void onAttach(RigidBody body) {
        own(Physics.attach(body, (b, out) -> out.force(body.center(), new Vec3(0, Props.get(body, "lift") * Physics.airDensity(body.level(), body.center().y) + body.mass() * body.gravity(), 0))));
        body.onDamage(this, d -> {
            Vec3 p = body.center();
            body.level().playSound(null, p.x, p.y, p.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.BLOCKS, 1, 1.6F);
            body.level().sendParticles(ParticleTypes.POOF, p.x, p.y, p.z, 24, 0.5, 0.5, 0.5, 0.05);
            body.close();
        });
    }
}
