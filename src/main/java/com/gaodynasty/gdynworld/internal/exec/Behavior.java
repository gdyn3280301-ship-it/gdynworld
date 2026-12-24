package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * 统一行为树的节点，执行者类型是 {@code A}（NPC、建筑、上层调度者）。NPC 的节点就是 {@code Node}（{@code Behavior<GdynNpc>}）。
 * 节点每刻推进一步：没完返回 {@link Status#RUNNING}，完了返回 {@link Status#SUCCESS} / {@link Status#FAILURE}，
 * 条件不满足、这一步不用做返回 {@link Status#SKIPPED}。
 * <p>
 * 传播规则（{@link Behaviors} 的组合都按这个）：
 * <ul>
 *   <li>顺序：子节点成功或跳过就接着下一个，失败就失败；全部跳过算跳过。</li>
 *   <li>回退：子节点成功就成功，失败或跳过就试下一个，都不行算失败。</li>
 *   <li>并行：按策略（全部 / 任一）结束；跳过的子节点算已结束、不影响成败。</li>
 *   <li>取消：执行器调根节点的 {@link #stop}，组合节点把还在跑的子节点一路停下。被取消的分支状态是 ABORTED。</li>
 * </ul>
 * 节点只在执行器推进它的时候改世界；结构修改（加分支、删分支）一律交给执行器，在安全点提交。
 */
public interface Behavior<A> {
    enum Status { RUNNING, SUCCESS, FAILURE, SKIPPED }

    /** 没声明资源：沿用外层的（分支默认全身）。 */
    long INHERIT = -1L;

    /** 第一次推进前调（重新开始时再调一次）。 */
    /** 这棵树是什么任务类型（{@code api.script.Work}）；分支没写类型时读这里（技能外包的那一层报技能声明的）。 */
    @org.jetbrains.annotations.Nullable
    default String work() {
        return null;
    }

    default void start(A actor) {}

    Status tick(A actor);

    /** 结束或被打断时调（释放导航、预约这类东西）。 */
    default void stop(A actor) {}

    /** 正在做什么（语言键，最深的在跑的节点），没有就是空串。 */
    default String phase() {
        return "";
    }

    /**
     * 这一刻要占的资源（执行者自己的资源掩码：NPC 是身体部位 {@code BodyParts}，建筑是工位）。组合节点报当前在跑的子节点的。
     * 阶段变了由执行器先放掉旧的再整组申请新的。只应该在自己被推进时变：等着的不会每刻再问，外面的事让它变了要调 {@code Executor.wake()}。
     */
    default long body() {
        return INHERIT;
    }

    /** 全程可能用到的资源（严格型并发按它错开）。默认就是现在的。 */
    default long fullBody() {
        return body();
    }

    /** 被更急的抢走资源、暂停过，现在拿回来了：恢复动作或重算路径（导航在暂停时已经交出去了）。 */
    default void resumed(A actor) {}

    /** 显示用：这一步在地图上在哪。没有就是 null（执行器用下令时记的位置）。 */
    @Nullable
    default BlockPos displayTarget() {
        return null;
    }

    /** 显示用：活动类型。null = 沿用外层。 */
    @Nullable
    default NpcActivity activity() {
        return null;
    }

    /** 失败的原因（语言键），没有就是 null。分支结束时告诉下令的人。 */
    @Nullable
    default String failReason() {
        return null;
    }

    /**
     * 还没开始时预计全程要的资源（排队按部位判断：和前面的不冲突就马上并发做）。默认是 {@link #fullBody}；
     * 加入分组这种开始前还不知道子树的节点按执行者预测。
     */
    default long plannedBody(A actor) {
        return fullBody();
    }

    // ---- 根下第一层分支的显示（客户端任务栏、路线编号），组合节点转发给子节点 ----

    /** 名字的语言键（技能、交互的名字）。空串就只写编号。 */
    default String label() {
        return "";
    }

    /** 路线颜色（ARGB），0 = 按活动类型。 */
    default int color() {
        return 0;
    }

    /** 永远不会自己结束（待命、巡逻）：排在后面的命令直接顶替它。 */
    // ---- 只读查看（调试、创造附属的行为树视图；不展开、不触发回调） ----

    /** 子节点（只读；懒展开子树没展开时是空的）。 */
    default java.util.List<? extends Behavior<A>> children() {
        return java.util.List.of();
    }

    /** 节点种类（顺序、回退、守卫……；叶子默认 "node"）。 */
    default String kind() {
        String n = getClass().getSimpleName();
        return n.isEmpty() ? "node" : n;
    }

    /** 稳定节点 ID（{@code Nodes.id} 包过的才有）。 */
    @Nullable
    default String nodeId() {
        return null;
    }

    /** 展开了没有（懒展开子树没开始时是 false）。 */
    default boolean expanded() {
        return true;
    }

    /** 这个节点自己的参数表（{@code withParams} 才有）。 */
    default java.util.Map<String, Object> params() {
        return java.util.Map.of();
    }

    default boolean endless() {
        return false;
    }
}
