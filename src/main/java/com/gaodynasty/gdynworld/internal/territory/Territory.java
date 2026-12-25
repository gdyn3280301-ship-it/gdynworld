package com.gaodynasty.gdynworld.internal.territory;

import com.gaodynasty.gdynworld.api.script.PerLevel;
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

/**
 * 按建筑归属计算区块领地。已激活的建筑在其类型规定的半径内为所有者的阵营主张区块。半径为 0 时仅主张建筑自身所在区块，基础小屋就是如此。没有阵营时由所有者个人主张，
 * 见 {@link Factions#ownerKey}。一个主张方表示领地，多个表示边境，零个表示荒野。
 * <p>
 * 源于建筑物 (没有任何额外的东西被保存),只有建筑物改变时才重建。
 */
public final class Territory {
    /** 当建筑物类型未知时， */
    public static final int CLAIM_RADIUS = 1;

    /** 一个玩家看到的 区块。仅添加 (ordinal是同步的). */
    public enum Status { WILD, MINE, OTHERS, CONTESTED }

    private static final Map<ServerLevel, Map<Long, Set<String>>> CLAIMS = PerLevel.map();

    private Territory() {}

    /** 建筑物 (或党派成员) 改变：在下一次使用时，要求重新构建。 */
    public static void invalidate(ServerLevel level) {
        CLAIMS.remove(level);
    }

    public static void invalidateAll() {
        CLAIMS.clear();
    }

    /** 要求区块的所有人钥匙(“f:red”),“p:uuid”。 */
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

    /** 不管 区块是单独这个玩家 (派系) 的土地：建造那里从来没有时间限制。 */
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
                String key = b.activated() ? b.ownerKey(factions) : null;
                if (key == null) {
                    continue;
                }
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
