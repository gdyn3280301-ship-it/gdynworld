package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Reflexes;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.world.entity.LivingEntity;

import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * NPC 的反应（反射）：某件事发生、NPC 有空反应时问一下，可以回一个任务。优先级和 {@link Autonomy} 是同一把尺子，
 * 只有比手上的事更急的才会被问；听令（H）的 NPC 不会被问。核心内置「被打了还手」（12）；空闲主动寻敌（6）由内置规则脚本
 * {@code core:BasicCombat} 登记，可以关掉或换成自己的。
 * <pre>{@code
 * @Override public void onAttach(MinecraftServer server) {
 *     Reactions.onIdle("mymod:guard", 6, npc -> {                 // 每秒问一次闲着的 NPC
 *         LivingEntity e = Targeting.find(npc);
 *         return e != null ? Tasks.attack(e) : null;
 *     });
 * }
 * @Override public void onDetach(MinecraftServer server) { Reactions.remove("mymod:guard"); }
 * }</pre>
 */
public final class Reactions {
    private Reactions() {}

    /** 闲着的时候（每秒问一次）。 */
    public static void onIdle(String id, int priority, Function<GdynNpc, NpcTask> react) {
        Reflexes.register(id, priority, (npc, event, other) -> event == Reflexes.Event.IDLE_SECOND ? react.apply(npc) : null);
    }

    /** 被打的时候（{@code attacker} 是打它的）。 */
    public static void onHurt(String id, int priority, BiFunction<GdynNpc, LivingEntity, NpcTask> react) {
        Reflexes.register(id, priority, (npc, event, other) -> event == Reflexes.Event.HURT && other != null ? react.apply(npc, other) : null);
    }

    public static void remove(String id) {
        Reflexes.unregister(id);
    }
}
