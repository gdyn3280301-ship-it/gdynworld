package com.gaodynasty.gdynworld.internal.mob;

import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/**
 * 原版和模组 {@link Mob} 的移动节点：直接用它自己的原版导航（地面、飞行、游泳的生物各用各的 {@code PathNavigation}），
 * 目标挪远了或原版导航停了还没到时重找路，连续找不到判失败。
 */
public final class MobMove implements Behavior<Mob> {
    private final Function<Mob, Vec3> goal;
    @Nullable
    private final Entity entity;
    private final double reach;
    private final boolean endless;
    private final double speed;
    @Nullable
    private Vec3 planned;
    private int failures, cooldown;
    @Nullable
    private String reason;

    public MobMove(Function<Mob, Vec3> goal, @Nullable Entity entity, double reach, boolean endless, double speed) {
        this.goal = goal;
        this.entity = entity;
        this.reach = Math.max(0.5, reach);
        this.endless = endless;
        this.speed = speed;
    }

    @Override
    public void start(Mob mob) {
        planned = null;
        failures = cooldown = 0;
        reason = null;
    }

    @Override
    public Status tick(Mob mob) {
        Vec3 g = goal.apply(mob);
        if (entity != null) {
            mob.getLookControl().setLookAt(entity, 30.0F, 30.0F);
        }
        if (mob.position().distanceTo(g) <= reach) {
            if (planned != null) {
                mob.getNavigation().stop();
                planned = null;
            }
            return endless ? Status.RUNNING : Status.SUCCESS;
        }
        if (cooldown > 0) {
            cooldown--;
        }
        boolean replan = planned == null
                || cooldown == 0 && (mob.getNavigation().isDone() || planned.distanceTo(g) > Math.max(2, reach));
        if (replan) {
            planned = g;
            cooldown = 10;
            if (!mob.getNavigation().moveTo(g.x, g.y, g.z, speed)) {
                if (mob.position().distanceTo(g) < 3) {
                    mob.getMoveControl().setWantedPosition(g.x, g.y, g.z, speed);   // 很近又找不到路：直接挪过去
                } else if (++failures >= 3) {
                    reason = "fail.gdynworld.no_path";
                    return Status.FAILURE;
                }
            } else {
                failures = 0;
            }
        }
        return Status.RUNNING;
    }

    @Override
    public void stop(Mob mob) {
        if (planned != null) {
            mob.getNavigation().stop();
            planned = null;
        }
    }

    @Override
    public void resumed(Mob mob) {
        planned = null;
    }

    @Override
    public long body() {
        return BodyParts.LEGS.bit();
    }

    @Override
    public String phase() {
        return entity != null ? "phase.gdynworld.approaching" : "phase.gdynworld.pathing";
    }

    @Override
    public String failReason() {
        return reason;
    }

    @Override
    public boolean endless() {
        return endless;
    }

    @Override
    public String kind() {
        return "mob_move";
    }
}
