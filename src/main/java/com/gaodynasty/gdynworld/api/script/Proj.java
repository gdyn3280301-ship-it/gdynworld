package com.gaodynasty.gdynworld.api.script;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** 一发脚本投射物（{@link CustomProj} 发出来的；投掷物和箭都是它）。每发自己的状态都在这里，脚本类可以多发共用。 */
public interface Proj {
    /** 原版实体（位置、速度、主人、{@code discard()}）。 */
    Projectile entity();

    /** 发射者。 */
    @Nullable
    default Entity owner() {
        return entity().getOwner();
    }

    default Vec3 pos() {
        return entity().position();
    }

    default Vec3 velocity() {
        return entity().getDeltaMovement();
    }

    default void setVelocity(Vec3 v) {
        entity().setDeltaMovement(v);
        entity().hasImpulse = true;
    }

    /** 追踪 / 环绕的对象（运动方式读它）。 */
    @Nullable
    Entity target();

    void setTarget(@Nullable Entity target);

    /** 运动方式（每刻在原版飞行前改速度）。 */
    Motion motion();

    void setMotion(Motion motion);

    /** 飞了多少刻。 */
    int age();

    /** 已经穿透了几个。 */
    int pierced();

    /** 还能弹几次（箭是 0）。 */
    int bouncesLeft();

    /** 这一发的脚本数据（不存档：投射物不存档）。 */
    CompoundTag data();

    default void discard() {
        entity().discard();
    }
}
