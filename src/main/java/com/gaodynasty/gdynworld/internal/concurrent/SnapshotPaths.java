package com.gaodynasty.gdynworld.internal.concurrent;

import java.lang.ref.WeakReference;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/** Direct-mapped worker cache scoped to one immutable region. Never retain a path job. */
public final class SnapshotPaths {
    private static final ThreadLocal<SnapshotPaths> LOCAL = ThreadLocal.withInitial(SnapshotPaths::new);
    private WeakReference<BlockGetter> owner = new WeakReference<>(null);
    private final long[] keys = new long[1024];
    private final PathType[] values = new PathType[1024];

    private SnapshotPaths() {}

    public static PathType get(BlockGetter level, BlockPos pos) {
        var cache = LOCAL.get();
        if (cache.owner.get() != level) {
            cache.owner = new WeakReference<>(level);
            java.util.Arrays.fill(cache.values, null);
        }
        long key = pos.asLong();
        int slot = (int)((key * 0x9E3779B97F4A7C15L) >>> 54);
        PathType result = cache.values[slot];
        if (result != null && cache.keys[slot] == key) return result;
        result = WalkNodeEvaluator.getPathTypeFromState(level, pos);
        if (cache.owner.get() == level) {
            cache.keys[slot] = key;
            cache.values[slot] = result;
        }
        return result;
    }
}
