package com.gaodynasty.gdynworld.internal.mob;

import com.gaodynasty.gdynworld.internal.exec.Behavior;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/**
 * 原版生物打指定目标：把它设成原版的攻击目标，打法照原版（近战、远程、爆炸都是它自己的目标在做）。不占部位，原版的攻击类目标照常跑；
 * 命令期间原版不会自己换目标（{@link MobExec}）。它自己的原版目标停着追不动时，用原版导航往目标那走。目标没了算完成。
 */
final class MobAttack implements Behavior<Mob> {
    private final LivingEntity target;

    MobAttack(LivingEntity target) {
        this.target = target;
    }

    @Override
    public void start(Mob mob) {
        mob.setTarget(target);
    }

    @Override
    public Status tick(Mob mob) {
        if (!target.isAlive() || target.isRemoved() || target.level() != mob.level()) {
            return Status.SUCCESS;
        }
        if (mob.getTarget() != target) {
            mob.setTarget(target);
        }
        if (mob.getNavigation().isDone() && mob.distanceToSqr(target) > 6.25 && mob.tickCount % 10 == 0) {
            mob.getNavigation().moveTo(target, 1.0);
        }
        return Status.RUNNING;
    }

    @Override
    public void stop(Mob mob) {
        if (mob.getTarget() == target) {
            mob.setTarget(null);
        }
    }

    @Override
    public String phase() {
        return "phase.gdynworld.approaching";
    }

    @Override
    public String kind() {
        return "mob_attack";
    }
}
