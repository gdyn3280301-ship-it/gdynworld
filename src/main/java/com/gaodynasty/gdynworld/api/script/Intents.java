package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.script.IntentTable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 预告：一个子行为宣告「要打这里了，{@code ticks} 刻后落下」。一份声明（{@link IntentSpec}）三个用途：
 * <ul>
 *   <li><b>画面</b>：客户端收到一次就自己画到落地（默认地面红圈，也可以自己的着色器或客户端脚本），不用另放特效；</li>
 *   <li><b>AI</b>：范围里的实体上挂的脚本收到 {@code onThreat(自己, 预告)}，用 {@link Intent#react} 约好快落地时躲、挡、跑；</li>
 *   <li><b>命中</b>：落地时 {@link Intent#hits()} 按同一个形状算打到谁。也可以不用，自己算伤害，预告只管警告。</li>
 * </ul>
 * 一个技能可以有任意段，每段自己的形状、标签（近战、必中……）、外观和时间。
 * <pre>{@code
 * Intent i = Intents.announce(SLAM, npc, npc.position(), npc.getLookAngle(), 20)
 *         .onImpact(hit -> hit.hitEnemies().forEach(e -> e.hurt(npc.damageSources().mobAttack(npc), 8)));
 *
 * // 行为树里：开始时预告，被打断就撤回（成功结束不撤，弹道还在飞）
 * Intent.Ref ref = new Intent.Ref();
 * Intents.during(ref, me -> Intents.announce(BOLT, me, me.getEyePosition(), aim, 16), Nodes.waitTicks("charge", 16, me -> {}))
 * }</pre>
 * 开销：声明建一次；每个预告在核心表里占一格（数组，槽位复用），反应挂在时间轮上；只通知覆盖区块里挂了 {@code onThreat} 的实体，
 * 只发给附近看得见的玩家。没人看、没人听的预告只是表里一格。
 */
public final class Intents {
    private Intents() {}

    /** 在 {@code at} 预告，朝 {@code dir}，{@code ticks} 刻后落地。施放者可以是 null（陷阱、环境）。 */
    public static Intent announce(IntentSpec spec, @Nullable Entity caster, Vec3 at, Vec3 dir, int ticks) {
        return new Intent(IntentTable.announce(spec, caster, (ServerLevel) (caster != null ? caster.level() : null), at, dir, ticks));
    }

    /** 同上，没有施放者时给维度。 */
    public static Intent announce(IntentSpec spec, ServerLevel level, Vec3 at, Vec3 dir, int ticks) {
        return new Intent(IntentTable.announce(spec, null, level, at, dir, ticks));
    }

    /** 冲着一个目标：跟着它走、它就是 {@link Intent#target()}（单体技能；要锁定位置时 {@link Intent#lock()}）。 */
    public static Intent announce(IntentSpec spec, Entity caster, LivingEntity target, int ticks) {
        Vec3 dir = target.position().subtract(caster.position());
        Intent i = announce(spec, caster, target.position(), dir.lengthSqr() > 1.0E-6 ? dir.normalize() : caster.getLookAngle(), ticks);
        return i.follow(target).target(target);
    }

    /**
     * 行为树节点：开始时调 {@code announce} 预告（结果放进 {@code ref}，后面的步骤用），然后跑 {@code child}。
     * 中途被停下或失败就撤回；成功结束不撤（让它照约好的时间落地，或者后面的步骤 {@link Intent#impactNow}）。
     */
    public static <A> Behavior<A> during(Intent.Ref ref, Function<A, Intent> announce, Behavior<A> child) {
        return new Announcing<>(ref, announce, child);
    }

    /** NPC 节点版。 */
    public static Node during(Intent.Ref ref, Function<GdynNpc, Intent> announce, Node child) {
        return Node.of(new Announcing<>(ref, announce, child));
    }

    /** 这个维度里正在进行、覆盖着 {@code e} 的预告（主动查：比如走位时避开红圈）。 */
    public static List<Intent> covering(LivingEntity e) {
        return IntentTable.covering(e);
    }

    /** 这个维度里所有正在进行的预告。 */
    public static void forEach(ServerLevel level, Consumer<Intent> action) {
        IntentTable.forEach(level, action);
    }

    private static final class Announcing<A> implements Behavior<A> {
        private final Intent.Ref ref;
        private final Function<A, Intent> announce;
        private final Behavior<A> child;
        private boolean done;

        Announcing(Intent.Ref ref, Function<A, Intent> announce, Behavior<A> child) {
            this.ref = ref;
            this.announce = announce;
            this.child = child;
        }

        @Override
        public void start(A a) {
            done = false;
            ref.set(announce.apply(a));
            child.start(a);
        }

        @Override
        public Status tick(A a) {
            Status s = child.tick(a);
            if (s == Status.SUCCESS) {
                done = true;
            } else if (s != Status.RUNNING) {
                withdraw();
                done = true;
            }
            return s;
        }

        @Override
        public void stop(A a) {
            child.stop(a);
            if (!done) {
                withdraw();
            }
        }

        private void withdraw() {
            Intent i = ref.get();
            if (i != null) {
                i.withdraw();
            }
        }

        @Override
        public String phase() {
            return child.phase();
        }

        @Override
        public long body() {
            return child.body();
        }

        @Override
        public long fullBody() {
            return child.fullBody();
        }

        @Override
        public void resumed(A a) {
            child.resumed(a);
        }

        @Override
        @Nullable
        public BlockPos displayTarget() {
            return child.displayTarget();
        }

        @Override
        public String work() {
            return child.work();
        }

        @Override
        public java.util.List<? extends Behavior<A>> children() {
            return java.util.List.of(child);
        }
    }
}
