package physics;

import com.gaodynasty.gdynworld.api.physics.Body;
import com.gaodynasty.gdynworld.api.physics.ForceSource;
import com.gaodynasty.gdynworld.api.physics.Forces;
import net.minecraft.world.phys.Vec3;

/**
 * 线性空气阻力 {@code F = k × (空气速度 − 物体速度)}。空气静止时就是普通阻力，有风时被风带着走；
 * 跟风同速时为 0。{@code k} 的单位是 质量单位/秒。{@code horizontalOnly} 时只算水平分量（竖直留给原版重力和空气阻尼）。
 */
public record LinearDrag(VectorField air, double k, boolean horizontalOnly) implements ForceSource {
    @Override
    public void apply(Body body, Forces out) {
        Vec3 u = air.at(body.position(), body.time());
        Vec3 v = body.velocity();
        out.force(k * (u.x - v.x), horizontalOnly ? 0 : k * (u.y - v.y), k * (u.z - v.z));
    }
}
