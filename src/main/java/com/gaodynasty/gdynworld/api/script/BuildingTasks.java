package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.exec.Branch;

/**
 * 建筑自己的行为树：和 NPC、上层调度者同一个执行器（命令区 + 常驻区、仲裁、资源、共享工位、只读快照）。
 * 只有规则复杂、要自己按步骤推进的建筑（攻城器械、按阶段生产、守城塔的轮流开火）才需要；普通建筑没有执行器、不花时间。
 * 节点用通用的 {@code Behaviors}（顺序、回退、守卫、等待、预约共享工位……），执行者是 {@link BuildingInstance}。
 * 建筑的「部位」由脚本自己定（比如第 0 位炮台、第 1 位工坊），节点 {@code body()} 报要哪几位，同时能做的错开或并行。
 * <pre>{@code
 * BuildingTasks.resident(b, "mymod:volley", Autonomy.NORMAL, Behaviors.sequence(
 *         Behaviors.waitTicks("", 40, x -> {}),
 *         Behaviors.run("", x -> fire(x))));
 * }</pre>
 */
public final class BuildingTasks {
    private BuildingTasks() {}

    /** 下一棵树（脚本来源，按入队方式；返回仲裁接受没有）。 */
    public static boolean order(BuildingInstance b, Behavior<BuildingInstance> tree, Command.Enqueue enqueue) {
        return b.exec().submit(Branch.of(tree).origin(Command.script(enqueue)));
    }

    /** 装一个常驻分支（同一个 key 替换旧的），比如定时开火、按阶段生产。 */
    public static boolean resident(BuildingInstance b, String key, int priority, Behavior<BuildingInstance> tree) {
        return b.exec().submit(Branch.of(tree).resident().key(key).priority(priority).origin(Command.autonomy()));
    }

    /** 拆掉一个常驻分支。 */
    public static void removeResident(BuildingInstance b, String key) {
        var e = b.execIfAny();
        if (e != null) {
            e.abortWhere(br -> key.equals(br.key()), null);
        }
    }

    /** 深层改树（同 {@link Tasks#swap}）。返回改了几个分支。 */
    public static int swap(BuildingInstance b, String nodeId, java.util.function.UnaryOperator<Behavior<BuildingInstance>> with) {
        var e = b.execIfAny();
        if (e == null) {
            return 0;
        }
        int n = 0;
        for (var list : java.util.List.of(e.commands(), e.residents())) {
            for (var br : java.util.List.copyOf(list)) {
                if (e.swap(br, nodeId, with, Command.script(Command.Enqueue.REPLACE))) {
                    n++;
                }
            }
        }
        return n;
    }

    /** 撤掉命令区。 */
    public static void stop(BuildingInstance b) {
        var e = b.execIfAny();
        if (e != null) {
            e.stop(Command.script(Command.Enqueue.REPLACE));
        }
    }
}
