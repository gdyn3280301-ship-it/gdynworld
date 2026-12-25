package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.ai.TargetWatch;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 区块普查：每个区块里的活体（NPC、生物、玩家），<b>按事件维护</b>——实体进世界、跨区块、离开世界时改一下对应区块的列表，
 * 查询时直接读，不做范围查询、不过期。同一片地方几百个 NPC 找敌人、区域战斗做决策都读这一份。
 * 实体跨区块时顺便通知在那块等敌人的 NPC（{@link Targeting#onSighted}），所以闲着的 NPC 不用轮询。
 * 列表里的实体位置是实时的（存的是引用）；读到的列表只读，不要改。
 * <pre>{@code
 * for (LivingEntity e : ChunkCensus.around(level, npc.position(), 24, e -> Fight.isEnemy(npc, e))) { ... }
 * List<LivingEntity> here = ChunkCensus.in(level, chunkLong);
 * }</pre>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ChunkCensus {
    private static final class Index {
        final Long2ObjectOpenHashMap<List<LivingEntity>> byChunk = new Long2ObjectOpenHashMap<>();
        final Reference2LongOpenHashMap<LivingEntity> chunkOf = new Reference2LongOpenHashMap<>();
    }

    private static final Map<ServerLevel, Index> INDEX = PerLevel.map();

    private ChunkCensus() {}

    private static Index index(ServerLevel level) {
        return INDEX.computeIfAbsent(level, l -> new Index());
    }

    /** 这个区块里的活体（只读；没有就是空列表）。 */
    public static List<LivingEntity> in(ServerLevel level, long chunk) {
        Index i = INDEX.get(level);
        List<LivingEntity> list = i == null ? null : i.byChunk.get(chunk);
        return list == null ? List.of() : Collections.unmodifiableList(list);
    }

    /** 这个区块里有没有活体（不分配对象，环形搜索跳空区块用）。 */
    public static boolean any(ServerLevel level, long chunk) {
        Index i = INDEX.get(level);
        List<LivingEntity> list = i == null ? null : i.byChunk.get(chunk);
        return list != null && !list.isEmpty();
    }

    /** 以 {@code center} 为中心、{@code range} 格内的活体（按区块取普查，再按实时位置筛距离和条件）。 */
    public static List<LivingEntity> around(ServerLevel level, Vec3 center, double range, Predicate<LivingEntity> filter) {
        List<LivingEntity> out = new ArrayList<>();
        Index idx = INDEX.get(level);
        if (idx == null) {
            return out;
        }
        double r2 = range * range;
        int x0 = (int) Math.floor((center.x - range) / 16), x1 = (int) Math.floor((center.x + range) / 16);
        int z0 = (int) Math.floor((center.z - range) / 16), z1 = (int) Math.floor((center.z + range) / 16);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                List<LivingEntity> list = idx.byChunk.get(ChunkPos.asLong(x, z));
                if (list == null) {
                    continue;
                }
                for (LivingEntity e : list) {
                    if (e.isAlive() && !e.isRemoved() && e.distanceToSqr(center) <= r2 && filter.test(e)) {
                        out.add(e);
                    }
                }
            }
        }
        return out;
    }

    // ---- 按事件维护 ----

    private static void put(Index i, LivingEntity e, long chunk) {
        i.byChunk.computeIfAbsent(chunk, c -> new ArrayList<>(4)).add(e);
        i.chunkOf.put(e, chunk);
    }

    private static void take(Index i, LivingEntity e) {
        if (!i.chunkOf.containsKey(e)) {
            return;
        }
        long chunk = i.chunkOf.removeLong(e);
        List<LivingEntity> list = i.byChunk.get(chunk);
        if (list != null) {
            list.remove(e);
            if (list.isEmpty()) {
                i.byChunk.remove(chunk);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onJoin(EntityJoinLevelEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof LivingEntity e)) {
            return;
        }
        Index i = index(level);
        take(i, e);
        long chunk = ChunkPos.asLong(e.getBlockX() >> 4, e.getBlockZ() >> 4);
        put(i, e, chunk);
        TargetWatch.entered(level, e, chunk);
    }

    @SubscribeEvent
    static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof LivingEntity e) {
            Index i = INDEX.get(level);
            if (i != null) {
                take(i, e);
            }
        }
    }

    @SubscribeEvent
    static void onSection(EntityEvent.EnteringSection event) {
        if (!event.didChunkChange() || !(event.getEntity() instanceof LivingEntity e) || !(e.level() instanceof ServerLevel level)) {
            return;
        }
        Index i = INDEX.get(level);
        if (i == null || !i.chunkOf.containsKey(e)) {
            return;   // 还没进世界（进世界时会登记）
        }
        var to = event.getNewPos();
        long chunk = ChunkPos.asLong(to.x(), to.z());
        take(i, e);
        put(i, e, chunk);
        TargetWatch.entered(level, e, chunk);
    }
}
