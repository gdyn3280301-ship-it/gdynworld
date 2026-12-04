package custom;

import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.Relation;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** 初级供电规则。各矿业建筑共用按区块划分的能源站缓存。 */
final class MiningPower {
    private static final String STATION = "gdynworld:basic_energy_station";
    private static final int REFRESH_TICKS = 40;
    private static final Map<ServerLevel, Coverage> CACHE = new WeakHashMap<>();

    private record Coverage(long tick, Map<Long, List<String>> ownersByChunk) {}

    private MiningPower() {}

    static boolean available(ServerLevel level, BuildingInstance building) {
        Factions factions = Factions.get(level.getServer());
        String owner = building.ownerKey(factions);
        if (owner == null || owner.isEmpty()) {
            return false;
        }
        long tick = level.getGameTime();
        Coverage coverage = CACHE.get(level);
        if (coverage == null || tick < coverage.tick() || tick - coverage.tick() >= REFRESH_TICKS) {
            coverage = collect(level, factions, tick);
            CACHE.put(level, coverage);
        }
        ChunkPos center = new ChunkPos(building.bounds().getCenter());
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long key = ChunkPos.asLong(center.x + dx, center.z + dz);
                for (String supplier : coverage.ownersByChunk().getOrDefault(key, List.of())) {
                    if (factions.relation(owner, supplier) == Relation.SELF) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static Coverage collect(ServerLevel level, Factions factions, long tick) {
        Map<Long, List<String>> owners = new HashMap<>();
        for (BuildingInstance station : Gdyn.Buildings.ofType(level, STATION)) {
            var center = station.bounds().getCenter();
            if (!level.isLoaded(center) || !station.functional() || station.demolishing()) {
                continue;
            }
            String owner = station.ownerKey(factions);
            if (owner != null && !owner.isEmpty()) {
                owners.computeIfAbsent(new ChunkPos(center).toLong(), key -> new ArrayList<>()).add(owner);
            }
        }
        return new Coverage(tick, owners);
    }
}
