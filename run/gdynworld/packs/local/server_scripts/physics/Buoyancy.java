package physics;

import com.gaodynasty.gdynworld.api.physics.Body;
import com.gaodynasty.gdynworld.api.physics.ForceSource;
import com.gaodynasty.gdynworld.api.physics.Forces;

/**
 * 额外浮力：向上的加速度 {@code lift × g × 浸没比例}，浸没比例来自 {@link Body#submerged()}（最深的流体高度 ÷ 碰撞箱高度）。
 * 只在流体里起作用，原版自己的浮沉照常算，这是叠加在上面的一份。{@code lift} 按「排开流体的密度 ÷ 物体密度」去想：
 * 想让重的东西沉得更快就给负数。{@code damping} 是浸没时竖直方向的线性阻尼（每秒），防止在液面上下弹，0 不加。
 */
public record Buoyancy(double lift, double damping) implements ForceSource {
    @Override
    public void apply(Body body, Forces out) {
        double s = body.submerged();
        if (s <= 0) return;
        out.accel(0, lift * body.gravity() * s - damping * s * body.velocity().y, 0);
    }
}
