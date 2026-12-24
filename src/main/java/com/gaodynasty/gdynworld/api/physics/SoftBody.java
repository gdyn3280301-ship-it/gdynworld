package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 一块软的东西：布、绳网、蹦床、果冻。由一格格的点连成，点用编号找。
 * 会和方块、刚体、生物互相推；不和别的软东西碰，也不和自己碰。力的单位和 {@link RigidBody} 一样，风是格/秒。
 */
public interface SoftBody extends Handle {
    java.util.UUID id();

    /** {@link Softs.Builder#keep} 时给的，没给是空串。 */
    String tag();

    /** 一共几个点。 */
    int size();

    /** 这个点现在在哪（世界坐标）。 */
    Vec3 point(int i);

    Vec3 center();

    /** 离这里最近的点。 */
    int nearest(Vec3 at);

    /** 一条边上的点，按没旋转时的方向；布只有东西南北，果冻还有上下。 */
    int[] edge(Direction side);

    /** 把点钉在它现在的位置：{@code body} 是 null 就钉在世界上，否则跟着刚体走，也会拉着刚体。 */
    void pin(int i, @Nullable RigidBody body);

    default void pin(int[] points, @Nullable RigidBody body) {
        for (int i : points) pin(i, body);
    }

    void unpin(int i);

    boolean pinned(int i);

    /** 只管这一刻的力，分给所有点。 */
    void push(Vec3 force);

    /** 只管这一刻的力，推一个点。 */
    void push(int i, Vec3 force);

    /** 整个加这么多速度（格/秒）。 */
    void kick(Vec3 velocity);

    /** 一直刮的风，迎风的面受力。{@link Vec3#ZERO} 停。不存档。 */
    void wind(Vec3 speed);

    /** 最长的一条连线拉到了原长的几倍。 */
    double stretch();

    /** 破了几块面，要设了 {@link Softs.Builder#tear}。 */
    int torn();

    boolean asleep();
}
