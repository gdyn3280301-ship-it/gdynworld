package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * 单个定制目标：运行 NPC当前的 {@link NpcTask}. 所有 NPC行为超出 原版基础 (游泳，周围看) 通过任务，所以这保持小。
 */
public class NpcBrainGoal extends Goal {
    private final GdynNpc npc;

    public NpcBrainGoal(GdynNpc npc) {
        this.npc = npc;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return npc.currentTask() != null || npc.hasConcurrent();
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        npc.tickTasks();   // 仲裁身体部位、推进并发项和主任务（出错统一清理）
        npc.refreshTaskTarget();
    }
}
