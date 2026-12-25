package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.field.GravityFields;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 自己造的重力：小行星、黑洞、斥力罩、船上的人工重力、失重舱。要开 {@link PhysicsRule#GRAVITY}。
 * 刚体、生物、掉落物、箭都受影响。大小按「平时重力的几倍」算，每样东西用自己的那份重力，所以 1 倍时手感和原版一样。
 *
 * <p>只改力，不改脚下方向：重力朝旁边时人会被拉过去，但还是头朝上站着。
 *
 * <pre>{@code
 * Gravity.add(this, level, center, new Gravity.Well(1, 6, 40));                     // 半径 6 的小行星，表面是正常重力
 * Gravity.add(this, level, center, new Gravity.Well(-2, 3, 10));                    // 往外推
 * Gravity.add(this, ship, Vec3.ZERO, new Gravity.Zone(cabin, new Vec3(0, -1, 0)));  // 船怎么歪，舱里都往甲板落
 * }</pre>
 */
public final class Gravity {
    private Gravity() {}

    public sealed interface Field permits Well, Zone {}

    /**
     * 往一点拉，加在原来的重力上。
     *
     * @param times 在 {@code core} 远的地方是平时重力的几倍，负数往外推
     * @param core  星球半径。外面按距离平方变弱，里面越往中心越弱
     * @param reach 多远以外没有，最多 128
     */
    public record Well(double times, double core, double reach) implements Field {
        public Well {
            if (!(Math.abs(times) <= 100) || !(core > 0) || !(reach > 0 && reach <= 128)) throw new IllegalArgumentException("Invalid gravity well");
        }
    }

    /**
     * 一个盒子，里面的重力换成 {@code times}（(0, -1, 0) 是平时的样子，(0, 0, 0) 是失重）。盒子和方向都以摆它的地方为准，
     * 装在船上就跟着船转。几个叠在一起时最小的那个算数。装它的那艘船自己不受影响。
     */
    public record Zone(AABB box, Vec3 times) implements Field {
        public Zone {
            if (!(times.lengthSqr() <= 10000) || Math.max(box.getXsize(), Math.max(box.getYsize(), box.getZsize())) > 256) throw new IllegalArgumentException("Invalid gravity zone");
        }
    }

    /** 摆好的一个，随时能换、能挪。 */
    public interface Source extends Handle {
        void field(Field field);

        /** 挪到哪。装在物体上的用物体的坐标。 */
        void at(Vec3 at);
    }

    public static Source add(ScriptBase owner, ServerLevel level, Vec3 at, Field field) {
        return GravityFields.add(owner, level, null, at, field);
    }

    /** 装在物体上，{@code at} 是物体的坐标。拉别的物体时自己也会被拉过去。 */
    public static Source add(ScriptBase owner, RigidBody on, Vec3 at, Field field) {
        return GravityFields.add(owner, on.level(), on, at, field);
    }

    /**
     * 方块用的：这一格在接下来 {@code ticks} 刻里是引力源，在方块的定时回调里反复调就行。方块没了、换了种类马上停，在船上就跟着船。
     * 坐标以这一格的中心为准。
     */
    public static void hold(ServerLevel level, BlockPos pos, Field field, int ticks) {
        GravityFields.hold(level, pos, field, ticks);
    }

    /** 这一点的重力是平时的几倍、朝哪，平常是 (0, -1, 0)。 */
    public static Vec3 at(ServerLevel level, Vec3 point) {
        return GravityFields.at(level, point);
    }
}
