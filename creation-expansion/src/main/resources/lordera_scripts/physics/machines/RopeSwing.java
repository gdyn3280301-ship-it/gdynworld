package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import physics.parts.HullPart;
import physics.parts.SeatPart;

/** 秋千：四根绳子吊在半空的四个点上。右键坐上去，按 W、S 荡起来。 */
public class RopeSwing extends BodyScript {
    private static final double LONG = 5;
    final HullPart plank = new HullPart(new Vec3(0, 0, 0), new Vec3(1.6, 0.12, 0.6), 0.6);
    final SeatPart seat = new SeatPart(new Vec3(0, 0.27, 0));

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.OAK_PLANKS.defaultBlockState());
    }

    @Override public void onAttach(RigidBody body) {
        if (Joints.between(body, null) == null) for (int i = 0; i < 4; i++) {
            Vec3 at = body.pose().world(corner(i));
            Joints.rope(this, body, at, null, at.add(0, LONG, 0));
        }
        body.onTouch(this, t -> seat.sit(t.player()));
    }

    private static Vec3 corner(int i) {
        return new Vec3(i % 2 == 0 ? 0.75 : -0.75, 0.06, i < 2 ? 0.25 : -0.25);
    }

    @Update(interval = 1)
    public void swing(RigidBody body) {
        double go = seat.input().forward();
        if (go != 0) body.push(body.pose().rotate(new Vec3(0, 0, 1)).scale(go * 0.18));
    }

    /** 绳子只是连接，没有样子，用粒子点出来。 */
    @Update(interval = 6, nearPlayers = 32)
    public void ropes(RigidBody body) {
        if (body.asleep() && body.level().getGameTime() % 18 != 0) return;
        Vec3 up = body.pose().rotate(new Vec3(0, 1, 0));
        for (int i = 0; i < 4; i++) {
            Vec3 at = body.pose().world(corner(i));
            for (int k = 1; k <= 5; k++) {
                Vec3 p = at.add(up.scale(k * LONG / 5));
                body.level().sendParticles(ParticleTypes.CRIT, p.x, p.y, p.z, 1, 0, 0, 0, 0);
            }
        }
    }
}
