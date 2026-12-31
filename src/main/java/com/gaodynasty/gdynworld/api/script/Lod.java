package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Map;

/**
 * 服务端逻辑 LOD：离最近的玩家多远（区块 X/Z 曼哈顿距离，按维度）。
 * <ul>
 *   <li>{@link #OFF}：近处，照常跑；</li>
 *   <li>{@link #MEDIUM}：中距离，允许降频的逻辑降频；</li>
 *   <li>{@link #HIGH}：远处（或这个维度没玩家），允许暂停的逻辑暂停。</li>
 * </ul>
 * 区块的档位按维度缓存，玩家换区块、换维度、进出时整张表作废（玩家数很少，重算便宜）；同一刻多处查询直接复用。
 * 在 {@code @Update(lod = ...)} 里声明一个逻辑允许降到哪一档。阈值在服务端设置里调。
 */
public enum Lod {
    OFF, MEDIUM, HIGH;

    private static final class LevelCache {
        int high, medium;
        long[] players = new long[0];
        final Long2ObjectOpenHashMap<Lod> byChunk = new Long2ObjectOpenHashMap<>();
    }

    private static final Map<ServerLevel, LevelCache> CACHE = PerLevel.map();

    /** 这个位置的档位。 */
    public static Lod at(ServerLevel level, Vec3 pos) {
        return atChunk(level, ChunkPos.asLong(net.minecraft.util.Mth.floor(pos.x) >> 4, net.minecraft.util.Mth.floor(pos.z) >> 4));
    }

    public static Lod atChunk(ServerLevel level, long chunk) {
        LevelCache c = CACHE.computeIfAbsent(level, l -> new LevelCache());
        refresh(level, c);
        Lod cached = c.byChunk.get(chunk);
        if (cached != null) {
            return cached;
        }
        int x = ChunkPos.getX(chunk), z = ChunkPos.getZ(chunk);
        int best = Integer.MAX_VALUE;
        for (long p : c.players) {
            best = Math.min(best, Math.abs(ChunkPos.getX(p) - x) + Math.abs(ChunkPos.getZ(p) - z));
        }
        Lod lod = best >= c.high ? HIGH : best >= c.medium ? MEDIUM : OFF;
        c.byChunk.put(chunk, lod);
        return lod;
    }

    /** 玩家所在区块变了（跨区块、换维度、进出）就作废整张表。 */
    private static void refresh(ServerLevel level, LevelCache c) {
        var list = level.players();
        int high = GdynServerConfig.lodHighChunks(), medium = GdynServerConfig.lodMediumChunks();
        boolean changed = high != c.high || medium != c.medium || list.size() != c.players.length;
        if (list.size() != c.players.length) c.players = new long[list.size()];
        for (int i = 0; i < list.size(); i++) {
            long pos = list.get(i).chunkPosition().toLong();
            changed |= c.players[i] != pos;
            c.players[i] = pos;
        }
        if (!changed) return;
        c.high = high;
        c.medium = medium;
        c.byChunk.clear();
    }
}
