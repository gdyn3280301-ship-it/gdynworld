package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/**
 * 区块普查：每个区块里的活体（NPC、生物、玩家）列表，按需查、缓存 {@value #MAX_AGE} 刻。同一片地方几百个 NPC 找敌人、
 * 区域战斗做决策都读这一份，不再每人做一次范围查询。列表里的实体位置是实时的（存的是引用），只是「谁在这个区块」最多晚半秒。
 * 只普查已加载的区块；很久没人问的区块记录过一会儿清掉。
 * <pre>{@code
 * for (LivingEntity e : ChunkCensus.around(level, npc.position(), 24, e -> Fight.isEnemy(npc, e))) { ... }
 * List<LivingEntity> here = ChunkCensus.in(level, chunkLong);
 * }</pre>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ChunkCensus {
    public static final int MAX_AGE = 10;
    private static final int FORGET_AFTER = 200;

    private record Entry(long at, List<LivingEntity> living) {}

    private static final Map<ServerLevel, Map<Long, Entry>> CACHE = new WeakHashMap<>();

    private ChunkCensus() {}

    /** 这个区块里的活体（没加载的区块是空的）。 */
    public static List<LivingEntity> in(ServerLevel level, long chunk) {
        Map<Long, Entry> map = CACHE.computeIfAbsent(level, l -> new HashMap<>());
        long now = level.getGameTime();
        Entry e = map.get(chunk);
        if (e != null && now - e.at() < MAX_AGE) {
            return e.living();
        }
        int cx = ChunkPos.getX(chunk), cz = ChunkPos.getZ(chunk);
        if (!level.hasChunk(cx, cz)) {
            map.remove(chunk);
            return List.of();
        }
        AABB box = new AABB(cx << 4, level.getMinBuildHeight(), cz << 4, (cx << 4) + 16, level.getMaxBuildHeight(), (cz << 4) + 16);
        List<LivingEntity> living = level.getEntitiesOfClass(LivingEntity.class, box, LivingEntity::isAlive);
        map.put(chunk, new Entry(now, living));
        return living;
    }

    /** 以 {@code center} 为中心、{@code range} 格内的活体（按区块取普查，再按实时位置筛距离和条件）。 */
    public static List<LivingEntity> around(ServerLevel level, Vec3 center, double range, Predicate<LivingEntity> filter) {
        List<LivingEntity> out = new ArrayList<>();
        double r2 = range * range;
        int x0 = (int) Math.floor((center.x - range) / 16), x1 = (int) Math.floor((center.x + range) / 16);
        int z0 = (int) Math.floor((center.z - range) / 16), z1 = (int) Math.floor((center.z + range) / 16);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (LivingEntity e : in(level, ChunkPos.asLong(x, z))) {
                    if (e.isAlive() && !e.isRemoved() && e.distanceToSqr(center) <= r2 && filter.test(e)) {
                        out.add(e);
                    }
                }
            }
        }
        return out;
    }

    @SubscribeEvent
    static void onTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % FORGET_AFTER != 0) {
            return;
        }
        Map<Long, Entry> map = CACHE.get(level);
        if (map != null) {
            long now = level.getGameTime();
            map.values().removeIf(e -> now - e.at() > FORGET_AFTER);
        }
    }
}
