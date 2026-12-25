package physics;

import com.gaodynasty.gdynworld.api.physics.Body;
import com.gaodynasty.gdynworld.api.physics.ForceSource;
import com.gaodynasty.gdynworld.api.physics.Forces;
import net.minecraft.world.phys.Vec3;

import java.util.function.Function;

/**
 * 限力的目标速度控制器：{@code F = clampLength(m × (目标速度 − v) / 响应时间, 最大驱动力)}，默认只控水平。
 * 它不覆盖速度，只是一份力：风、冲量照样能把物体推偏，控制器再慢慢拉回来。
 * 目标速度由函数给（追人、巡线、保持队形都在这里决定）。
 *
 * @param response 响应时间（秒），越小越快贴上目标
 * @param maxForce 最大驱动力（质量单位 × 格/秒²）
 */
public record SpeedController(Function<Body, Vec3> target, double response, double maxForce, boolean horizontalOnly)
        implements ForceSource {
    public SpeedController {
        if (!(response > 0)) throw new IllegalArgumentException("response must be > 0");
        if (!(maxForce >= 0)) throw new IllegalArgumentException("maxForce must be >= 0");
    }

    @Override
    public void apply(Body body, Forces out) {
        Vec3 want = target.apply(body);
        if (want == null) return;
        Vec3 v = body.velocity();
        double s = body.mass() / response;
        double fx = (want.x - v.x) * s, fy = horizontalOnly ? 0 : (want.y - v.y) * s, fz = (want.z - v.z) * s;
        double len = Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (len > maxForce && len > 0) {
            double c = maxForce / len;
            fx *= c; fy *= c; fz *= c;
        }
        out.force(fx, fy, fz);
    }
}
