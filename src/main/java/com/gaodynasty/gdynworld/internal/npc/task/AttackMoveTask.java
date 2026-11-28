package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.ai.TreeTask;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Attack-move (StarCraft's A-click): {@code select(enemy around → fight it, otherwise → walk on)}.
 * Done when it arrives.
 */
public class AttackMoveTask extends TreeTask {
    private static final int SCAN_INTERVAL = 10;

    private final Vec3 destination;
    private final Fight.Target target;

    public AttackMoveTask(Vec3 destination) {
        this(destination, new Fight.Target());
    }

    private AttackMoveTask(Vec3 destination, Fight.Target target) {
        super(Nodes.select(
                Nodes.when(npc -> scan(npc, target), Fight.engage(target, true)),
                Nodes.otherwise(Moves.goTo(destination))));
        this.destination = destination;
        this.target = target;
    }

    /** Keeps the current enemy while it lives and stays near; looks for a new one every half second. */
    private static boolean scan(GdynNpc npc, Fight.Target target) {
        var t = target.get(npc);
        if (t != null && t.distanceTo(npc) <= Fight.NOTICE_RANGE * 2) {
            return true;
        }
        if (npc.tickCount % SCAN_INTERVAL == 0) {
            target.set(Fight.nearestEnemy(npc, Fight.NOTICE_RANGE));
        } else {
            target.set(null);
        }
        return target.present(npc);
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.ATTACKING;
    }

    @Override
    public BlockPos displayTarget() {
        return BlockPos.containing(destination);
    }
}
