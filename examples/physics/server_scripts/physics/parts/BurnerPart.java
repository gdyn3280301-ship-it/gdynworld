package physics.parts;

import com.gaodynasty.gdynworld.api.physics.AirRoom;
import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.Gas;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** 燃烧器：往正上方找第一间存得住气的房间，烧着就往里灌热气。右键点火、灭火，{@link #power} 是火多大。 */
public class BurnerPart extends BodyPart {
    public static final Param.Dbl RATE = Param.decimal("rate", 30).range(0, 500);
    /** 往上找多远。 */
    private static final int REACH = 24;

    private final Vec3 at;
    private double power;

    public BurnerPart(Vec3 at) {
        this.at = at;
    }

    @Override public void plan(BodyPlan plan) {
        plan.box(at, new Vec3(0.7, 0.5, 0.7), 0.6);
    }

    /** 0～1。 */
    public double power() {
        return power;
    }

    public void power(double p) {
        power = Math.clamp(p, 0, 1);
    }

    @Override public void touched(RigidBody.Touch t) {
        if (t.attack()) return;
        power(power > 0 ? 0 : 1);
        body().level().playSound(null, t.point().x, t.point().y, t.point().z, power > 0 ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 1);
    }

    public AirRoom room() {
        if (!fitted()) return null;
        Vec3 from = body().pose().world(at), up = body().pose().rotate(new Vec3(0, 1, 0));
        var rooms = body().rooms();
        for (double d = 0.5; d < REACH; d += 0.5) {
            Vec3 p = from.add(up.scale(d));
            for (AirRoom r : rooms) if (r.capacity() > 0 && r.contains(p)) return r;
        }
        return null;
    }

    @Update(interval = 2)
    public void burn(RigidBody body) {
        if (power <= 0 || !fitted()) return;
        AirRoom r = room();
        if (r != null) r.fill(Gas.HOT_AIR, power * RATE.get(this) * 0.1);
        ServerLevel level = body.level();
        Vec3 p = body.pose().world(at.add(0, 0.4, 0)), v = body.velocityAt(p).scale(0.05);
        for (int i = 0; i < 1 + power * 3; i++)
            level.sendParticles(ParticleTypes.FLAME, p.x + (level.random.nextDouble() - 0.5) * 0.4, p.y, p.z + (level.random.nextDouble() - 0.5) * 0.4, 0, v.x, v.y + 0.12, v.z, 1);
        if (level.random.nextInt(10) == 0) level.playSound(null, p.x, p.y, p.z, SoundEvents.BLAZE_BURN, SoundSource.BLOCKS, 0.4F, 0.7F);
    }
}
