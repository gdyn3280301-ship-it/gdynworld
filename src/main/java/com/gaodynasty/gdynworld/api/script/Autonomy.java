package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;

/**
 * NPC 的自主决策（参照 RimWorld 的「征召」和思考树）。NPC 自己会做的事都在一条优先级上比：
 * <pre>
 *   CRITICAL 20  十万火急：自救、饿得快死了 —— 连玩家的命令都能打断（做完接着做那个命令）
 *   ORDER    15  玩家的命令
 *   HIGH     10  工地等料、快饿了、被打了还手（12）
 *   NORMAL    5  一般的调度活、修建筑、看见敌人去打（6）
 *   LOW       1  有空再说
 * </pre>
 * 新的事比手上<b>身体部位冲突</b>的事更急才接（{@link #beats}）；部位不冲突的同时做（走路时吃东西）。手上是玩家命令时只有比命令还急的
 * （{@link Urgency#CRITICAL}）才行，命令暂停、做完接着做。所有这些都是 NPC 执行器命令区里的分支（{@code npc.exec()}）。
 * <p>
 * <b>听令</b>（按 H 切换）：NPC 只做玩家的命令，上面这些自主的事一概不做——不领调度活、不自动打人、被动技能不自动放、不自救。
 * 打开 H 时正在做的自主分支、上层派的分支撤掉（上层收到 ABORTED 回执），常驻区（需求、反射）暂停，关掉 H 后接着跑。
 * 军队就该这样：不会自己跑回村里搬砖。被动技能想在听令时也生效（比如再生这种天赋），写 {@code @Effect(whileObeying = true)}。
 * <p>
 * 脚本控制调度器的办法：
 * <ul>
 *   <li>一直在判断的自主行为（自救、自己吃东西）写成常驻分支：{@code Tasks.resident(npc, 键, 优先级, 行为树)}；</li>
 *   <li>不接某些活：NPC 脚本重写 {@code acceptsJob}（比如卫兵不搬东西）；</li>
 *   <li>自己提出要做一件事：{@link #propose}（比如 {@code @Update} 里发现着火了就逃跑）。</li>
 * </ul>
 * 自主的事（提出、看见敌人、闲着时的反应）和调度派的活都先过 {@link Consider} 打分：附属在那里按任务类型、精力、职业改意愿或否决。
 * 玩家命令和被打还手不打分。
 */
public final class Autonomy {
    /** 玩家命令的优先级。 */
    public static final int ORDER = 15;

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

    /**
     * 提出自主地做一件事：先问愿不愿意（{@link Consider}，修改点 {@code lordera:decide/score}，任务类型不明），
     * 再按调过的急迫比手上冲突的事，不在听令就马上做（部位不冲突就同时做）。返回做没做。
     */
    public static boolean propose(GdynNpc npc, Urgency urgency, Node task) {
        return propose(npc, urgency.priority, null, task);
    }

    /** 同上，用精确的优先级。 */
    public static boolean propose(GdynNpc npc, int priority, Node task) {
        return propose(npc, priority, null, task);
    }

    /** 带任务类型（{@link Work}）：附属能按类型改意愿（累了不想干活、矿工不想主动打仗）。 */
    public static boolean propose(GdynNpc npc, Urgency urgency, @org.jetbrains.annotations.Nullable String work, Node task) {
        return propose(npc, urgency.priority, work, task);
    }

    public static boolean propose(GdynNpc npc, int priority, @org.jetbrains.annotations.Nullable String work, Node task) {
        Consider c = Consider.of(npc, work, Consider.Source.SELF, null, null, priority, 0);
        return c.accepted() && npc.runAutonomous(task, c.adjustedPriority(priority), work);
    }
}
