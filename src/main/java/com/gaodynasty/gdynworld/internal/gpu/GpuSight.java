package com.gaodynasty.gdynworld.internal.gpu;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.BlockSnapshot;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.npc.ai.path.SectionSnapshots;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntConsumer;

/**
 * 批量视线（GPU）。各 NPC 照旧走自己的寻敌逻辑（{@code Targeting.findAsync}），只把最后一步「这几条线有没有被方块挡住」交到这里；
 * 这一刻所有射线攒成一批（按维度），刻末一次交给显卡，每条射线一个线程。
 * <p>
 * 方块数据常驻显存：每个区块段（16³）编成每格 2 位（空 / 整格 / 不完整），放进固定大小的槽位池，用哈希表按段坐标找。
 * 段的快照（{@link SectionSnapshots}）没变就不重传，变了（有方块改动）才重新编码上传那一段，所以稳定下来以后每批只传射线本身。
 * <p>
 * 和原版视线结果一致：碰到不完整的方块（半砖、楼梯、栅栏、门……）显卡不判断，那条射线交给 CPU 用同一份快照按原版形状精确算。
 * GPU 不可用或出错时整批在 CPU 上按原版算。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class GpuSight {
    private GpuSight() {}

    /** 一个 NPC 的一次请求：按顺序的几条射线，回调第一条看得见的下标（-1 = 都看不见）。 */
    private record Request(Entity owner, Vec3 from, List<Vec3> to, BlockSnapshot snap, IntConsumer done) {}

    private static Map<ServerLevel, List<Request>> pending = PerLevel.map();
    private static Map<ServerLevel, List<Request>> draining = PerLevel.map();
    private static final Map<ServerLevel, Cache> CACHES = PerLevel.map();

    private static final AtomicLong BATCHES = new AtomicLong(), RAYS = new AtomicLong(), EXACT = new AtomicLong();
    private static volatile long lastNanos;

    /** 主线程：排进这一刻的批。 */
    public static void request(ServerLevel level, Entity owner, Vec3 from, List<Vec3> to, BlockSnapshot snap, IntConsumer done) {
        pending.computeIfAbsent(level, l -> new ArrayList<>()).add(new Request(owner, from, List.copyOf(to), snap, done));
    }

    public static String summary() {
        return "batches " + BATCHES.get() + ", rays " + RAYS.get() + ", exact on CPU " + EXACT.get()
                + String.format(java.util.Locale.ROOT, ", last %.2f ms", lastNanos / 1e6);
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (pending.isEmpty()) return;
        // Requests originating in a callback belong to the following tick.
        var batch = pending;
        pending = draining;
        draining = batch;
        try {
            for (var e : batch.entrySet()) {
                if (!e.getValue().isEmpty()) flush(e.getKey(), e.getValue());
            }
        } finally {
            batch.clear();
        }
    }

    // ---- 一批 ----

    private record Rays(Vec3 from, List<Vec3> to, BlockSnapshot snap) {
        int first() {
            for (int i = 0; i < to.size(); i++) if (snap.clear(from, to.get(i))) return i;
            return -1;
        }
    }

    // One pool submission per slice, no nested joins. Live callbacks stay on the server queue.
    private static void cpuBatch(ServerLevel level, List<Request> requests) {
        for (int base = 0; base < requests.size(); base += 32) {
            int start = base;
            Rays[] inputs = new Rays[Math.min(32, requests.size() - start)];
            for (int i = 0; i < inputs.length; i++) {
                Request r = requests.get(start + i);
                inputs[i] = new Rays(r.from, r.to, r.snap);
            }
            Workers.async(() -> {
                int[] picks = new int[inputs.length];
                for (int i = 0; i < inputs.length; i++) {
                    try { picks[i] = inputs[i].first(); }
                    catch (RuntimeException failure) {
                        picks[i] = -1;
                        com.mojang.logging.LogUtils.getLogger().warn("NPC snapshot sight failed", failure);
                    }
                }
                return picks;
            }).whenComplete((picks, failure) -> {
                for (int i = 0; i < inputs.length; i++) {
                    Request r = requests.get(start + i);
                    int hit = failure == null ? picks[i] : -1;
                    Workers.onServer(() -> {
                        if (!r.owner.isRemoved() && r.owner.level() == level
                                && level.getServer().getLevel(level.dimension()) == level) r.done.accept(hit);
                    });
                }
            });
        }
    }

    private static void flush(ServerLevel level, List<Request> requests) {
        if (!Gpu.active()) {
            cpuBatch(level, requests);
            return;
        }
        // 主线程：数射线，收集要用到的段（拿快照引用，多半在缓存里）
        int rays = 0;
        for (Request r : requests) {
            rays += r.to().size();
        }
        Long2ObjectOpenHashMap<Object> sections = new Long2ObjectOpenHashMap<>();
        for (Request r : requests) {
            for (Vec3 t : r.to()) {
                int x0 = (int) Math.floor(Math.min(r.from().x, t.x)) >> 4, x1 = (int) Math.floor(Math.max(r.from().x, t.x)) >> 4;
                int y0 = (int) Math.floor(Math.min(r.from().y, t.y)) >> 4, y1 = (int) Math.floor(Math.max(r.from().y, t.y)) >> 4;
                int z0 = (int) Math.floor(Math.min(r.from().z, t.z)) >> 4, z1 = (int) Math.floor(Math.max(r.from().z, t.z)) >> 4;
                for (int sx = x0; sx <= x1; sx++) {
                    for (int sy = y0; sy <= y1; sy++) {
                        for (int sz = z0; sz <= z1; sz++) {
                            long key = SectionPos.asLong(sx, sy, sz);
                            if (!sections.containsKey(key)) {
                                Object s = SectionSnapshots.section(level, sx, sy, sz);
                                sections.put(key, s == null || s == SectionSnapshots.AIR ? null : s);   // 空气和没加载的不进表
                            }
                        }
                    }
                }
            }
        }
        Cache cache = CACHES.computeIfAbsent(level, l -> new Cache("lordera:sight/" + l.dimension().location()));
        int total = rays;
        long start = System.nanoTime();
        BATCHES.incrementAndGet();
        RAYS.addAndGet(total);
        // 计算线程：编码改了的段、建表、打包射线，交给显卡（同一个维度按顺序交，槽位分配和上传顺序一致）
        Workers.async(() -> cache.submit(requests, sections, total))
                .thenCompose(f -> f)
                .whenComplete((picked, err) -> {
                    lastNanos = System.nanoTime() - start;
                    if (err != null) {
                        com.mojang.logging.LogUtils.getLogger().warn("Batched sight failed", err);
                        Workers.onServer(() -> requests.forEach(r -> {
                            if (!r.owner().isRemoved()) {
                                r.done().accept(-1);   // 当作都看不见，调用方照常往下走
                            }
                        }));
                        return;
                    }
                    Workers.onServer(() -> {
                        for (int i = 0; i < requests.size(); i++) {
                            Request r = requests.get(i);
                            if (!r.owner().isRemoved()) {
                                r.done().accept(picked[i]);
                            }
                        }
                    });
                });
    }

    /** 每格的种类：0 空，1 整格，2 不完整。按方块状态缓存。 */
    private static final Map<BlockState, Byte> KIND = new ConcurrentHashMap<>();

    private static int kind(BlockState state) {
        Byte k = KIND.get(state);
        if (k == null) {
            byte v;
            if (state.getBlock().hasDynamicShape()) {
                v = 2;
            } else {
                VoxelShape shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                v = shape.isEmpty() ? (byte) 0 : Block.isShapeFullBlock(shape) ? (byte) 1 : (byte) 2;
            }
            KIND.put(state, v);
            k = v;
        }
        return k;
    }

    /** 一个维度在显存里的方块槽位池。 */
    private static final class Cache {
        static final int SLOTS = 8192, SLOT_BYTES = 1024;

        final String name;
        final Long2IntOpenHashMap slotOf = new Long2IntOpenHashMap();
        final Object[] refOf = new Object[SLOTS];
        final long[] keyOf = new long[SLOTS];
        final long[] usedAt = new long[SLOTS];
        int filled;
        long batch;

        Cache(String name) {
            this.name = name;
            slotOf.defaultReturnValue(-1);
        }

        synchronized void clear() {
            slotOf.clear();
            java.util.Arrays.fill(refOf, null);
            filled = 0;
        }

        /** 计算线程上（每个维度同时只有一批在这里）：准备好这批的数据并交出去，返回每个请求选中的下标。 */
        synchronized java.util.concurrent.CompletableFuture<int[]> submit(List<Request> requests, Long2ObjectOpenHashMap<Object> sections, int rays) {
            batch++;
            List<GpuJob.Patch> patches = new ArrayList<>();
            Long2IntOpenHashMap used = new Long2IntOpenHashMap();
            for (var e : sections.long2ObjectEntrySet()) {
                Object ref = e.getValue();
                if (ref == null) {
                    continue;
                }
                long key = e.getLongKey();
                int slot = slotOf.get(key);
                if (slot < 0) {
                    slot = allocate();
                    if (slot < 0) {
                        continue;   // 这一批用的段比池子还多：不进表的段当空气，射线可能误判看得见，下一次 keep 会复核（极少见）
                    }
                    slotOf.put(key, slot);
                    keyOf[slot] = key;
                    refOf[slot] = null;
                }
                if (refOf[slot] != ref) {
                    patches.add(new GpuJob.Patch((long) slot * SLOT_BYTES, encode(ref)));   // 新的或改过：重新编码上传这一段
                    refOf[slot] = ref;
                }
                usedAt[slot] = batch;
                used.put(key, slot);
            }
            // 哈希表（和着色器的 hashOf 一样）
            int size = Integer.highestOneBit(Math.max(16, used.size() * 2 - 1)) << 1;
            ByteBuffer table = GpuJob.buffer(size * 16);
            for (int i = 0; i < size; i++) {
                table.putInt(i * 16 + 12, -1);
            }
            for (var e : used.long2IntEntrySet()) {
                long key = e.getLongKey();
                int sx = SectionPos.x(key), sy = SectionPos.y(key), sz = SectionPos.z(key);
                int h = (sx * 73856093 ^ sy * 19349663 ^ sz * 83492791) & (size - 1);
                while (table.getInt(h * 16 + 12) >= 0) {
                    h = (h + 1) & (size - 1);
                }
                table.putInt(h * 16, sx).putInt(h * 16 + 4, sy).putInt(h * 16 + 8, sz).putInt(h * 16 + 12, e.getIntValue());
            }
            // 射线：整数原点 + 相对坐标（世界坐标很大时 float 也够精确）
            ByteBuffer rayBuf = GpuJob.buffer(rays * 48);
            int n = 0;
            for (Request r : requests) {
                int ox = (int) Math.floor(r.from().x), oy = (int) Math.floor(r.from().y), oz = (int) Math.floor(r.from().z);
                for (Vec3 t : r.to()) {
                    int o = n++ * 48;
                    rayBuf.putInt(o, ox).putInt(o + 4, oy).putInt(o + 8, oz)
                            .putFloat(o + 16, (float) (r.from().x - ox)).putFloat(o + 20, (float) (r.from().y - oy)).putFloat(o + 24, (float) (r.from().z - oz))
                            .putFloat(o + 32, (float) (t.x - ox)).putFloat(o + 36, (float) (t.y - oy)).putFloat(o + 40, (float) (t.z - oz));
                }
            }
            GpuJob job = new GpuJob("sight", (rays + 63) / 64, rays, size - 1)
                    .input(0, rayBuf).input(1, table)
                    .resident(2, name, (long) SLOTS * SLOT_BYTES, patches)
                    .output(3, rays * 4)
                    .cpu(j -> {
                        // CPU 版本：每条射线按原版精确算
                        ByteBuffer out = GpuJob.buffer(rays * 4);
                        int k = 0;
                        for (Request r : requests) {
                            for (Vec3 t : r.to()) {
                                out.putInt(k++ * 4, r.snap().clear(r.from(), t) ? 1 : 0);
                            }
                        }
                        return new ByteBuffer[] {out};
                    });
            return Gpu.run(job, this::clear).thenApply(out -> pick(requests, out[0]));
        }

        /** 空槽位，没有就挤掉最久没用的（这一批用到的不挤）。 */
        private int allocate() {
            if (filled < SLOTS) {
                return filled++;
            }
            int best = -1;
            long oldest = Long.MAX_VALUE;
            for (int i = 0; i < SLOTS; i++) {
                if (usedAt[i] < oldest && usedAt[i] != batch) {
                    oldest = usedAt[i];
                    best = i;
                }
            }
            if (best >= 0) {
                slotOf.remove(keyOf[best]);
            }
            return best;
        }
    }

    /** 一段编成每格 2 位（下标 y<<8 | z<<4 | x，和着色器一样）。 */
    @SuppressWarnings("unchecked")
    private static ByteBuffer encode(Object ref) {
        PalettedContainer<BlockState> c = (PalettedContainer<BlockState>) ref;
        ByteBuffer out = GpuJob.buffer(Cache.SLOT_BYTES);
        int[] words = new int[256];
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int idx = (y << 8) | (z << 4) | x;
                    words[idx >> 4] |= kind(c.get(x, y, z)) << ((idx & 15) * 2);
                }
            }
        }
        for (int i = 0; i < 256; i++) {
            out.putInt(i * 4, words[i]);
        }
        return out;
    }

    /** 计算线程：按各自的顺序取第一条看得见的；显卡说「不完整」的用快照按原版精确算。 */
    private static int[] pick(List<Request> requests, ByteBuffer result) {
        int[] out = new int[requests.size()];
        int k = 0;
        for (int i = 0; i < requests.size(); i++) {
            Request r = requests.get(i);
            out[i] = -1;
            for (int j = 0; j < r.to().size(); j++, k++) {
                if (out[i] >= 0) {
                    continue;
                }
                int v = result.getInt(k * 4);
                if (v == 2) {
                    EXACT.incrementAndGet();
                    v = r.snap().clear(r.from(), r.to().get(j)) ? 1 : 0;
                }
                if (v == 1) {
                    out[i] = j;
                }
            }
        }
        return out;
    }
}
