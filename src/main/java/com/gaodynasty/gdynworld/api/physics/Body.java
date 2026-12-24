package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * 一个物体这一步开始时的只读快照。同一步里所有受力来源读的是同一份，互不影响（独立的力是相加，不是依次改速度）。
 * 单位：格、秒、自定义质量单位。只在 {@link ForceSource#apply} 里用，不要留着：引擎下一个物体会复用这个对象。
 */
public interface Body {
    /** 原版实体；是刚体时返回 null，用 {@link #rigid}。 */
    @org.jetbrains.annotations.Nullable Entity entity();

    /** 刚体；是原版实体时返回 null。 */
    default @org.jetbrains.annotations.Nullable RigidBody rigid() {
        return null;
    }

    /** 位置（格）。 */
    Vec3 position();

    /** 速度（格/秒）。原版每刻的移动量乘 20。 */
    Vec3 velocity();

    /** 质量（属性 {@code gdynworld:mass}，非活体按 {@link Physics#mass}）。 */
    double mass();

    /** 模拟时间（秒）：维度的游戏刻 ÷ 20。不用渲染帧或真实时间。 */
    double time();

    /** 这一步的时长（秒）。正常是 {@link Physics#DT}。 */
    double dt();

    boolean onGround();

    /** 脚碰着水或熔岩等流体。 */
    boolean inFluid();

    /**
     * 原版这一刻给它的重力（格/秒²，向下为正）：原版 {@code getGravity()} 换算，含 {@code minecraft:gravity} 属性和修饰，
     * 无重力的实体是 0。普通生物 32，掉落物 16。要改「重力倍率」按它加一份反向或同向的加速度
     * （原版增量模式下和原版的阻尼顺序一致，结果精确）。
     */
    double gravity();

    /** 浸没比例 0～1：最深的那种流体的浸没高度 ÷ 碰撞箱高度。算浮力用。 */
    double submerged();

    /** 眼睛在流体里。 */
    boolean eyesInFluid();
}
