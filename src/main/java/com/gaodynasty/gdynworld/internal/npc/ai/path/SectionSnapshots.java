package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 区块段（16×16×16）的只读拷贝，给后台寻路读（{@link SnapshotRegion}）。只在服务端主线程上拷、查、作废：
 * <ul>
 *   <li>拷贝用原版 {@code PalettedContainer.copy()}，拷完不再改，后台线程随便读；</li>
 *   <li>方块变了（{@code LevelChunk.setBlockState}，见 {@code LevelChunkMixin}）、区块加载 / 卸载时作废那一段；</li>
 *   <li>保底：一段拷了超过 {@link #MAX_AGE} 刻也重拷（万一有绕过 {@code setBlockState} 改方块的模组）；</li>
 *   <li>每个维度最多留 {@link #CAPACITY} 段，最久没用的先扔。</li>
 * </ul>
 * 已经发出去的寻路拿着旧拷贝照样能读完（拷贝不会被改），只是看到的是下单那一刻的世界。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class SectionSnapshots {
    private static final int CAPACITY = 8192;
    private static final long MAX_AGE = 200;
    /** 全是空气的段（不用拷）。 */
    public static final Object AIR = new Object();

    private record Copy(@Nullable PalettedContainer<BlockState> states, long at) {}

    private static final Map<ServerLevel, LinkedHashMap<Long, Copy>> CACHES = PerLevel.map();

    private SectionSnapshots() {}

    private static LinkedHashMap<Long, Copy> cache(ServerLevel level) {
        return CACHES.computeIfAbsent(level, l -> new LinkedHashMap<>(1024, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, Copy> eldest) {
                return size() > CAPACITY;
            }
        });
    }

    /** 一段的拷贝：{@link #AIR} = 全空气，null = 区块没加载（按原版寻路当空气），否则是拷贝。主线程调。 */
    @Nullable
    public static Object section(ServerLevel level, int sx, int sy, int sz) {
        int index = level.getSectionIndexFromSectionY(sy);
        if (index < 0 || index >= level.getSectionsCount()) {
            return AIR;
        }
        long key = SectionPos.asLong(sx, sy, sz);
        long now = level.getGameTime();
        LinkedHashMap<Long, Copy> cache = cache(level);
        Copy c = cache.get(key);
        if (c != null && now - c.at() <= MAX_AGE) {
            return c.states() == null ? AIR : c.states();
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
        if (chunk == null) {
            cache.remove(key);
            return null;
        }
        LevelChunkSection s = chunk.getSection(index);
        c = new Copy(s.hasOnlyAir() ? null : s.getStates().copy(), now);
        cache.put(key, c);
        return c.states() == null ? AIR : c.states();
    }

    /** 方块变了（{@code LevelChunkMixin} 调，主线程）。 */
    public static void changed(ServerLevel level, BlockPos pos) {
        LinkedHashMap<Long, Copy> cache = CACHES.get(level);
        if (cache != null) {
            cache.remove(SectionPos.asLong(pos));
        }
    }

    private static void dropChunk(ServerLevel level, int cx, int cz) {
        LinkedHashMap<Long, Copy> cache = CACHES.get(level);
        if (cache == null) {
            return;
        }
        for (int sy = level.getMinSection(); sy < level.getMaxSection(); sy++) {
            cache.remove(SectionPos.asLong(cx, sy, cz));
        }
    }

    @SubscribeEvent
    static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) {
            dropChunk(level, event.getChunk().getPos().x, event.getChunk().getPos().z);
            com.gaodynasty.gdynworld.internal.building.BuildingManager.chunkLoaded(level, event.getChunk().getPos().toLong());
        }
    }

    @SubscribeEvent
    static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            dropChunk(level, event.getChunk().getPos().x, event.getChunk().getPos().z);
        }
    }

    @SubscribeEvent
    static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            CACHES.remove(level);
        }
    }
}
