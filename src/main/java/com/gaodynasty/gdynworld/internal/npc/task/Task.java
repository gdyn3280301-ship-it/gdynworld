package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 共享任务：目标一样的 NPC 在同一个任务里（十个人打同一个敌人 = 一个「攻击它」任务，各打各的，但一起管理）。
 * <ul>
 *   <li>种类 + 身份参数（{@link Key}）只用来查询；新建、加入都是显式的（{@link TaskManager#create} / {@link TaskManager#join}），复用不复用由调用方定。</li>
 *   <li>每个参与者有自己的行为（{@link #behaviour}）：自己的行为树、路径、进度。共享逻辑每刻只跑一次（{@link #tickShared}）。</li>
 *   <li>一个人退出只清理他自己那份（{@link #onLeave}）；任务在目标完成时结束（{@link #finished}），没人时默认也结束。</li>
 *   <li>要把一批人分成几个任务（比如分打五个目标），在技能的 cast 里分几次提交就行。</li>
 * </ul>
 */
public abstract class Task {
    /** 任务身份：种类 + 身份参数。身份参数用 equals 比较；每批独立的任务用一个新对象当身份。 */
    public record Key(String kind, Object identity) {}

    public final UUID id = UUID.randomUUID();
    public final Key key;
    protected final ServerLevel level;
    private final Set<UUID> participants = new LinkedHashSet<>();
    /** 下了命令、排在队里还没轮到的人（也让任务保持存活）。 */
    private final Set<UUID> pending = new LinkedHashSet<>();

    protected Task(ServerLevel level, Key key) {
        this.level = level;
        this.key = key;
        this.createdAt = level.getGameTime();
    }

    /**
     * 父任务（上层任务派出来的、或者被上层任务收养的才有；可以有好几个，上层任务自己也可以有父任务）。
     * 所有父任务都结束了，这个任务才跟着取消。普通命令、技能、调度建的任务没有父任务。
     */
    final Set<UUID> parents = new LinkedHashSet<>();

    public Set<UUID> parents() {
        return Collections.unmodifiableSet(parents);
    }

    /** 引擎用：上层任务做好以后不会有人「加入」它，标记一下，免得被当成没人用的空任务清掉。 */
    protected final void markInUse() {
        everJoined = true;
    }

    public Set<UUID> participants() {
        return Collections.unmodifiableSet(participants);
    }

    /** 这个参与者自己要做的（每人一份）。 */
    protected abstract NpcTask behaviour(GdynNpc npc);

    /** 这个人加入后预计要的身体部位（建一个行为看声明，不开始）。 */
    public long plannedBody(GdynNpc npc) {
        try {
            NpcTask probe = behaviour(npc);
            return probe != null ? probe.plannedBody(npc) : com.gaodynasty.gdynworld.api.script.BodyParts.whole();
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

    /** 共享逻辑，每刻一次（不管有几个参与者）。 */
    protected void tickShared() {}

    /** 共享目标完成了（目标死了、工地建完了……）。 */
    public abstract boolean finished();

    /** 没人参与时也留着（比如工地）。默认没人就结束。 */
    protected boolean keepWhenEmpty() {
        return false;
    }

    /** 最多几个人（默认不限）。 */
    public int capacity() {
        return Integer.MAX_VALUE;
    }

    private boolean cancelled;
    /** 有人加入或登记待加入过。 */
    private boolean everJoined;
    /** 建好的游戏刻（没人用的空任务过一会儿清掉）。 */
    final long createdAt;

    /** 有人加入或登记过没有。 */
    final boolean everJoined() {
        return everJoined;
    }

    /** 取消整个任务（玩家取消工地、目标作废）：参与者的那份在下一刻结束。 */
    public void cancel() {
        cancelled = true;
    }

    public boolean cancelled() {
        return cancelled;
    }

    /** 任务已经结束（完成、取消，或者没人了）。 */
    public final boolean ended() {
        return dead();
    }

    // ---- 引擎用 ----

    final boolean add(GdynNpc npc) {
        everJoined = true;
        if (!participants.add(npc.getUUID())) {
            return false;
        }
        onJoin(npc);
        return true;
    }

    final void remove(GdynNpc npc) {
        if (participants.remove(npc.getUUID())) {
            onLeave(npc);
        }
    }

    final boolean dead() {
        if (cancelled || finished()) {
            return true;
        }
        // 没人了就结束——但只在有人参与过之后（刚建好、还没人加入的不算；没人用的由任务管理器过一会儿清掉）
        return everJoined && participants.isEmpty() && pending.isEmpty() && !keepWhenEmpty();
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

    /** 参与者 + 待加入的。 */
    final Set<UUID> everyone() {
        Set<UUID> all = new LinkedHashSet<>(participants);
        all.addAll(pending);
        return all;
    }
}
