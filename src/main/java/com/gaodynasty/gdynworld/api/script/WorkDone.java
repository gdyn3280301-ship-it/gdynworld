package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.exec.Branch;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import org.jetbrains.annotations.Nullable;


/**
 * 任务结束事件：NPC 命令区里一个带任务类型（{@link Work}）的分支开始过、现在结束了（成功、失败、被撤）。
 * 经验、职业熟练度、疲劳这类玩法由附属在这里记，核心只发事件：
 * <pre>{@code
 * @Override public void onAttach(MinecraftServer server) {
 *     own(WorkDone.DONE.on(e -> { if (e.success()) XP.set(e.npc(), XP.get(e.npc()) + e.ticks() / 20f); }));   // 挂载摘掉时撤
 * }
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

    /** 一次结束。 */
    public static final Signal<Event> DONE = new Signal<>("lordera:work_done");

    private WorkDone() {}

    /** 核心在分支结束时调用。 */
    public static void fire(GdynNpc npc, String work, Branch<?> b, long ticks) {
        if (!DONE.listened()) {
            return;
        }
        Event e = new Event(npc, work, b.state(), b.reason(), ticks, b.origin().source());
        DONE.emit(e);
    }
}
