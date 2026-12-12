package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.exec.Branch;
import com.gaodynasty.gdynworld.internal.exec.Execs;
import com.gaodynasty.gdynworld.internal.exec.Executor;
import net.minecraft.world.entity.LivingEntity;

/**
 * 给任何实体下行为树：NPC、玩家、原版和模组的 {@link net.minecraft.world.entity.Mob} 都有同一种执行器（命令区、常驻区、部位仲裁）。
 * 节点用通用组合（{@link com.gaodynasty.gdynworld.internal.exec.Behaviors}）和通用移动（{@link Go}）就能一份写法到处用。
 * <p>
 * 原版生物有活时，占腿期间原版的移动类目标让开，命令区有活期间原版不自己换目标；没活了原版 AI 照常。
 * 玩家占腿时键盘移动断掉，占手时不能挖、放、攻击、用物品。别的活体（盔甲架……）没有执行器，下令返回 false。
 */
public final class Orders {
    private Orders() {}

    /** 替换命令区里部位冲突的（像新命令）。返回仲裁接受没有。 */
    public static <A extends LivingEntity> boolean order(A e, Behavior<A> tree) {
        return submit(e, Branch.of(tree).origin(Command.script(Command.Enqueue.REPLACE)));
    }

    /** 插到还没开始的命令前面（像 F）。 */
    public static <A extends LivingEntity> boolean front(A e, Behavior<A> tree) {
        return submit(e, Branch.of(tree).origin(Command.script(Command.Enqueue.FRONT)));
    }

    /** 排到队尾（像 Shift）；部位不冲突就马上同时做。 */
    public static <A extends LivingEntity> boolean queue(A e, Behavior<A> tree) {
        return submit(e, Branch.of(tree).origin(Command.script(Command.Enqueue.APPEND)));
    }

    /** 常驻分支（平时等着、要动手时报部位）：同一个 {@code key} 替换旧的。听令时暂停。 */
    public static <A extends LivingEntity> boolean resident(A e, String key, int priority, Behavior<A> tree) {
        return submit(e, Branch.of(tree).resident().key(key).priority(priority).origin(Command.autonomy()));
    }

    /** 拆掉一个常驻分支。 */
    public static void removeResident(LivingEntity e, String key) {
        Executor<LivingEntity> ex = Execs.ifAny(e);
        if (ex != null) {
            ex.abortWhere(b -> b.key().equals(key), null);
        }
    }

    /** 撤掉命令区的分支。 */
    public static void stop(LivingEntity e) {
        Executor<LivingEntity> ex = Execs.ifAny(e);
        if (ex != null) {
            ex.stop(Command.script(Command.Enqueue.REPLACE));
        }
    }

    /** 命令区有没有活。 */
    public static boolean busy(LivingEntity e) {
        Executor<LivingEntity> ex = Execs.ifAny(e);
        return ex != null && ex.hasOrders();
    }

    /** 被行为树占着的部位（{@link BodyParts} 位掩码）。 */
    public static long held(LivingEntity e) {
        return Execs.held(e);
    }

    private static <A extends LivingEntity> boolean submit(A e, Branch<A> b) {
        Executor<A> ex = Execs.of(e);
        return ex != null && ex.submit(b);
    }
}
