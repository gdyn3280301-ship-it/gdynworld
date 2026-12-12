package com.gaodynasty.gdynworld.internal.exec;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 分组（任务上下文）：一批执行实例共用的上下文，有 ID、可以共享状态（{@link #shared}）。十个人打同一个敌人 = 一个「攻击它」分组，
 * 各人的分支各跑各的子树，但一起归类、一起撤销。
 * <ul>
 *   <li>种类 + 身份参数（{@link Key}）只用来查询；新建、加入都是显式的（{@link Groups#create} / {@link Groups#join}），复用不复用由调用方定。</li>
 *   <li>分组<b>不</b>承担调度权和执行进度：谁去做由下令的、上层调度者定；进度在各人的节点和黑板里。施工格位认领、阵位这类协调状态由分组或工地服务持有。</li>
 *   <li>每个加入的人跑 {@link #member} 给的子树（带参数的子树：阵位、目标在建子树时填进去）。共享逻辑每刻只跑一次（{@link #tickShared}）。</li>
 *   <li>一个人退出只清理他自己那份（{@link #onLeave}）；分组在目标完成时结束（{@link #finished}），没人时默认也结束；整组撤销由显式命令发起（{@link #cancel}）。</li>
 * </ul>
 */
public abstract class Group {
    /** 身份：种类 + 身份参数。身份参数用 equals 比较；每批独立的分组用一个新对象当身份。 */
    public record Key(String kind, Object identity) {}

    public final UUID id = UUID.randomUUID();
    public final Key key;
    protected final ServerLevel level;
    /** 共享黑板（同组的执行实例都能读写）。 */
    public final Blackboard shared = new Blackboard();
    private final Set<UUID> members = new LinkedHashSet<>();
    /** 下了命令、排着还没轮到的人（也让分组保持存活）。 */
    private final Set<UUID> pending = new LinkedHashSet<>();
    private boolean cancelled;
    private boolean everJoined;
    final long createdAt;

    protected Group(ServerLevel level, Key key) {
        this.level = level;
        this.key = key;
        this.createdAt = level.getGameTime();
    }

    public ServerLevel level() {
        return level;
    }

    public Set<UUID> members() {
        return Collections.unmodifiableSet(members);
    }

    /** 不会有人「加入」的分组（只用来归类）建好时标记一下，免得被当成没人用的空分组清掉。 */
    protected final void markInUse() {
        everJoined = true;
    }

    /** 这个成员要跑的子树（每人一份，加入时建）。 */
    protected abstract Node member(GdynNpc npc);

    /** 加入后预计要的身体部位（建一个子树看声明，不开始）。 */
    public long plannedBody(GdynNpc npc) {
        try {
            Node probe = member(npc);
            long b = probe.plannedBody(npc);
            return b == Behavior.INHERIT ? com.gaodynasty.gdynworld.api.script.BodyParts.whole() : b;
        } catch (RuntimeException e) {
            return com.gaodynasty.gdynworld.api.script.BodyParts.whole();
        }
    }

    /** 能不能加入：不能就返回原因（语言键），能就是 null。 */
    @Nullable
    protected String eligible(GdynNpc npc) {
        return null;
    }

    protected void onJoin(GdynNpc npc) {}

    protected void onLeave(GdynNpc npc) {}

    /** 共享逻辑，每刻一次（不管有几个成员）。 */
    protected void tickShared() {}

    /** 共享目标完成了（目标死了、工地建完了……）。成员的分支跟着成功结束。 */
    public abstract boolean finished();

    /** 没人时也留着（比如工地）。默认没人就结束。 */
    protected boolean keepWhenEmpty() {
        return false;
    }

    /** 最多几个人（默认不限）。 */
    public int capacity() {
        return Integer.MAX_VALUE;
    }

    /** 撤销整组（玩家取消工地、目标作废）：成员的分支在下一刻被撤掉。 */
    public void cancel() {
        cancelled = true;
    }

    public boolean cancelled() {
        return cancelled;
    }

    /** 已经结束（完成、撤销，或者没人了）。 */
    public final boolean ended() {
        if (cancelled || finished()) {
            return true;
        }
        return everJoined && members.isEmpty() && pending.isEmpty() && !keepWhenEmpty();
    }

    // ---- Groups 用 ----

    final boolean everJoined() {
        return everJoined;
    }

    final boolean add(GdynNpc npc) {
        everJoined = true;
        if (!members.add(npc.getUUID())) {
            return false;
        }
        onJoin(npc);
        return true;
    }

    final void remove(GdynNpc npc) {
        if (members.remove(npc.getUUID())) {
            onLeave(npc);
        }
    }

    final void pend(UUID npc) {
        everJoined = true;
        pending.add(npc);
    }

    final void unpend(UUID npc) {
        pending.remove(npc);
    }

    final boolean isPending(UUID npc) {
        return pending.contains(npc);
    }

    final Set<UUID> everyone() {
        Set<UUID> all = new LinkedHashSet<>(members);
        all.addAll(pending);
        return all;
    }
}
