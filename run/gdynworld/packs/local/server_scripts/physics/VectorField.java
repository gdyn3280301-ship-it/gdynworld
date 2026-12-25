package physics;

import net.minecraft.world.phys.Vec3;

/**
 * 向量场：按位置（格）和时间（秒）查一个向量。风场返回空气速度（格/秒），重力场返回加速度（格/秒²）——类型一样，
 * 含义不一样，只有同一种量才能相加。只在有人查的时候算，不给每个方块存值。
 */
@FunctionalInterface
public interface VectorField {
    Vec3 at(Vec3 pos, double time);

    VectorField ZERO = (p, t) -> Vec3.ZERO;

    static VectorField constant(Vec3 v) {
        return (p, t) -> v;
    }

    /** 乘一个标量场（遮罩、衰减）。 */
    default VectorField masked(ScalarField mask) {
        return (p, t) -> at(p, t).scale(mask.at(p, t));
    }
}
