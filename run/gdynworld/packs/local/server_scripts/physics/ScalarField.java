package physics;

import net.minecraft.world.phys.Vec3;

/** 标量场：按位置和时间查一个数（温度、遮罩、衰减系数）。 */
@FunctionalInterface
public interface ScalarField {
    double at(Vec3 pos, double time);

    /** 中心处 1，向外线性降到 radius 处 0。 */
    static ScalarField falloff(Vec3 center, double radius) {
        return (p, t) -> Math.max(0, 1 - p.distanceTo(center) / radius);
    }
}
