package com.gaodynasty.gdynworld.internal.concurrent;

import java.lang.ref.WeakReference;
import com.gaodynasty.gdynworld.internal.state.Burning;
import com.gaodynasty.gdynworld.internal.npc.ai.path.SnapshotRegion;
import net.minecraft.world.level.pathfinder.PathfindingContext;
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

    // Neighbour scans of adjacent walk nodes overlap; remember only proven neutral columns.
    private final long[] neutralColumns = new long[512];
    private final boolean[] known = new boolean[512];
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private int generation;

    private SnapshotPaths() {}

    private static SnapshotPaths current(BlockGetter level) {
        var cache = LOCAL.get();
        int age = Burning.age();
        if (cache.owner.get() != level || cache.generation != age) {
            cache.generation = age;
            java.util.Arrays.fill(cache.known, false);
            cache.owner = new WeakReference<>(level);
            java.util.Arrays.fill(cache.values, null);
        }
        return cache;
    }

    public static PathType get(BlockGetter level, BlockPos pos) {
        if (level instanceof SnapshotRegion region) {
            int entry = region.staticPath(pos, Burning.age());
            if (entry != 0) return SnapshotRegion.decode(entry);
        }
        return current(level).lookup(level, pos);
    }

    private PathType lookup(BlockGetter level, BlockPos pos) {
        long key = pos.asLong();
        int slot = (int)((key * 0x9E3779B97F4A7C15L) >>> 54);
        PathType result = values[slot];
        if (result != null && keys[slot] == key) return result;
        int before = generation;
        result = WalkNodeEvaluator.getPathTypeFromState(level, pos);
        if (owner.get() == level && generation == before) {
            keys[slot] = key;
            values[slot] = result;
        }
        return result;
    }

    /** Prove all 24 neighbours neutral. Complex blocks and fluids keep the full NeoForge scan. */
    public static boolean neutral(PathfindingContext context, int x, int y, int z) {
        BlockGetter level = context.level();
        SnapshotPaths cache = current(level);
        int age = cache.generation;
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) {
                if ((i | k) == 0) continue;
                if (!cache.neutralColumn(level, x+i, y, z+k)) return false;
            }
        }
        // NeoForge exposes the last position to subsequent path hooks.
        context.getPathTypeFromState(x+1, y+1, z+1);
        return age == Burning.age() && cache.owner.get() == level;
    }

    private boolean neutralColumn(BlockGetter level, int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        int slot = (int)((key * 0x9E3779B97F4A7C15L) >>> 55);
        if (known[slot] && neutralColumns[slot] == key) return true;
        int age = generation;
        for (int j = y-1; j <= y+1; j++) {
            cursor.set(x, j, z);
            if (!(level instanceof SnapshotRegion region)
                    || (region.staticPath(cursor, age) & SnapshotRegion.NEUTRAL) == 0) return false;
        }
        if (owner.get() != level || age != generation) return false;
        neutralColumns[slot] = key;
        known[slot] = true;
        return true;
    }
}
