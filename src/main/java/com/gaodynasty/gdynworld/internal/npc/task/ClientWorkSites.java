package com.gaodynasty.gdynworld.internal.npc.task;

import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 客户知道的 工地 (dig/build) 在它的尺寸，填写的 {@link WorkSites.SyncPayload}. 简单的数据，没有客户类。
 */
public final class ClientWorkSites {
    private static volatile List<WorkSites.SyncPayload.Site> sites = List.of();
    private static volatile Map<BlockPos, WorkSites.SyncPayload.Site> byBlock = Map.of();

    private ClientWorkSites() {}

    public static List<WorkSites.SyncPayload.Site> sites() {
        return sites;
    }

    /** 方块属于的地点，或 null. */
    @Nullable
    public static WorkSites.SyncPayload.Site siteAt(BlockPos pos) {
        return byBlock.get(pos);
    }

    static void set(List<WorkSites.SyncPayload.Site> list) {
        Map<BlockPos, WorkSites.SyncPayload.Site> index = new HashMap<>();
        for (WorkSites.SyncPayload.Site site : list) {
            for (BlockPos pos : site.blocks()) {
                index.put(pos, site);
            }
        }
        sites = List.copyOf(list);
        byBlock = index;
    }
}
