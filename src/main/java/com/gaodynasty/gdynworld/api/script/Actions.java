package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.exec.Edit;
import com.gaodynasty.gdynworld.internal.network.PosePayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * 自定义动作：原版姿势（{@link Pose#SWIMMING} 就是原版的趴下爬行，碰撞箱变矮、能钻一格高的洞；还有睡觉、潜行、鞘翅飞行、激流旋转……）
 * 加上可选的骨骼动画（{@link NpcAnimation}，客户端脚本 {@code ClientAnimations.register} 登记），占着声明的身体部位。
 * NPC、玩家、原版生物共用：
 * <pre>{@code
 * // 玩家技能：趴下 3 秒，占腿以外什么都不占（照样能走，原版爬行速度）
 * return Actions.act(Pose.SWIMMING, null, 60, 0);
 * // 翻滚：蹲姿 + 自己的翻滚动画，12 刻里占腿和手（这段时间键盘移动和用物品被断开）
 * return Actions.act(Pose.CROUCHING, ResourceLocation.parse("mypack:roll"), 12, BodyParts.LEGS.bit() | BodyParts.HANDS.bit());
 * // 一直趴着直到被打断 / Orders.stop
 * Orders.order(player, Actions.act(Pose.SWIMMING, null, 0, 0));
 * }</pre>
 * 身体部位按行为树统一仲裁：占着腿时玩家的键盘移动被断开、NPC 的移动等着；同一部位的新动作按优先级顶掉或排队。
 * 动作结束、被顶掉、被撤都会恢复原来的姿势、停掉动画。
 */
public final class Actions {
    private Actions() {}

    /**
     * 直接强制原版姿势（{@code null} 放开，回到原版自己算）。玩家两端一起设（原版 {@code setForcedPose}，原版按姿势算碰撞箱、
     * 速度、视角高度，挤不下就不会站起来）；别的实体直接设姿势。一般用 {@link #act}，它会在结束时放开。
     */
    public static void pose(LivingEntity e, @Nullable Pose pose) {
        if (e instanceof Player p) {
            p.setForcedPose(pose);
            if (p instanceof ServerPlayer sp) {
                PosePayload.send(sp, pose);
            }
        } else {
            e.setPose(pose != null ? pose : Pose.STANDING);
        }
    }

    /** 玩家现在被强制的姿势（没有是 null；别的实体返回 null）。 */
    @Nullable
    public static Pose forced(LivingEntity e) {
        return e instanceof Player p ? p.getForcedPose() : null;
    }

    /**
     * 一个动作节点：开始时换姿势、放动画，{@code ticks} 刻后成功结束（≤ 0 一直做到被撤），占 {@code body}（{@link BodyParts} 的位，0 = 不占）。
     * {@code pose}、{@code animation} 都可以是 null（只放动画 / 只换姿势）。
     */
    public static <A extends LivingEntity> Behavior<A> act(@Nullable Pose pose, @Nullable ResourceLocation animation, int ticks, long body) {
        return new Act<>(pose, animation, ticks, body);
    }

    // ---- 击倒 ----

    public enum DownPhase { FALL, RISE, UP }

    /** 倒了、开始爬起来、站好了。{@code way} 是倒下时被往哪推，格/秒。 */
    public record Downed(LivingEntity who, DownPhase phase, net.minecraft.world.phys.Vec3 way) {}

    /** 画面和音效挂这里，核心只管占手脚和什么时候起来。 */
    public static final Signal<Downed> DOWNED = new Signal<>("lordera:downed");

    /** 爬起来要几刻。 */
    public static final int RISE = 12;

    /**
     * 打倒：玩家、NPC、原版生物都一样，占着全身，停稳以后再躺 {@code lie} 刻，自己爬起来，接着做原来的事。
     * 已经倒着的重新算躺多久。不推它，速度由调用方给。飞着的、坐着的、没有执行器的倒不了，返回 false。
     *
     * @param way 从哪边来的力，格/秒，只给画面用
     */
    public static <A extends LivingEntity> boolean knockdown(A e, int lie, net.minecraft.world.phys.Vec3 way) {
        if (!(e.level() instanceof net.minecraft.server.level.ServerLevel) || !e.isAlive() || e.isPassenger() || e.isNoGravity() || e.isSpectator()
                || e instanceof Player p && (p.getAbilities().flying || p.isCreative())) return false;
        var ex = com.gaodynasty.gdynworld.internal.exec.Execs.of(e);
        if (ex == null) return false;
        var was = ex.byKey(Down.KEY);
        if (was != null && was.node() instanceof Down<?> d && d.again(lie)) return true;
        return ex.submit(com.gaodynasty.gdynworld.internal.exec.Branch.<A>of(new Down<>(Math.clamp(lie, 1, 600), way)).key(Down.KEY)
                .priority(Urgency.CRITICAL.priority).origin(Command.script(Command.Enqueue.FRONT)), Edit.Op.RUN);
    }

    /** 正倒着，还没站好。 */
    public static boolean down(LivingEntity e) {
        var ex = com.gaodynasty.gdynworld.internal.exec.Execs.ifAny(e);
        return ex != null && ex.byKey(Down.KEY) != null;
    }

    private static final class Down<A extends LivingEntity> implements Behavior<A> {
        static final String KEY = "lordera:down";
        /** 卡在斜坡上、水里漂着，最多这么久也要起来。 */
        private static final int MOST = 200;
        private final net.minecraft.world.phys.Vec3 way;
        private int lie, still, age, rise;
        private net.minecraft.world.phys.Vec3 was;

        Down(int lie, net.minecraft.world.phys.Vec3 way) {
            this.lie = lie;
            this.way = way;
        }

        boolean again(int more) {
            if (rise > 0) return false;
            lie = Math.max(lie, more);
            still = 0;
            return true;
        }

        @Override
        public void start(A actor) {
            was = actor.position();
            lay(actor, Pose.SWIMMING);
            DOWNED.emit(new Downed(actor, DownPhase.FALL, way));
        }

        /** 只有人形的躺下会变矮，别的生物没有这个姿势。 */
        private static void lay(LivingEntity e, @Nullable Pose pose) {
            if (e instanceof Player || e instanceof com.gaodynasty.gdynworld.internal.npc.GdynNpc) pose(e, pose);
        }

        @Override
        public Status tick(A actor) {
            if (!actor.isAlive()) return Status.FAILURE;
            if (rise > 0) return --rise == 0 ? Status.SUCCESS : Status.RUNNING;
            // 玩家的速度服务端不知道，看走了多远
            var now = actor.position();
            still = now.distanceToSqr(was) < 0.0036 ? still + 1 : 0;
            was = now;
            if (still >= lie || ++age >= MOST + lie) {
                rise = RISE;
                lay(actor, null);
                DOWNED.emit(new Downed(actor, DownPhase.RISE, way));
            }
            return Status.RUNNING;
        }

        @Override
        public void stop(A actor) {
            if (rise == 0) lay(actor, null);
            DOWNED.emit(new Downed(actor, DownPhase.UP, way));
        }

        @Override
        public long body() {
            return BodyParts.whole();
        }

        @Override
        public String phase() {
            return "phase.gdynworld.down";
        }
    }

    private static final class Act<A extends LivingEntity> implements Behavior<A> {
        private final Pose pose;
        private final ResourceLocation animation;
        private final int ticks;
        private final long body;
        private int left;
        private int instance;
        private Pose before;

        Act(@Nullable Pose pose, @Nullable ResourceLocation animation, int ticks, long body) {
            this.pose = pose;
            this.animation = animation;
            this.ticks = ticks;
            this.body = body;
        }

        @Override
        public void start(A actor) {
            left = ticks;
            if (pose != null) {
                before = forced(actor);
                pose(actor, pose);
            }
            if (animation != null) {
                instance = NpcAnimation.play(actor, animation, ticks);
            }
        }

        @Override
        public Status tick(A actor) {
            if (!actor.isAlive()) {
                return Status.FAILURE;
            }
            if (pose != null && actor instanceof Player p && p.getForcedPose() != pose) {
                pose(actor, pose);   // 换维度、别的东西改掉了：再设回来
            }
            return ticks > 0 && --left <= 0 ? Status.SUCCESS : Status.RUNNING;
        }

        @Override
        public void stop(A actor) {
            if (pose != null && (forced(actor) == pose || !(actor instanceof Player))) {
                pose(actor, before);
            }
            if (animation != null && instance != 0) {
                NpcAnimation.stop(actor, instance);
            }
        }

        @Override
        public long body() {
            return body;
        }

        @Override
        public String phase() {
            return "phase.gdynworld.acting";
        }
    }
}
