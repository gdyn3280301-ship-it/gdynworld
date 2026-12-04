package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 队列里的一步「加入任务」：下命令时已经显式新建或查到了任务（这个人先登记为待加入），轮到它（{@link #start}）时按任务 ID 加入，然后跑这个参与者自己的行为。
 * 结束、被打断、被顶替时退出任务（只清理自己那份）。任务结束了（目标死了）这一步也就结束。
 */
public final class JoinTask implements NpcTask {
    private final UUID taskId;
    /** 排队时画在哪（加入前还不知道行为）。 */
    @Nullable
    private final BlockPos where;
    @Nullable
    private Task task;
    @Nullable
    private NpcTask inner;
    private boolean failed;
    @Nullable
    private String failReason;

    /** 加入一个已有任务（任务由调用方显式新建或查到）。 */
    public JoinTask(UUID taskId, @Nullable BlockPos where) {
        this.taskId = taskId;
        this.where = where;
    }

    @Override
    public void start(GdynNpc npc) {
        TaskManager m = TaskManager.get((ServerLevel) npc.level());
        TaskManager.JoinResult r = m.join(taskId, npc);
        task = r.task();
        if (task == null) {
            failed = true;
            failReason = r.reason();
            return;
        }
        inner = task.behaviour(npc);
        inner.start(npc);
    }

    @Override
    public boolean tick(GdynNpc npc) {
        if (inner == null) {
            return true;
        }
        if (task.finished() || task.cancelled()) {
            return true; // 共享目标完成了（比如目标死了）
        }
        return inner.tick(npc);
    }

    @Override
    public void stop(GdynNpc npc) {
        if (inner != null) {
            inner.stop(npc);
        }
        if (task != null) {
            TaskManager.get((ServerLevel) npc.level()).leave(task, npc);
        }
    }

    /** 没轮到就被清出队列：撤掉「待加入」。 */
    @Override
    public void dropped(GdynNpc npc) {
        Task t = TaskManager.get((ServerLevel) npc.level()).byId(taskId);
        if (t != null) {
            TaskManager.get((ServerLevel) npc.level()).unpend(t, npc);
        }
    }

    @Nullable
    public Task task() {
        return task;
    }

    @Override
    public NpcActivity activity() {
        return inner != null ? inner.activity() : NpcActivity.MOVING;
    }

    @Override
    public String phase() {
        return inner != null ? inner.phase() : "";
    }

    @Override
    @Nullable
    public BlockPos displayTarget() {
        BlockPos t = inner != null ? inner.displayTarget() : null;
        return t != null ? t : where;
    }

    @Override
    public int color() {
        return inner != null ? inner.color() : 0;
    }

    @Override
    public String label() {
        return inner != null ? inner.label() : "";
    }

    @Override
    public boolean endless() {
        return inner != null && inner.endless();
    }

    @Override
    public boolean automatic() {
        return inner != null && inner.automatic();
    }

    @Override
    public boolean succeeded() {
        return !failed && (inner == null || inner.succeeded());
    }

    @Override
    @Nullable
    public String failReason() {
        return failReason != null ? failReason : inner != null ? inner.failReason() : null;
    }

    @Override
    public long body() {
        return inner != null ? inner.body() : NpcTask.super.body();
    }

    /** 还没加入：按任务给这个人的行为预计（只看声明的部位，不开始）。 */
    @Override
    public long plannedBody(GdynNpc npc) {
        if (inner != null) {
            return inner.body();
        }
        if (predicted == Long.MIN_VALUE) {   // 预计一次就记住（等待期间每刻仲裁都要问，不每次建行为）
            Task t = TaskManager.get((ServerLevel) npc.level()).byId(taskId);
            predicted = t != null ? t.plannedBody(npc) : NpcTask.super.body();
        }
        return predicted;
    }

    /** 加入前预计的部位（Long.MIN_VALUE = 还没算）。 */
    private long predicted = Long.MIN_VALUE;
}
