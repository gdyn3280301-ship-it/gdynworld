package com.gaodynasty.gdynworld.internal.npc.ai;

import com.gaodynasty.gdynworld.api.script.Relation;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;

/**
 * 原版的开门（村民那一套：走到门口开、走过去关），只开手能开的门（原版只认木门这类），并且门所在的建筑得是自己能用的：
 * 自己这一方、盟友的或者无主的；别人的建筑的门不开。寻路时能不能穿门由寻路事件的 {@code openDoors} 定。
 */
public final class NpcOpenDoorGoal extends OpenDoorGoal {
    private final GdynNpc npc;

    public NpcOpenDoorGoal(GdynNpc npc) {
        super(npc, true);
        this.npc = npc;
    }

    @Override
    public boolean canUse() {
        if (!npc.horizontalCollision && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.reactiveOptimization())
            return false;
        return super.canUse() && mayOpen(npc,doorPos);
    }

    public static boolean mayOpen(GdynNpc npc, net.minecraft.core.BlockPos doorPos) {
        if (!(npc.level() instanceof ServerLevel level)) {
            return false;
        }
        BuildingInstance b = BuildingManager.get(level).at(doorPos);
        if (b == null) {
            return true;   // 野外的门
        }
        var factions = Factions.get(level.getServer());
        Relation rel = factions.relation(npc.ownerKey(), b.ownerKey(factions));
        return rel.friendly() || rel == Relation.NONE;
    }
}
