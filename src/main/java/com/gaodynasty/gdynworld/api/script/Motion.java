package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * 投射物的运动方式：每刻在原版飞行（重力、阻力、碰撞）之前，按当前速度给出新速度。可以 {@link #then} 叠加。
 * 自己写就是一个 lambda：{@code (p, v) -> v.add(0, 0.01, 0)}。
 */
@FunctionalInterface
public interface Motion {
    Vec3 next(Proj p, Vec3 velocity);

    Motion NONE = (p, v) -> v;

    default Motion then(Motion after) {
        return (p, v) -> after.next(p, next(p, v));
    }

    /** 只在 {@code fromTick} 刻以后生效（比如先直飞再追踪）。 */
    default Motion after(int fromTick) {
        Motion self = this;
        return (p, v) -> p.age() >= fromTick ? self.next(p, v) : v;
    }

    /** 追踪 {@link Proj#target()}（打身体中间）：每刻最多转 {@code turn}（0～1，1 = 直接对准），速度大小不变。没目标照直飞。 */
    static Motion homing(double turn) {
        return (p, v) -> {
            Entity t = p.target();
            if (t == null || !t.isAlive()) {
                return v;
            }
            double speed = v.length();
            Vec3 want = t.position().add(0, t.getBbHeight() * 0.5, 0).subtract(p.pos());
            if (want.lengthSqr() < 1.0E-6 || speed < 1.0E-6) {
                return v;
            }
            Vec3 dir = v.scale(1 / speed).lerp(want.normalize(), Math.max(0, Math.min(1, turn)));
            return dir.lengthSqr() < 1.0E-6 ? v : dir.normalize().scale(speed);
        };
    }

    /** 每刻加速 {@code perTick}，直到速度 {@code max}（格/刻）。 */
    static Motion accelerate(double perTick, double max) {
        return (p, v) -> {
            double s = v.length();
            if (s < 1.0E-6) {
                return v;
            }
            return v.scale(Math.min(max, s + perTick) / s);
        };
    }

    /** 左右摆动（正弦）：振幅（格）、周期（刻）。 */
    static Motion wave(double amplitude, int period) {
        return (p, v) -> {
            Vec3 side = v.cross(new Vec3(0, 1, 0));
            if (side.lengthSqr() < 1.0E-6) {
                return v;
            }
            double w = 2 * Math.PI / Math.max(1, period);
            double lateral = amplitude * w * Math.cos(w * p.age());   // 位移 A·sin(wt) 的导数
            double prev = amplitude * w * Math.cos(w * (p.age() - 1));
            return v.add(side.normalize().scale(lateral - prev));
        };
    }

    /**
     * 绕 {@link Proj#target()}（没有就绕主人）转圈：半径（格）、每刻转多少度、离地高度。速度直接设成到下一个圈上点的位移，
     * 重力按发射时的设置（通常配 {@code gravity() = 0}）。
     */
    static Motion orbit(double radius, double degreesPerTick, double height) {
        return (p, v) -> {
            Entity c = p.target() != null ? p.target() : p.owner();
            if (c == null) {
                return v;
            }
            double a = Math.toRadians(degreesPerTick * (p.age() + 1)) + p.data().getDouble("lordera:phase");
            Vec3 next = c.position().add(Math.cos(a) * radius, height, Math.sin(a) * radius);
            return next.subtract(p.pos());
        };
    }

    /** 回旋：飞出 {@code outTicks} 刻后掉头飞回主人（速度大小不变），到了主人 1 格内就消失。 */
    static Motion boomerang(int outTicks, double turn) {
        return (p, v) -> {
            if (p.age() < outTicks) {
                return v;
            }
            Entity o = p.owner();
            if (o == null) {
                return v;
            }
            Vec3 home = o.position().add(0, o.getBbHeight() * 0.6, 0);
            if (home.distanceToSqr(p.pos()) < 1.0) {
                p.discard();
                return Vec3.ZERO;
            }
            double speed = Math.max(0.2, v.length());
            Vec3 dir = v.lengthSqr() < 1.0E-6 ? home.subtract(p.pos()).normalize()
                    : v.normalize().lerp(home.subtract(p.pos()).normalize(), Math.max(0, Math.min(1, turn)));
            return dir.normalize().scale(speed);
        };
    }
}
