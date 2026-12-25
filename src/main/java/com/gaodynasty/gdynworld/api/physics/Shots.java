package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.internal.physics.damage.Ballistics;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 又快又硬的东西打方块：子弹、炮弹、弹片同一套算法，只看重量、速度和粗细。打得穿就减速穿过去，擦边就弹开，打不穿就停下。
 * 地图、船上的方块、模型零件都算；船会被推、会被打断。打不打得坏听 {@link PhysicsRule#IMPACT} 和 {@link PhysicsRule#TERRAIN}，弹不弹听 {@link PhysicsRule#RICOCHET}。
 *
 * <p>不管路上的生物，自己沿 {@link Flight#path} 查。
 */
public final class Shots {
    private Shots() {}

    public enum What { PIERCED, BOUNCED, STOPPED }

    /**
     * @param at     打在哪，真世界
     * @param normal 表面朝哪
     * @param pos    哪一格，船上的是隐藏世界的坐标
     * @param out    从哪出来，没穿过去就是 {@code at}
     */
    public record Mark(What what, Vec3 at, Vec3 normal, Vec3 out, BlockPos pos, BlockState state) {}

    /** @param path 从起点到终点的折线 @param velocity 最后还剩多快，停下了是零 */
    public record Flight(List<Vec3> path, Vec3 velocity, List<Mark> marks) {
        public Vec3 end() {
            return path.get(path.size() - 1);
        }

        public boolean stopped() {
            return velocity.lengthSqr() < 1e-9;
        }
    }

    /**
     * 沿直线飞这么远。慢的弹体每刻飞一段，把剩下的速度接着传进来；子弹一次飞完。
     *
     * @param velocity 格/秒
     * @param mass     一格石头是 1，子弹大约 0.01，炮弹 1 到 3
     * @param radius   多粗，格
     */
    public static Flight fly(ServerLevel level, Vec3 from, Vec3 velocity, double mass, double radius, double distance, @Nullable Entity shooter) {
        if (!(mass > 0 && radius > 0 && distance >= 0 && distance <= 512 && Double.isFinite(velocity.lengthSqr()))) throw new IllegalArgumentException("Invalid shot");
        return Ballistics.fly(level, from, velocity, mass, radius, distance, shooter);
    }
}
