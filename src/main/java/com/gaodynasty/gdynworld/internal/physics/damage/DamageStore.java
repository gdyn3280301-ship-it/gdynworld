package com.gaodynasty.gdynworld.internal.physics.damage;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Damages;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.physics.backend.Materials;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/** {@link Damages} 的数据。地图按区块存，船身的跟着那一片（{@link Piece#wear}）。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class DamageStore extends SavedData {
    private static final String NAME = "lordera_damage";
    private static final Map<ServerLevel, DamageStore> LIVE = PerLevel.map();

    private final Long2ObjectOpenHashMap<Wear> chunks = new Long2ObjectOpenHashMap<>();
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet dirty = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    private static DamageStore of(ServerLevel level) {
        return LIVE.computeIfAbsent(level, l -> l.getDataStorage().computeIfAbsent(new Factory<>(DamageStore::new, DamageStore::load, null), NAME));
    }

    private static DamageStore load(CompoundTag tag, HolderLookup.Provider registries) {
        var s = new DamageStore();
        for (Tag t : tag.getList("chunks", Tag.TAG_COMPOUND)) {
            var w = new Wear();
            w.load((CompoundTag) t, "cells");
            if (!w.isEmpty()) s.chunks.put(((CompoundTag) t).getLong("at"), w);
        }
        return s;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var list = new ListTag();
        for (var e : chunks.long2ObjectEntrySet()) {
            if (e.getValue().isEmpty()) continue;
            var t = new CompoundTag();
            t.putLong("at", e.getLongKey());
            e.getValue().save(t, "cells");
            list.add(t);
        }
        tag.put("chunks", list);
        return tag;
    }

    /** 坐标是船上的：属于哪一片。 */
    private static @Nullable Piece piece(ServerLevel level, BlockPos pos) {
        if (level instanceof SpaceLevel s) return s.piece(pos);
        if (!FarZone.far(pos)) return null;
        var s = SpaceLevel.existing(level);
        return s == null ? null : s.piece(pos);
    }

    private static boolean ship(ServerLevel level, BlockPos pos) {
        return level instanceof SpaceLevel || FarZone.far(pos);
    }

    public static float get(ServerLevel level, BlockPos pos) {
        if (ship(level, pos)) {
            Piece p = piece(level, pos);
            return p == null || p.wear.isEmpty() ? 0 : p.wear.get(p.cell(pos).asLong());
        }
        var s = of(level);
        if (s.chunks.isEmpty()) return 0;
        Wear w = s.chunks.get(ChunkPos.asLong(pos));
        return w == null ? 0 : w.get(pos.asLong());
    }

    public static void set(ServerLevel level, BlockPos pos, double value) {
        float v = (float) Math.clamp(value, 0, 0.99);
        if (ship(level, pos)) {
            Piece p = piece(level, pos);
            if (p != null) {
                p.wear.set(p.cell(pos).asLong(), v);
                p.body().stir();
            }
            return;
        }
        var s = of(level);
        long c = ChunkPos.asLong(pos);
        Wear w = s.chunks.get(c);
        if (w == null) {
            if (v <= 0) return;
            s.chunks.put(c, w = new Wear());
        }
        w.set(pos.asLong(), v);
        s.dirty.add(c);
        s.setDirty();
    }

    /** @param cap 最多坏到几成，小于 1 就不会碎 */
    public static double add(ServerLevel level, BlockPos pos, double amount, double cap, boolean drop) {
        return add(level, pos, amount, cap, drop, false);
    }

    static double add(ServerLevel level, BlockPos pos, double amount, double cap, boolean drop, boolean quiet) {
        BlockState s = level.getBlockState(pos);
        if (amount <= 0 || !solid(s)) return get(level, pos);
        double was = get(level, pos), now = Math.max(was, Math.min(cap, was + amount));
        if (flimsy(s)) {
            if (amount < 0.1 || cap < 1) return was;
            now = 1;
        }
        if (now >= 1) smash(level, pos, s, drop, quiet);
        else set(level, pos, now);
        if (now != was && Damages.WORN.listened()) Damages.WORN.emit(new Damages.Worn(level, pos.immutable(), s, was, now));
        return now;
    }

    private static int smashed, smashTick;

    /** 碎掉一格。原版每碎一格喷六十多个粒子、响一声，一下撞碎几十格会卡住画面，所以一刻里只有前几格照原版来。 */
    private static void smash(ServerLevel level, BlockPos pos, BlockState s, boolean drop, boolean quiet) {
        int now = level.getServer().getTickCount();
        if (now != smashTick) smashed = 0;
        smashTick = now;
        if (!quiet && smashed++ < 10) {
            level.destroyBlock(pos, drop);
            return;
        }
        if (drop) net.minecraft.world.level.block.Block.dropResources(s, level, pos, s.hasBlockEntity() ? level.getBlockEntity(pos) : null);
        if (level.setBlock(pos, level.getFluidState(pos).createLegacyBlock(), 3)) level.gameEvent(net.minecraft.world.level.gameevent.GameEvent.BLOCK_DESTROY, pos, net.minecraft.world.level.gameevent.GameEvent.Context.of(s));
    }

    /** 火把、花、牌子这种没有实体的：要么好好的要么掉，不会裂。 */
    private static boolean flimsy(BlockState s) {
        return s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
    }

    private static boolean solid(BlockState s) {
        return !s.isAir() && s.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) >= 0
                && !(s.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) && !com.gaodynasty.gdynworld.internal.physics.space.HullBlock.is(s);
    }

    private static final class Costs {
        int version;
        final it.unimi.dsi.fastutil.objects.Reference2DoubleOpenHashMap<BlockState> values =
                new it.unimi.dsi.fastutil.objects.Reference2DoubleOpenHashMap<>();
    }
    private static final ThreadLocal<Costs> COSTS = ThreadLocal.withInitial(Costs::new);

    public static double cost(BlockState s) {
        if (s.isAir()) return 0;
        Costs cache = COSTS.get();
        int version = com.gaodynasty.gdynworld.internal.physics.backend.Surfaces.version();
        if (cache.version != version || cache.values.size() >= 4096) {
            cache.values.clear();
            cache.version = version;
        }
        double value = cache.values.getOrDefault(s, Double.NaN);
        if (!Double.isNaN(value)) return value;
        value = calculateCost(s);
        cache.values.put(s, value);
        return value;
    }

    private static double calculateCost(BlockState s) {
        if (!solid(s)) return s.isAir() ? 0 : Double.POSITIVE_INFINITY;
        // 抗爆管大头，越硬越贵，金属会瘪不会碎，再贵一倍
        return 40 * Math.pow(0.3 + Math.max(0, s.getBlock().getExplosionResistance()), 1.2) * Math.max(0.3, Materials.tough(s)) * (1 + Math.min(1, Materials.give(s)));
    }

    public static boolean fair(ServerLevel level, BlockPos pos) {
        return ship(level, pos) || PhysicsRule.TERRAIN.on() && BuildingManager.get(level).at(pos) == null;
    }

    /** 地图上的裂纹全抹掉，返回抹了几格。 */
    public static int clear(ServerLevel level) {
        var s = of(level);
        int n = 0;
        for (var e : s.chunks.long2ObjectEntrySet()) {
            for (long c : e.getValue().all()) {
                e.getValue().set(c, 0);
                n++;
            }
            s.dirty.add(e.getLongKey());
        }
        s.setDirty();
        return n;
    }

    /** 这一格换了别的方块。 */
    public static void replaced(ServerLevel level, BlockPos pos) {
        if (level instanceof SpaceLevel) {
            Piece p = piece(level, pos);
            if (p != null && !p.wear.isEmpty()) p.wear.set(p.cell(pos).asLong(), 0);
            return;
        }
        var s = LIVE.get(level);
        if (s != null && !s.chunks.isEmpty() && s.chunks.containsKey(ChunkPos.asLong(pos))) set(level, pos, 0);
    }

    @SubscribeEvent
    static void sync(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level instanceof SpaceLevel) return;
        var s = of(level);
        if (s.dirty.isEmpty()) return;
        for (long c : s.dirty) {
            Wear w = s.chunks.get(c);
            if (w == null) continue;
            long[] at = w.changed();
            if (at != null) PacketDistributor.sendToPlayersTrackingChunk(level, new ChunkPos(c), WearPayload.of(w, at, BlockPos.ZERO));
            if (w.isEmpty()) s.chunks.remove(c);
        }
        s.dirty.clear();
    }

    @SubscribeEvent
    static void watched(ChunkWatchEvent.Sent event) {
        Wear w = of(event.getLevel()).chunks.get(event.getPos().toLong());
        if (w != null && !w.isEmpty()) PacketDistributor.sendToPlayer(event.getPlayer(), WearPayload.of(w, w.all(), BlockPos.ZERO));
    }

    @SubscribeEvent
    static void unloaded(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) LIVE.remove(level);
    }
}
