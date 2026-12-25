package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.field.MagnetFields;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * 磁铁。要开 {@link PhysicsRule#MAGNETS}。每个磁铁有朝向：{@code moment} 指着 N 极，长度是磁性多强。
 * 同极相斥、异极相吸，会自己转过来对上。铁做的东西（方块标签、物品标签、实体标签 {@code gdynworld:magnetic}）只会被吸，不会被推开。
 * 推拉是相互的：船上的磁铁吸墙上的铁，船自己过去。力随距离掉得很快，隔四五格就很弱了。
 *
 * <p>多强算强：12 的永磁铁贴着能吊起六七块铁，30 的能吊二十块左右。烧到七百七十度的铁就不吸了（要开发热）。
 */
public final class Magnets {
    private Magnets() {}

    public interface Magnet extends Handle {
        /** 换磁性，电磁铁通断电、反接用它。装在物体上的用物体的方向。 */
        void moment(Vec3 moment);

        void at(Vec3 at);
    }

    /** {@code reach}：多远以外不算，最多 16。 */
    public static Magnet add(ScriptBase owner, ServerLevel level, Vec3 at, Vec3 moment, double reach) {
        return MagnetFields.add(owner, level, null, at, moment, reach);
    }

    /** 装在物体上，位置和方向都是物体的坐标。 */
    public static Magnet add(ScriptBase owner, RigidBody on, Vec3 at, Vec3 moment, double reach) {
        return MagnetFields.add(owner, on.level(), on, at, moment, reach);
    }

    /**
     * 方块用的：这一格在接下来 {@code ticks} 刻里是磁铁，在方块的定时回调里反复调就行。方块没了、换了种类马上停，在船上就跟着船。
     * {@code moment} 按方块自己的方向。
     */
    public static void hold(ServerLevel level, BlockPos pos, Vec3 moment, double reach, int ticks) {
        MagnetFields.hold(level, pos, moment, reach, ticks);
    }

    /** 模型做的物体算几块铁，0 是不吸。跟着存档。身上的铁方块自己会算，不用写。 */
    public static void iron(RigidBody body, double blocks) {
        if (!(blocks >= 0 && blocks <= 10000)) throw new IllegalArgumentException("Invalid amount of iron");
        body.data().putDouble(MagnetFields.IRON, blocks);
    }

    /** 这一点的磁场，指着 N 极会被推去的方向。 */
    public static Vec3 at(ServerLevel level, Vec3 point) {
        return MagnetFields.at(level, point);
    }
}
