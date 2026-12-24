package creation.physics;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** 推进器：往自己的 -Y 推（喷口朝 +Y）。空手右键开关，推力用调节器调。力从焊点传过去，太大会把它自己扯下来。 */
public class Thruster extends BodyScript {
    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.COPPER_BLOCK.defaultBlockState());
        plan.shape(new Vec3(0, 0.2, 0), Colliders.cylinder(0.3, 0.4), 0.25);
        plan.shape(new Vec3(0, 0.45, 0), Colliders.cylinder(0.22, 0.12), 0.05);
    }

    @Override public void onAttach(RigidBody body) {
        own(Physics.attach(body, (b, out) -> {
            if (on(body)) out.force(body.position(), body.pose().rotate(new Vec3(0, -Props.get(body, "power"), 0)));
        }));
        body.onTouch(this, t -> {
            if (t.attack()) return;
            body.data().putBoolean("on", !on(body));
            body.level().playSound(null, t.point().x, t.point().y, t.point().z, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4F, on(body) ? 0.7F : 0.5F);
        });
    }

    public static boolean on(RigidBody body) {
        return body.data().getBoolean("on");
    }

    @Update(interval = 2)
    public void smoke(RigidBody body) {
        if (!on(body) || !body.simulated()) return;
        Vec3 way = body.pose().rotate(new Vec3(0, 1, 0)), p = body.pose().world(new Vec3(0, 0.6, 0)), v = body.velocityAt(p).scale(0.05).add(way.scale(0.5));
        body.level().sendParticles(ParticleTypes.FLAME, p.x, p.y, p.z, 0, v.x, v.y, v.z, 1);
        body.level().sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, 0, v.x, v.y, v.z, 0.8);
    }
}
