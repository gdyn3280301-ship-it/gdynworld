package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.exec.Behaviors;
import com.gaodynasty.gdynworld.internal.mob.MobMove;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.move.MoveTree;
import com.gaodynasty.gdynworld.internal.player.PlayerMove;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Function;

/**
 * 通用移动节点：一份写法，谁执行就按谁走。节点开始时看执行者是什么：
 * <ul>
 *   <li>NPC：普通移动子树（寻路、清障、命令修饰、移动方式 {@link MoveModes} 都照旧）；</li>
 *   <li>玩家：用 NPC 的寻路算路线，客户端按路线自动走（键盘移动断掉）；</li>
 *   <li>原版和模组的 {@link Mob}：它自己的原版导航（飞的、游的各用各的）。</li>
 * </ul>
 * 都占腿。{@code reach}：离目标多近算到。目标实体没了（死了、换维度）判失败 {@code fail.gdynworld.target_lost}。
 * 别的活体（盔甲架这种）走不了，判失败 {@code fail.gdynworld.cannot_move}。
 */
public final class Go {
    private Go() {}

    /** 走到某点附近（{@code reach} 格内）结束。 */
    public static <A extends LivingEntity> Behavior<A> to(Vec3 pos, double reach) {
        return new Dispatch<>(e -> pos, null, reach, false, 1);
    }

    /** 跑过去（玩家疾跑、原版生物加速；NPC 按自己的移动速度）。 */
    public static <A extends LivingEntity> Behavior<A> runTo(Vec3 pos, double reach) {
        return new Dispatch<>(e -> pos, null, reach, false, 1.3F);
    }

    /** 追到实体身边（{@code reach} 格内）结束。 */
    public static <A extends LivingEntity> Behavior<A> approach(Entity target, double reach) {
        return new Dispatch<>(e -> target.position(), target, reach, false, 1);
    }

    /** 一直跟着实体（不会自己结束，下一个命令顶替它）。 */
    public static <A extends LivingEntity> Behavior<A> follow(Entity target, double reach) {
        return new Dispatch<>(e -> target.position(), target, reach, true, 1);
    }

    /** 定身 {@code ticks} 刻（占腿：玩家键盘移动断掉，NPC 和原版生物原地不动）。 */
    public static <A extends LivingEntity> Behavior<A> root(int ticks) {
        return Behaviors.uses(BodyParts.LEGS.bit(), Behaviors.<A>waitTicks("phase.gdynworld.rooted", ticks, a -> {}));
    }

    /** 开始时按执行者的类型建实际的移动节点，其余全部转给它；到没到、目标在不在由这一层统一判断。 */
    private static final class Dispatch<A extends LivingEntity> implements Behavior<A> {
        private final Function<LivingEntity, Vec3> goal;
        @Nullable
        private final Entity entity;
        private final double reach;
        private final boolean endless;
        private final float speed;
        @Nullable
        private Behavior<LivingEntity> inner;
        @Nullable
        private String reason;

        Dispatch(Function<LivingEntity, Vec3> goal, @Nullable Entity entity, double reach, boolean endless, float speed) {
            this.goal = goal;
            this.entity = entity;
            this.reach = Math.max(0.5, reach);
            this.endless = endless;
            this.speed = speed;
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        @Nullable
        private Behavior<LivingEntity> build(LivingEntity actor) {
            Behavior b;
            if (actor instanceof GdynNpc npc) {
                b = entity == null && !endless && reach <= 0.5
                        ? MoveTree.goTo(goal.apply(npc), java.util.Set.of())
                        : MoveTree.follow(n -> lost(n) ? null : goal.apply(n), reach, entity != null);
            } else if (actor instanceof ServerPlayer) {
                b = new PlayerMove(p -> goal.apply(p), entity, reach, endless, speed);
            } else if (actor instanceof Mob) {
                b = new MobMove(m -> goal.apply(m), entity, reach, endless, speed);
            } else {
                b = null;
            }
            return b;
        }

        private boolean lost(LivingEntity actor) {
            return entity != null && (!entity.isAlive() || entity.isRemoved() || entity.level() != actor.level());
        }

        @Override
        public void start(A actor) {
            reason = null;
            inner = build(actor);
            if (inner != null) {
                inner.start(actor);
            }
        }

        @Override
        public Status tick(A actor) {
            if (inner == null) {
                reason = "fail.gdynworld.cannot_move";
                return Status.FAILURE;
            }
            if (lost(actor)) {
                reason = "fail.gdynworld.target_lost";
                return Status.FAILURE;
            }
            if (!endless && actor.position().distanceTo(goal.apply(actor)) <= reach) {
                return Status.SUCCESS;
            }
            Status s = inner.tick(actor);
            return s == Status.SUCCESS && endless ? Status.RUNNING : s;
        }

        @Override
        public void stop(A actor) {
            if (inner != null) {
                inner.stop(actor);
                inner = null;
            }
        }

        @Override
        public void resumed(A actor) {
            if (inner != null) {
                inner.resumed(actor);
            }
        }

        @Override
        public long body() {
            return BodyParts.LEGS.bit();
        }

        @Override
        public long fullBody() {
            return BodyParts.LEGS.bit();
        }

        @Override
        public String phase() {
            return inner != null ? inner.phase() : entity != null ? "phase.gdynworld.approaching" : "phase.gdynworld.pathing";
        }

        @Override
        public String failReason() {
            return reason != null ? reason : inner != null ? inner.failReason() : null;
        }

        @Override
        public boolean endless() {
            return endless;
        }

        @Override
        public String kind() {
            return "move";
        }

        @Override
        public boolean expanded() {
            return inner != null;
        }

        @Override
        @SuppressWarnings("unchecked")
        public List<? extends Behavior<A>> children() {
            return inner != null ? List.of((Behavior<A>) (Behavior<?>) inner) : List.of();
        }
    }
}
