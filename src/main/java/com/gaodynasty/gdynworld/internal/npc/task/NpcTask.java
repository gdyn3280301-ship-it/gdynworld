package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * One unit of work an NPC is doing. Player commands and (later) jobs claimed from buildings are
 * both tasks, so the NPC has a single execution path. Tasks know nothing about buildings.
 * <p>
 * Server side only.
 */
public interface NpcTask {
    /** Called once when the NPC takes this task. */
    default void start(GdynNpc npc) {}

    /** Called every tick while this is the current task. Return true when finished. */
    boolean tick(GdynNpc npc);

    /** Called when the task finishes, is replaced, or is cancelled. */
    default void stop(GdynNpc npc) {}

    /** What the NPC is shown as doing. */
    NpcActivity activity();

    /** The shared work site this task belongs to, if any (so cancelling the site can stop it). */
    @Nullable
    default WorkSite workSite() {
        return null;
    }

    /** Lang key of the step it is on right now (shown as "Activity › Phase"), or "". */
    default String phase() {
        return "";
    }

    /** True for tasks the NPC took by itself (reflexes); any order replaces them, and they never queue. */
    default boolean automatic() {
        return false;
    }

    /** Where the task is headed, shown to players as a waypoint line. Null if it has no place. */
    @Nullable
    default BlockPos displayTarget() {
        return null;
    }
}
