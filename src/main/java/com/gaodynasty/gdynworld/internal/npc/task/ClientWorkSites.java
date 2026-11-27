package com.gaodynasty.gdynworld.internal.npc.task;

import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the client knows about work sites (dig/build) in its dimension, filled by
 * {@link WorkSites.SyncPayload}. Plain data, no client-only classes.
 */
public final class ClientWorkSites {
    private static volatile List<WorkSites.SyncPayload.Site> sites = List.of();
    private static volatile Map<BlockPos, WorkSites.SyncPayload.Site> byBlock = Map.of();

    private ClientWorkSites() {}

    public static List<WorkSites.SyncPayload.Site> sites() {
        return sites;
    }

    /** The site this block belongs to, or null. */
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
