package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.ai.TargetWatch;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.faction.Factions;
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
    // A proof of a homogeneous NPC chunk is valid only for this membership and
    // these ownership revisions. Never cache the result of a script predicate.
    private static final class Bucket extends ArrayList<LivingEntity> {
        private int membership = -1, diplomacy;
        private long sides;
        private String common;
        private String sideA, sideB;
        private List<LivingEntity> a, b;

        void invalidate() {
            a = b = null;
            sideA = sideB = null;
            membership = -1;
        }

        // At most two recurring factions per dense chunk. Preserve census order,
        // and never cache eligibility, health, distance, visibility or target selection.
        List<LivingEntity> candidates(String side) {
            if (side == null) return view;
            if (allFriendly(side)) return List.of();
            if (common != null || size() < 16 || !side.startsWith("f:")) return view;
            if (side.equals(sideA)) {
                if (a == null) a = excluding(side);
                return a;
            }
            if (side.equals(sideB)) {
                if (b == null) b = excluding(side);
                return b;
            }
            if (sideA == null) sideA = side;
            else if (sideB == null) sideB = side;
            return view;
        }

        private List<LivingEntity> excluding(String side) {
            List<LivingEntity> out = new ArrayList<>();
            for (int i = 0; i < size(); i++) {
                LivingEntity unit = get(i);
                if (unit.getClass() != GdynNpc.class || !side.equals(((GdynNpc)unit).ownerKey())) out.add(unit);
            }
            return out.size() == size() ? view : Collections.unmodifiableList(out);
        }
        private final List<LivingEntity> view = Collections.unmodifiableList(this);

        Bucket() { super(4); }

        boolean allFriendly(String side) {
            if (membership != modCount || diplomacy != Factions.version() || sides != GdynNpc.sideRevision()) {
                invalidate();
                common = null;
                membership = modCount;
                diplomacy = Factions.version();
                sides = GdynNpc.sideRevision();
                String key = null;
                for (int i = 0; i < size(); i++) {
                    LivingEntity entity = get(i);
                    if (entity.getClass() != GdynNpc.class) return false;
                    String current = ((GdynNpc)entity).ownerKey();
                    if (key != null && !key.equals(current)) return false;
                    key = current;
                }
                common = key;
            }
            return side.equals(common);
        }
    }

    private record Ring(long center, int radius, long version, long[] chunks) {}
    private static final class Index {
        long occupancy;
        final Ring[] rings = new Ring[256];
        final Long2ObjectOpenHashMap<Bucket> byChunk = new Long2ObjectOpenHashMap<>();
        final Reference2LongOpenHashMap<LivingEntity> chunkOf = new Reference2LongOpenHashMap<>();
    }

    private static final Map<ServerLevel, Index> INDEX = PerLevel.map();

    private ChunkCensus() {}

    // Cache only chunk coordinates, in the same x-major order as Targeting.Rings.
    // Changes inside a non-empty bucket need no invalidation: its members are read live.
    static long[] occupiedRing(ServerLevel level, int cx, int cz, int r) {
        if (r <= 0 || r > 8) throw new IllegalArgumentException("ring radius");
        Index idx = index(level);
        long center = ChunkPos.asLong(cx, cz);
        int slot = (int)(((center ^ ((long)r * 0x632BE59BD9B4E019L)) * 0x9E3779B97F4A7C15L) >>> 56);
        Ring cached = idx.rings[slot];
        if (cached != null && cached.center == center && cached.radius == r && cached.version == idx.occupancy)
            return cached.chunks;
        long[] keys = new long[8*r];
        int n = 0;
        for (int x = cx-r; x <= cx+r; x++) {
            int step = Math.abs(x-cx) == r ? 1 : 2*r;
            for (int z = cz-r; z <= cz+r; z += step) {
                long key = ChunkPos.asLong(x, z);
                if (idx.byChunk.containsKey(key)) keys[n++] = key;
            }
        }
        if (n != keys.length) keys = java.util.Arrays.copyOf(keys, n);
        idx.rings[slot] = new Ring(center, r, idx.occupancy, keys);
        return keys;
    }

    private static Index index(ServerLevel level) {
        return INDEX.computeIfAbsent(level, l -> new Index());
    }

    /** 这个区块里的活体（只读；没有就是空列表）。 */
    public static List<LivingEntity> in(ServerLevel level, long chunk) {
        Index i = INDEX.get(level);
        Bucket list = i == null ? null : i.byChunk.get(chunk);
        return list == null ? List.of() : list.view;
    }

    static List<LivingEntity> candidates(ServerLevel level, long chunk, String friendlySide) {
        Index index = INDEX.get(level);
        Bucket bucket = index == null ? null : index.byChunk.get(chunk);
        return bucket == null ? List.of() : bucket.candidates(friendlySide);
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
        visitAround(level,center,range,filter,out::add);
        return out;
    }

    /** Server thread. No result list. Do not move, spawn or discard entities during traversal. */
    public static int visitAround(ServerLevel level, Vec3 center, double range, Predicate<LivingEntity> filter,
                                  java.util.function.Consumer<LivingEntity> visitor) {
        if (!(range>=0) || !Double.isFinite(range)) throw new IllegalArgumentException("Invalid radius");
        int count=0;
        Index idx = INDEX.get(level);
        if (idx == null) {
            return 0;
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
                for (int i=0; i<list.size(); i++) {
                    LivingEntity e=list.get(i);
                    if (e.isAlive() && !e.isRemoved() && e.distanceToSqr(center) <= r2 && filter.test(e)) {
                        visitor.accept(e);
                        count++;
                    }
                }
            }
        }
        return count;
    }

    // ---- 按事件维护 ----

    private static void put(Index i, LivingEntity e, long chunk) {
        Bucket bucket = i.byChunk.get(chunk);
        if (bucket == null) {
            i.byChunk.put(chunk, bucket = new Bucket());
            i.occupancy++;
        }
        bucket.add(e);
        i.chunkOf.put(e, chunk);
    }

    private static void take(Index i, LivingEntity e) {
        if (!i.chunkOf.containsKey(e)) {
            return;
        }
        long chunk = i.chunkOf.removeLong(e);
        Bucket list = i.byChunk.get(chunk);
        if (list != null) {
            list.invalidate();
            list.remove(e);
            if (list.isEmpty()) {
                i.byChunk.remove(chunk);
                i.occupancy++;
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
