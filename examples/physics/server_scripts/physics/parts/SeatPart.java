package physics.parts;

import com.gaodynasty.gdynworld.api.physics.BodyPart;
import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.Seats;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** 一个座位，带坐垫。{@code hip} 是屁股的位置。 */
public class SeatPart extends BodyPart {
    public final Vec3 hip;

    public SeatPart(Vec3 hip) {
        this.hip = hip;
    }

    @Override public void plan(BodyPlan plan) {
        plan.box(hip.add(0, -0.1, 0.05), new Vec3(0.5, 0.2, 0.55), 0.1);
    }

    public LivingEntity rider() {
        return body() == null ? null : Seats.rider(body(), hip);
    }

    public Seats.Input input() {
        return Seats.input(rider());
    }

    public boolean sit(LivingEntity who) {
        return Seats.sit(who, body(), hip);
    }
}
