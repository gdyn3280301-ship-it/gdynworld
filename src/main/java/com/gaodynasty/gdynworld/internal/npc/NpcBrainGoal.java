package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * The single custom goal: runs the NPC's current {@link NpcTask}. All NPC behaviour beyond
 * vanilla basics (swimming, looking around) goes through tasks, so this stays tiny.
 */
public class NpcBrainGoal extends Goal {
    private final GdynNpc npc;

    public NpcBrainGoal(GdynNpc npc) {
        this.npc = npc;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return npc.currentTask() != null;
    }

    @Override
    public boolean canContinueToUse() {
        return npc.currentTask() != null;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        NpcTask task = npc.currentTask();
        if (task != null && task.tick(npc)) {
            npc.finishTask(task);
        }
        npc.refreshTaskTarget();
    }
}
