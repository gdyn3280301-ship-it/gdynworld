package physics;

import com.gaodynasty.gdynworld.api.physics.Body;
import com.gaodynasty.gdynworld.api.physics.ForceSource;
import com.gaodynasty.gdynworld.api.physics.Forces;
import net.minecraft.world.phys.Vec3;

/** 恒定加速度（格/秒²），和质量无关：上升气流、简化的额外重力。原版自己的重力照常算，这里只是额外的一份。 */
public record ConstantAccel(Vec3 accel) implements ForceSource {
    @Override
    public void apply(Body body, Forces out) {
        out.accel(accel);
    }
}
