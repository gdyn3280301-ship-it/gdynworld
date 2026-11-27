package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A shared piece of work in the world (dig these blocks, place those blocks), registered in
 * {@link WorkSites}: any number of NPCs can join it, players see and can cancel it. It ends when
 * the work is done or its last worker leaves.
 */
public interface WorkSite {
    enum Kind { DIG, BUILD }

    UUID id();

    Kind kind();

    /** Blocks still to be worked (for display). */
    List<BlockPos> remaining();

    /** The task an NPC gets when it joins this site. */
    NpcTask newTask();

    boolean isFinished();

    Set<Integer> workerIds();

    void join(GdynNpc npc);

    void leave(GdynNpc npc);
}
