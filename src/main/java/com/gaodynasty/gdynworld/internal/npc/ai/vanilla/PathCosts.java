package com.gaodynasty.gdynworld.internal.npc.ai.vanilla;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.level.pathfinder.PathType;

import java.util.EnumMap;
import java.util.Map;

/**
 * 寻路代价的适配器：这一次走法对原版寻路代价（{@code setPathfindingMalus}）的覆盖，结束时恢复。
 * 游泳就是把水的代价设成 0，原版寻路自己会规划水路；实际怎么游是原版的上浮逻辑。一个实例跟着一棵移动子树，放回池子前要 {@link #restore}。
 */
public final class PathCosts {
    private final Map<PathType, Float> previous = new EnumMap<>(PathType.class);

    /** 覆盖代价（已经覆盖过的类型保留最早的原值）。 */
    public void apply(GdynNpc npc, Map<PathType, Float> costs) {
        costs.forEach((type, cost) -> {
            previous.putIfAbsent(type, npc.getPathfindingMalus(type));
            npc.setPathfindingMalus(type, cost);
        });
    }

    /** 恢复覆盖前的代价。 */
    public void restore(GdynNpc npc) {
        previous.forEach(npc::setPathfindingMalus);
        previous.clear();
    }
}
