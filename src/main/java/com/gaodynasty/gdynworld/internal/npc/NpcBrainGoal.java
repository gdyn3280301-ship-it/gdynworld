package com.gaodynasty.gdynworld.internal.npc;

import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * 推进 NPC 的执行器（{@link com.gaodynasty.gdynworld.internal.exec.Executor}）：命令区和常驻区都有东西时每刻一次。
 * 不占原版目标的移动 / 视线标志；忙着的时候由 {@link Busy} 占住，免得原版的东张西望打断。
 */
public class NpcBrainGoal extends Goal {
    private final GdynNpc npc;

    public NpcBrainGoal(GdynNpc npc) {
        this.npc = npc;
        setFlags(EnumSet.noneOf(Flag.class));
    }

    @Override
    public boolean canUse() {
        return npc.exec().hasWork();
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
        npc.tickTasks();   // 仲裁资源、推进分支（出错统一清理）
        npc.refreshTaskTarget();
    }

    /** 忙着（命令区有事、常驻区在动手）时占住移动和视线。 */
    public static final class Busy extends Goal {
        private final GdynNpc npc;

        public Busy(GdynNpc npc) {
            this.npc = npc;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return npc.exec().engaged();
        }

        @Override
        public boolean canContinueToUse() {
            return canUse();
        }
    }
}
