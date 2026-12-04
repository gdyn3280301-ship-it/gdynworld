package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.AttackTask;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * NPC作为规则列表( “ reflexes ”) 单独做什么，而不是在 NPC 周围散布代码。 规则只检查一个事件，并且可能用任务来回答。 规则只有在事件发生，而 NPC 自由反应时才会被问到( 单独，
 * 或忙于自己选择的东西— 在执行指令时永远不要)。 最高优先优先优先。第一个答案获胜。
 * <p>
 * 内置只有「被打了还手」（优先级 12，比搬运急）。空闲主动寻敌由内置规则脚本 core:BasicCombat 登记（6），可以关掉或换掉。
 * 优先级和 Autonomy 是同一条尺子。脚本用 {@code Reactions} 按 ID 登记、撤掉。
 */
public final class Reflexes {
    public enum Event { HURT, IDLE_SECOND }

    /** 一个规则。{@code other}是攻击者 HURT, null否则。 */
    @FunctionalInterface
    public interface Reflex {
        @Nullable
        NpcTask react(GdynNpc npc, Event event, @Nullable LivingEntity other);
    }

    private record Entry(String id, int priority, Reflex reflex) {}

    private static final List<Entry> RULES = new ArrayList<>();

    static {
        register("lordera:retaliate", 12, (npc, event, other) -> event == Event.HURT && other != null && other != npc && other.isAlive()
                && !(other instanceof Player) && !(other instanceof GdynNpc) ? new AttackTask(other, true) : null);
    }

    private Reflexes() {}

    /** 按 ID 登记（同 ID 替换）。 */
    public static synchronized void register(String id, int priority, Reflex reflex) {
        RULES.removeIf(e -> e.id().equals(id));
        RULES.add(new Entry(id, priority, reflex));
        RULES.sort(Comparator.comparingInt(Entry::priority).reversed());
    }

    public static synchronized void unregister(String id) {
        RULES.removeIf(e -> e.id().equals(id));
    }

    /**
     * 询问规则：从最急的问起，只问比手上的事更急的（{@link com.gaodynasty.gdynworld.api.script.Autonomy#beats}），
     * 第一个给出任务的去做。听令的 NPC 不会被问（不自动打人，被打也不还手）。
     */
    public static void fire(GdynNpc npc, Event event, @Nullable LivingEntity other) {
        if (!npc.freeToReact()) {
            return;
        }
        int busy = npc.taskPriority();
        for (Entry e : List.copyOf(RULES)) {
            if (!com.gaodynasty.gdynworld.api.script.Autonomy.beats(e.priority(), busy)) {
                return; // 后面的更不急
            }
            NpcTask task = e.reflex().react(npc, event, other);
            if (task != null) {
                npc.runAutonomous(task, e.priority());
                return;
            }
        }
    }
}
