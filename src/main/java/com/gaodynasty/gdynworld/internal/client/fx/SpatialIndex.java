package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.render.SpatialData;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * {@link SpatialData} 的实现：区段版本表、订阅的待取队列、按版本缓存的快照。
 * 变化来源：{@code LevelRenderer.setSectionDirty}（方块和光照更新都经过这里，LevelRendererMixin 通知）和 NeoForge 区块加载 / 卸载事件。
 * 没有订阅时 {@link #dirty} 直接返回。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class SpatialIndex {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long[] NONE = new long[0];
    private static final int CACHE_LIMIT = 16384;

    private static final class Sub implements SpatialData.Subscription {
        final Supplier<Vec3> center;
        final int radius, below, above;
        final Class<?> owner = ScriptOwner.caller();
        final LongLinkedOpenHashSet queue = new LongLinkedOpenHashSet();
        boolean placed, closed;
        int cx, cy, cz;

        Sub(Supplier<Vec3> center, int radius, int below, int above) {
            this.center = center;
            this.radius = radius;
            this.below = below;
            this.above = above;
        }

        boolean contains(int x, int y, int z) {
            return placed && Math.abs(x - cx) <= radius && Math.abs(z - cz) <= radius && y >= cy - below && y <= cy + above;
        }

        @Override public int poll(LongConsumer out, int max) {
            int n = 0;
            while (n < max && !queue.isEmpty()) {
                long key = queue.removeFirstLong();
                n++;
                out.accept(key);
            }
            return n;
        }

        @Override public int pending() { return queue.size(); }

        @Override public void close() {
            if (closed) return;
            closed = true;
            var next = new ArrayList<>(subs);
            next.remove(this);
            subs = List.copyOf(next);
            if (subs.isEmpty()) reset();
        }

        /** 中心挪到新区段：新进入范围的区段排进队列（第一次就是整块范围）。 */
        void move(int x, int y, int z) {
            boolean was = placed;
            int ox = cx, oy = cy, oz = cz;
            cx = x; cy = y; cz = z;
            placed = true;
            var fresh = new it.unimi.dsi.fastutil.longs.LongArrayList();
            for (int sx = x - radius; sx <= x + radius; sx++)
                for (int sz = z - radius; sz <= z + radius; sz++)
                    for (int sy = y - below; sy <= y + above; sy++) {
                        if (was && Math.abs(sx - ox) <= radius && Math.abs(sz - oz) <= radius && sy >= oy - below && sy <= oy + above) continue;
                        fresh.add(SectionPos.asLong(sx, sy, sz));
                    }
            // 近的先来：刚进世界、传送以后，眼前的先补上
            if (fresh.size() > 64) fresh.sort((a, b) -> Integer.compare(far(a, x, y, z), far(b, x, y, z)));
            for (int i = 0; i < fresh.size(); i++) queue.add(fresh.getLong(i));
        }

        private static int far(long key, int x, int y, int z) {
            int dx = SectionPos.x(key) - x, dy = SectionPos.y(key) - y, dz = SectionPos.z(key) - z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    private static List<Sub> subs = List.of();
    private static final Long2LongOpenHashMap versions = new Long2LongOpenHashMap();
    private static final Long2ObjectOpenHashMap<SpatialData.Section> cache = new Long2ObjectOpenHashMap<>();
    private static long global;

    private SpatialIndex() {}

    public static SpatialData.Subscription subscribe(Supplier<Vec3> center, int radius, int below, int above) {
        var sub = new Sub(center, radius, below, above);
        var next = new ArrayList<>(subs);
        next.add(sub);
        subs = List.copyOf(next);
        place(sub);
        return sub;
    }

    public static long version() { return global; }

    public static long version(long key) { return versions.get(key); }

    /** 区段变了（LevelRendererMixin、区块事件）。 */
    public static void dirty(int x, int y, int z) {
        List<Sub> list = subs;
        if (list.isEmpty()) return;
        boolean any = false;
        for (Sub s : list) if (s.contains(x, y, z)) {
            any = true;
            break;
        }
        if (!any) return;
        long key = SectionPos.asLong(x, y, z);
        versions.put(key, ++global);
        cache.remove(key);
        for (Sub s : list) if (s.contains(x, y, z)) s.queue.add(key);
    }

    private static void column(int x, int z, boolean unload) {
        if (subs.isEmpty()) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        for (int y = level.getMinSection(); y < level.getMaxSection(); y++) {
            dirty(x, y, z);
            if (unload) {
                long key = SectionPos.asLong(x, y, z);
                cache.remove(key);
            }
        }
    }

    @SubscribeEvent
    static void onLoad(ChunkEvent.Load event) {
        if (event.getLevel().isClientSide()) column(event.getChunk().getPos().x, event.getChunk().getPos().z, false);
    }

    @SubscribeEvent
    static void onUnload(ChunkEvent.Unload event) {
        if (event.getLevel().isClientSide()) column(event.getChunk().getPos().x, event.getChunk().getPos().z, true);
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        if (subs.isEmpty()) return;
        if (Minecraft.getInstance().level == null) {
            reset();
            return;
        }
        for (Sub s : subs) place(s);
        if (cache.size() > CACHE_LIMIT) cache.clear();
        if (versions.size() > CACHE_LIMIT * 4) prune();
    }

    private static void place(Sub s) {
        if (Minecraft.getInstance().level == null) return;
        Vec3 c;
        try {
            c = s.center.get();
        } catch (Throwable t) {
            LOGGER.error("Spatial subscription center failed; subscription removed", t);
            s.close();
            return;
        }
        if (c == null || !Double.isFinite(c.lengthSqr())) return;
        int x = SectionPos.posToSectionCoord(c.x), y = SectionPos.posToSectionCoord(c.y), z = SectionPos.posToSectionCoord(c.z);
        if (!s.placed || x != s.cx || y != s.cy || z != s.cz) s.move(x, y, z);
    }

    /** 版本表只留还在某个订阅范围里的。 */
    private static void prune() {
        var it = versions.long2LongEntrySet().fastIterator();
        while (it.hasNext()) {
            long key = it.next().getLongKey();
            int x = SectionPos.x(key), y = SectionPos.y(key), z = SectionPos.z(key);
            boolean keep = false;
            for (Sub s : subs) if (s.contains(x, y, z)) { keep = true; break; }
            if (!keep) it.remove();
        }
    }

    public static SpatialData.Section section(long key) {
        long version = versions.get(key);
        var cached = cache.get(key);
        if (cached != null && cached.version() == version) return cached;
        var built = build(key, version);
        if (built.state() != SpatialData.State.UNLOADED) cache.put(key, built);
        return built;
    }

    private static SpatialData.Section build(long key, long version) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return new SpatialData.Section(key, SpatialData.State.UNLOADED, version, NONE, NONE, new int[0], null, null);
        int sx = SectionPos.x(key), sy = SectionPos.y(key), sz = SectionPos.z(key);
        LevelChunk chunk = level.getChunkSource().getChunk(sx, sz, false);
        if (chunk == null) return new SpatialData.Section(key, SpatialData.State.UNLOADED, version, NONE, NONE, new int[0], null, null);
        var pos = SectionPos.of(sx, sy, sz);
        var lights = level.getLightEngine();
        var block = lights.getLayerListener(LightLayer.BLOCK).getDataLayerData(pos);
        var sky = lights.getLayerListener(LightLayer.SKY).getDataLayerData(pos);
        byte[] blockLight = block == null ? null : block.copy().getData();
        byte[] skyLight = sky == null ? null : sky.copy().getData();
        int index = level.getSectionIndexFromSectionY(sy);
        if (index < 0 || index >= chunk.getSectionsCount())
            return new SpatialData.Section(key, SpatialData.State.EMPTY, version, NONE, NONE, new int[0], blockLight, skyLight);
        LevelChunkSection section = chunk.getSection(index);
        if (section.hasOnlyAir())
            return new SpatialData.Section(key, SpatialData.State.EMPTY, version, NONE, NONE, new int[0], blockLight, skyLight);
        long[] solid = new long[64], fluid = new long[64];
        boolean mayEmit = section.maybeHas(s -> s.getLightEmission() > 0);
        int[] emitters = new int[mayEmit ? 64 : 0];
        int emitted = 0;
        for (int y = 0; y < 16; y++)
            for (int z = 0; z < 16; z++)
                for (int x = 0; x < 16; x++) {
                    BlockState state = section.getBlockState(x, y, z);
                    if (state.isAir()) continue;
                    int i = (y << 8) | (z << 4) | x;
                    if (state.canOcclude()) solid[i >>> 6] |= 1L << (i & 63);
                    if (!state.getFluidState().isEmpty()) fluid[i >>> 6] |= 1L << (i & 63);
                    if (mayEmit) {
                        int light = state.getLightEmission();
                        if (light > 0) {
                            if (emitted == emitters.length) emitters = java.util.Arrays.copyOf(emitters, emitted * 2);
                            emitters[emitted++] = i | (light << 12);
                        }
                    }
                }
        return new SpatialData.Section(key, SpatialData.State.DATA, version, solid, fluid,
                java.util.Arrays.copyOf(emitters, emitted), blockLight, skyLight);
    }

    private static void reset() {
        versions.clear();
        cache.clear();
        for (Sub s : subs) {
            s.placed = false;
            s.queue.clear();
        }
    }

    public static void clear() {
        for (Sub s : subs) s.closed = true;
        subs = List.of();
        reset();
    }

    public static void purge(Predicate<Class<?>> stale) {
        for (Sub s : subs) if (ScriptOwner.stale(stale, s.owner)) s.close();
    }
}
