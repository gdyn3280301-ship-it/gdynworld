package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;

/**
 * NPC 的自主决策（参照 RimWorld 的「征召」和思考树）。NPC 自己会做的事都在一条优先级上比：
 * <pre>
 *   CRITICAL 20  十万火急：自救、饿得快死了 —— 连玩家的命令都能打断（做完接着做那个命令）
 *   ORDER    15  玩家的命令
 *   HIGH     10  工地等料、快饿了、被打了还手（12）
 *   NORMAL    5  一般的调度活、修建筑、看见敌人去打（6）
 *   LOW       1  有空再说
 * </pre>
 * 新的事比手上的<b>更急</b>才换（{@link #beats}）；手上是玩家命令时只有比命令还急的（{@link Urgency#CRITICAL}）才行。
 * <p>
 * <b>听令</b>（按 H 切换）：NPC 只做玩家的命令，上面这些自主的事一概不做——不领调度活、不自动打人、被动技能不自动放、不自救。
 * 军队就该这样：不会自己跑回村里搬砖。被动技能想在听令时也生效（比如再生这种天赋），写 {@code @Effect(whileObeying = true)}。
 * <p>
 * 脚本控制调度器的办法：
 * <ul>
 *   <li>效用 AI 的自动技能可用 {@code @Effect(auto = true, urgency = Urgency.CRITICAL)} 声明任务优先级，类内用 {@code utility} 评分；</li>
 *   <li>不接某些活：NPC 脚本重写 {@code acceptsJob}（比如卫兵不搬东西）；</li>
 *   <li>自己提出要做一件事：{@link #propose}（比如 {@code @Update} 里发现着火了就逃跑）。</li>
 * </ul>
 */
public final class Autonomy {
    /** 玩家命令的优先级。 */
    public static final int ORDER = 15;

    /** 自主任务的提交方式，身体部位由 NPC 任务系统统一分配。 */
    public enum Dispatch {
        /** 能和主任务同时做时优先并发，否则按主任务优先级处理。 */
        AUTO,
        /** 放入并发队列，等身体部位可用再推进。 */
        CONCURRENT,
        /** 按主任务优先级处理。 */
        PRIMARY
    }

    private Autonomy() {}

    /** 优先级 {@code priority} 的事能不能换掉手上优先级 {@code busy} 的（闲着是 -1）。 */
    public static boolean beats(int priority, int busy) {
        if (busy < 0) {
            return true;
        }
        if (busy >= ORDER) {
            return priority > ORDER; // 玩家的命令：只有比命令还急的
        }
        return priority > busy;
    }

    /** 在听令（按了 H）。 */
    public static boolean obeying(GdynNpc npc) {
        return npc.obeying();
    }

    /** 手上的事有多急（闲着 -1，玩家命令 {@link #ORDER}）。 */
    public static int busy(GdynNpc npc) {
        return npc.taskPriority();
    }

    /** 提出自主地做一件事：比手上的急、又不在听令，就马上做。返回做没做。 */
    public static boolean propose(GdynNpc npc, Urgency urgency, NpcTask task) {
        return npc.runAutonomous(task, urgency.priority);
    }

    /** 同上，用精确的优先级。 */
    public static boolean propose(GdynNpc npc, int priority, NpcTask task) {
        return npc.runAutonomous(task, priority);
    }
}
