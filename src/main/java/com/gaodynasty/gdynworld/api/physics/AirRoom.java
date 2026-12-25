package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 船上一间围起来的空间：密封的，或者口朝上（装得住水、挡得住外面的水），或者口朝下（存得住热气）。
 * 方块变了会重新找，每次用的时候从 {@link RigidBody#rooms()} 拿新的。
 */
public interface AirRoom {
    /** 有几格大。 */
    double volume();

    /** 中心的世界坐标。 */
    Vec3 center();

    /** 一条缝都没有。 */
    boolean sealed();

    boolean contains(Vec3 world);

    /** 进了几格水。 */
    double water();

    /** 加水，负数是抽水。返回真的加了多少。 */
    double pump(double cells);

    /** 最多存得住几格气体。口朝上的房间是 0，气都跑了。 */
    double capacity();

    /** 现在有几格气体。 */
    double amount();

    @Nullable Gas gas();

    /** 充气，返回真的充进去多少。一间只装一种，里面还有别的气时充不进去。 */
    double fill(Gas gas, double cells);

    /** 多少度。这几个要开 {@link PhysicsRule#ROOMS}，没开就是外面的样子。 */
    double temperature();

    /** 几个大气压，海平面的外面是 1。烧热、打气、水烧开都会涨，撑不住就从最弱的那格炸开（{@link Bodies#ROOM_BURST}）。 */
    double pressure();

    /** 氧气还剩几成，火烧着会用掉，不到三成火就灭了，只闷着。 */
    double oxygen();

    /** 闷烧攒下来的可燃烟，0～1。突然开门会一下子烧起来。 */
    double fuel();

    /** 加热这么多度，负数是降温。 */
    void heat(double degrees);

    /** 打进去几格常压的空气，负数是抽出来。返回真的进去多少。 */
    double pumpAir(double cells);

    /** 放气，返回放掉多少。 */
    double vent(double cells);
}
