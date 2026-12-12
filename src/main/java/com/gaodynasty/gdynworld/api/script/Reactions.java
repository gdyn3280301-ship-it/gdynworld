package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Reflexes;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import net.minecraft.world.entity.LivingEntity;

import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * NPC 的反应（反射）：某件事发生、NPC 有空反应时问一下，可以回一个任务。优先级和 {@link Autonomy} 是同一把尺子，
 * 只有比手上的事更急的才会被问；听令（H）的 NPC 不会被问。核心内置「被打了还手」（12）。
 * 看到敌人时的反应用 {@link Targeting#onSighted}（通知式，不轮询；空闲主动寻敌由内置规则脚本 {@code core:BasicCombat} 这样登记）。
 * {@link #onIdle} 是每秒问一次，只适合真的要定时做的事。
 * <pre>{@code
 * @Override public void onAttach(MinecraftServer server) {
 *     Reactions.onIdle("mymod:patrol", 3, npc -> nextPatrolStep(npc));   // 每秒问一次闲着的 NPC
 * }
 * @Override public void onDetach(MinecraftServer server) { Reactions.remove("mymod:patrol"); }
 * }</pre>
 */
public final class Reactions {
    private Reactions() {}

    /** 闲着的时候（每秒问一次）。 */
    public static void onIdle(String id, int priority, Function<GdynNpc, Node> react) {
        Reflexes.register(id, priority, Reflexes.Event.IDLE_SECOND, (npc, event, other) -> react.apply(npc));
    }

    /** 被打的时候（{@code attacker} 是打它的）。 */
    public static void onHurt(String id, int priority, BiFunction<GdynNpc, LivingEntity, Node> react) {
        Reflexes.register(id, priority, Reflexes.Event.HURT, (npc, event, other) -> other != null ? react.apply(npc, other) : null);
    }

    /**
     * 晚一点再反应（比如后台寻敌回来了）：和当时问反应一样复核一遍（不在听令、没有玩家命令、比手上的事急），成立就做。返回做没做。
     */
    public static boolean react(GdynNpc npc, int priority, com.gaodynasty.gdynworld.internal.npc.ai.Node task) {
        return react(npc, priority, null, task);
    }

    /** 带任务类型：先问愿不愿意（{@link Consider}），按调过的急迫比手上的事。 */
    public static boolean react(GdynNpc npc, int priority, @org.jetbrains.annotations.Nullable String work,
                                com.gaodynasty.gdynworld.internal.npc.ai.Node task) {
        if (npc.isRemoved() || !npc.freeToReact() || !Autonomy.beats(priority, npc.taskPriority())) {
            return false;
        }
        Consider c = Consider.of(npc, work, Consider.Source.SELF, null, null, priority, 0);
        int p = c.adjustedPriority(priority);
        return c.accepted() && Autonomy.beats(p, npc.taskPriority()) && npc.runAutonomous(task, p, work);
    }

    public static void remove(String id) {
        Reflexes.unregister(id);
    }
}
