package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.TreeTask;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Walk to a point: just the {@link Moves#goTo} step (phases: pathing, arriving). */
public class MoveTask extends TreeTask {
    private final Vec3 target;
    private final com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy;

    public MoveTask(Vec3 target) {
        this(target, com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.BRIDGE);
    }

    /** {@code policy}: what it may change to get there (a plain move bridges; Ctrl + right-click also digs). */
    public MoveTask(Vec3 target, com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy policy) {
        super(Moves.goTo(target));
        this.target = target;
        this.policy = policy;
    }

    /** Ordinary moves may bridge gaps and jump up, but not dig through the player's terrain. */
    @Override
    public void start(com.gaodynasty.gdynworld.internal.npc.GdynNpc npc) {
        npc.setPathPolicy(policy);
        super.start(npc);
    }

    public Vec3 target() {
        return target;
    }

    @Override
    public NpcActivity activity() {
        return policy.dig ? NpcActivity.CLEARING : NpcActivity.MOVING;
    }

    @Override
    public BlockPos displayTarget() {
        return BlockPos.containing(target);
    }
}
