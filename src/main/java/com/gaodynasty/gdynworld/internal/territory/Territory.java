package com.gaodynasty.gdynworld.internal.territory;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Who a chunk belongs to. Every working (activated) building claims the chunks within its type's claim
 * radius (0 = only its own chunk; the basic hut claims just that) for its owner's faction (or for the owner alone if they
 * have none — see {@link Factions#ownerKey}). One claimant: its territory; several: a border; none: wild.
 * <p>
 * Derived from the buildings (nothing extra is saved), rebuilt only when buildings change.
 */
public final class Territory {
    /** Fallback when a building's type is unknown. */
    public static final int CLAIM_RADIUS = 1;

    /** A chunk as seen by one player. Append only (ordinal is synced). */
    public enum Status { WILD, MINE, OTHERS, CONTESTED }

    private static final Map<ServerLevel, Map<Long, Set<String>>> CLAIMS = new WeakHashMap<>();

    private Territory() {}

    /** Buildings (or faction membership) changed: claims are rebuilt on next use. */
    public static void invalidate(ServerLevel level) {
        CLAIMS.remove(level);
    }

    public static void invalidateAll() {
        CLAIMS.clear();
    }

    /** Owner keys claiming the chunk ("f:red", "p:uuid"). */
    public static Set<String> owners(ServerLevel level, ChunkPos chunk) {
        return claims(level).getOrDefault(chunk.toLong(), Set.of());
    }

    public static Status status(ServerLevel level, ChunkPos chunk, @Nullable UUID viewer) {
        Set<String> owners = owners(level, chunk);
        if (owners.isEmpty()) {
            return Status.WILD;
        }
        if (owners.size() > 1) {
            return Status.CONTESTED;
        }
        return owners.contains(Factions.get(level.getServer()).ownerKey(viewer)) ? Status.MINE : Status.OTHERS;
    }

    /** Whether the chunk is solely this player's (faction's) land: building there is never time-limited. */
    public static boolean isOwnLand(ServerLevel level, ChunkPos chunk, @Nullable UUID owner) {
        Set<String> owners = owners(level, chunk);
        return owner != null && owners.size() == 1 && owners.contains(Factions.get(level.getServer()).ownerKey(owner));
    }

    private static Map<Long, Set<String>> claims(ServerLevel level) {
        return CLAIMS.computeIfAbsent(level, l -> {
            Factions factions = Factions.get(l.getServer());
            var types = com.gaodynasty.gdynworld.internal.building.BuildingTypes.get(l.getServer());
            Map<Long, Set<String>> map = new HashMap<>();
            for (BuildingInstance b : BuildingManager.get(l).all()) {
                if (!b.activated() || b.owner() == null) {
                    continue;
                }
                String key = factions.ownerKey(b.owner());
                ChunkPos c = new ChunkPos(b.bounds().getCenter());
                var type = types.get(b.typeId());
                int r = type != null ? type.claimRadius() : CLAIM_RADIUS;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        map.computeIfAbsent(ChunkPos.asLong(c.x + dx, c.z + dz), k -> new HashSet<>()).add(key);
                    }
                }
            }
            return map;
        });
    }
}
