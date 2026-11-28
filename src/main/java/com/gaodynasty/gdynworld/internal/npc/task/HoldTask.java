package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.Nodes;
import com.gaodynasty.gdynworld.internal.npc.ai.TreeTask;
import com.gaodynasty.gdynworld.internal.npc.ai.Weapons;

/**
 * Hold position: {@code select(enemy within my weapon's reach → fight it without moving, otherwise → guard)}.
 * Lasts until another order.
 */
public class HoldTask extends TreeTask {
    private static final int SCAN_INTERVAL = 10;

    public HoldTask() {
        this(new Fight.Target());
    }

    private HoldTask(Fight.Target target) {
        super(Nodes.select(
                Nodes.when(npc -> scan(npc, target), Fight.engage(target, false)),
                Nodes.otherwise(Moves.guard())));
    }

    private static boolean scan(GdynNpc npc, Fight.Target target) {
        double reach = Weapons.of(npc).reach(npc);
        var t = target.get(npc);
        if (t != null && t.distanceTo(npc) <= reach + 1.0) {
            return true;
        }
        target.set(npc.tickCount % SCAN_INTERVAL == 0 ? Fight.nearestEnemy(npc, reach) : null);
        return target.present(npc);
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.HOLDING;
    }
}
