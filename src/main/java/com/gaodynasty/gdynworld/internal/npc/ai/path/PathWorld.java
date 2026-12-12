package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.api.script.Relation;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.DigTask;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 寻路器（{@link NpcNodeEvaluator}）除方块以外要问的事：走法、带没带垫脚方块、哪里是建筑、门能不能开、挖一格多快。
 * 两种：{@link #live}（主线程直接问世界）和 {@link PathJob}（后台寻路用，主线程下单时拍好的）。
 */
public interface PathWorld {
    PathPolicy policy();

    boolean hasBridgeBlock();

    /** 这里是不是某座建筑的范围（建筑里不挖、不垫）。 */
    boolean inBuilding(BlockPos pos);

    /** 这扇门能不能走（别人建筑的门当墙）。 */
    boolean doorAllowed(BlockPos pos);

    /** 挖这一格每刻的进度（0 = 挖不动）。 */
    float digPerTick(BlockGetter level, BlockPos pos, BlockState state);

    /** 主线程：直接问世界（同步寻路用）。 */
    static PathWorld live(GdynNpc npc, ServerLevel server) {
        return new PathWorld() {
            private DigTask.DigSpeed dig;

            public PathPolicy policy() {
                return npc.pathPolicy();
            }

            public boolean hasBridgeBlock() {
                return Clearing.bridgeBlock(npc) != null;
            }

            public boolean inBuilding(BlockPos pos) {
                return BuildingManager.get(server).at(pos) != null;
            }

            public boolean doorAllowed(BlockPos pos) {
                BuildingInstance b = BuildingManager.get(server).at(pos);
                return b == null || allowed(npc, server, b);
            }

            public float digPerTick(BlockGetter level, BlockPos pos, BlockState state) {
                if (dig == null) {
                    dig = DigTask.DigSpeed.of(npc, false);
                }
                return dig.perTick(level, pos, state);
            }
        };
    }

    /** 友方或无主建筑的门能走。 */
    static boolean allowed(GdynNpc npc, ServerLevel server, BuildingInstance b) {
        Factions factions = Factions.get(server.getServer());
        Relation rel = factions.relation(npc.ownerKey(), b.ownerKey(factions));
        return rel.friendly() || rel == Relation.NONE;
    }
}
