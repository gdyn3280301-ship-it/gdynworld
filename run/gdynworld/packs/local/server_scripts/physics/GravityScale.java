package physics;

import com.gaodynasty.gdynworld.api.physics.Body;
import com.gaodynasty.gdynworld.api.physics.ForceSource;
import com.gaodynasty.gdynworld.api.physics.Forces;

/**
 * 重力倍率：在原版这一刻的重力上补一份 {@code (1 - scale) × g} 的加速度。0 是失重，0.25 是低重力，2 是加倍，负数往上掉。
 * 和质量无关；无重力的实体 {@code g = 0}，不受影响。原版增量模式下这份补偿和原版的重力、阻尼顺序一致，结果精确。
 * <p>
 * 原版在流体里不按完整重力算（水里的生物大约 g/16，另有浮沉逻辑），所以默认只在不碰流体时生效；
 * 流体里的浮沉用 {@link Buoyancy}。玩家单人用 {@code Physics.gravityScale}（属性，客户端没有延迟）。
 */
public record GravityScale(double scale, boolean inFluid) implements ForceSource {
    public GravityScale(double scale) {
        this(scale, false);
    }

    @Override
    public void apply(Body body, Forces out) {
        if (!inFluid && body.inFluid()) return;
        out.accel(0, (1 - scale) * body.gravity(), 0);
    }
}
