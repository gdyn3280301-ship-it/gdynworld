package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.exec.Branch;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 任务结束事件：NPC 命令区里一个带任务类型（{@link Work}）的分支开始过、现在结束了（成功、失败、被撤）。
 * 经验、职业熟练度、疲劳这类玩法由附属在这里记，核心只发事件：
 * <pre>{@code
 * @Override public void onAttach(MinecraftServer server) {
 *     WorkDone.on("mymod:xp", e -> { if (e.success()) XP.set(e.npc(), XP.get(e.npc()) + e.ticks() / 20f); });
 * }
 * @Override public void onDetach(MinecraftServer server) { WorkDone.remove("mymod:xp"); }
 * }</pre>
 * 分支的任务类型：派单、自主提出、技能（{@code @Effect(work = ...)}）时写的；没写的不发。常驻区（需求、反射的长期分支）不发。
 */
public final class WorkDone {
    /** 一次结束。{@code ticks} 从开始到结束的游戏刻，{@code source} 是谁让做的（玩家、脚本、自主、调度）。 */
    public record Event(GdynNpc npc, String work, Branch.State state, @Nullable String reason, long ticks, Command.Source source) {
        public boolean success() {
            return state == Branch.State.SUCCESS;
        }
    }

    private static final Map<String, Consumer<Event>> LISTENERS = new LinkedHashMap<>();
    private static volatile List<Consumer<Event>> snapshot = List.of();

    private WorkDone() {}

    public static synchronized void on(String id, Consumer<Event> listener) {
        LISTENERS.put(id, listener);
        snapshot = List.copyOf(LISTENERS.values());
    }

    public static synchronized void remove(String id) {
        LISTENERS.remove(id);
        snapshot = List.copyOf(LISTENERS.values());
    }

    /** 核心在分支结束时调用。 */
    public static void fire(GdynNpc npc, String work, Branch<?> b, long ticks) {
        List<Consumer<Event>> list = snapshot;
        if (list.isEmpty()) {
            return;
        }
        Event e = new Event(npc, work, b.state(), b.reason(), ticks, b.origin().source());
        for (Consumer<Event> l : list) {
            try {
                l.accept(e);
            } catch (RuntimeException ex) {
                com.mojang.logging.LogUtils.getLogger().error("WorkDone listener failed", ex);
            }
        }
    }
}
