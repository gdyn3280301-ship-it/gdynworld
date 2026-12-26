package com.gaodynasty.gdynworld.internal.client.fx.terrain;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.CompletableFuture;

/** 每刻最多一批。只复制相机附近已加载的区段，范围外按透明处理，后台不持有世界。 */
final class OcclusionQueue {
    private record Ray(boolean block, long key, Vec3 eye, AABB box) {}
    private record Answer(Ray ray, boolean hidden, long expires) {}
    private static final int LIMIT = 384;
    private static final Long2ObjectOpenHashMap<Answer> entities = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<Answer> blocks = new Long2ObjectOpenHashMap<>();
    private static CompletableFuture<Answer[]> pending;
    private static Ray[] rays = new Ray[LIMIT];
    private static int size;

    // Main thread only. A worker sees the frozen palettes, never the live sections.
    private record Copy(Object source, PalettedContainer<BlockState> states, long expires) {}
    private static final Long2ObjectOpenHashMap<Copy> copies = new Long2ObjectOpenHashMap<>(32);
    private static long tick;

    static void changed(BlockPos pos) {
        if (!copies.isEmpty()) copies.remove(SectionPos.asLong(pos));
    }

    static void clear() {
        copies.clear();
        pending = null;
        entities.clear();
        blocks.clear();
        java.util.Arrays.fill(rays, 0, size, null);
        size = 0;
    }

    static boolean hidden(boolean block, long key, Vec3 eye, AABB box) {
        if (box.getSize() > 8 || box.contains(eye)) return false;
        var cache = block ? blocks : entities;
        Answer a = cache.get(key);
        if (a != null && System.nanoTime() < a.expires && eye.distanceToSqr(a.ray.eye) < 0.16
                && box.getCenter().distanceToSqr(a.ray.box.getCenter()) < 0.09
                && Math.abs(box.getSize() - a.ray.box.getSize()) < 0.05) return a.hidden;
        if (size < LIMIT) {
            Ray ray = new Ray(block, key, eye, box);
            rays[size++] = ray;
            cache.put(key, new Answer(ray, false, System.nanoTime() + 75_000_000L));
        }
        return false;
    }

    static void tick(ClientLevel level, boolean enabled) {
        if (!enabled) {
            if (!copies.isEmpty() || size != 0 || pending != null || !entities.isEmpty() || !blocks.isEmpty()) clear();
            return;
        }
        tick++;
        if (!copies.isEmpty()) copies.values().removeIf(c -> c.expires <= tick);
        if (pending != null) {
            if (!pending.isDone()) return;
            if (!pending.isCompletedExceptionally()) for (Answer a : pending.join()) {
                var cache = a.ray.block ? blocks : entities;
                Answer current = cache.get(a.ray.key);
                if (current != null && current.ray == a.ray) cache.put(a.ray.key, a);
            }
            pending = null;
        }
        if (entities.size() > 8192) entities.clear();
        if (blocks.size() > 8192) blocks.clear();
        if (size == 0) return;
        var batch = java.util.Arrays.copyOf(rays, size);
        java.util.Arrays.fill(rays, 0, size, null);
        size = 0;
        var snapshot = new Snapshot(level, batch[0].eye);
        long now = System.nanoTime();
        pending = CompletableFuture.supplyAsync(() -> {
            Answer[] results = new Answer[batch.length];
            for (int i = 0; i < batch.length; i++) {
                Ray ray = batch[i];
                boolean hidden = Unseen.behind(snapshot, ray.eye, ray.box);
                results[i] = new Answer(ray, hidden, now + (hidden ? 110_000_000L : 190_000_000L));
            }
            return results;
        }, net.minecraft.Util.backgroundExecutor());
    }

    private static final class Snapshot implements Unseen.Mask {
        final Long2ObjectOpenHashMap<PalettedContainer<BlockState>> sections = new Long2ObjectOpenHashMap<>(27);

        Snapshot(ClientLevel level, Vec3 eye) {
            BlockPos at = BlockPos.containing(eye);
            int cx = at.getX() >> 4, cy = at.getY() >> 4, cz = at.getZ() >> 4;
            for (int x = cx - 1; x <= cx + 1; x++) for (int z = cz - 1; z <= cz + 1; z++) {
                var chunk = level.getChunkSource().getChunk(x, z, false);
                if (chunk == null) continue;
                for (int y = cy - 1; y <= cy + 1; y++) {
                    int i = level.getSectionIndexFromSectionY(y);
                    if (i < 0 || i >= chunk.getSectionsCount()) continue;
                    var section = chunk.getSection(i);
                    if (section.hasOnlyAir()) continue;
                    long key = SectionPos.asLong(x,y,z);
                    Copy copy = copies.get(key);
                    if (copy == null || copy.source != section.getStates()) {
                        copy = new Copy(section.getStates(), section.getStates().copy(), tick + 4);
                        copies.put(key, copy);
                    }
                    sections.put(key, copy.states);
                }
            }
        }

        // A snapshot belongs to one background batch. Cache both hits and empty lookups.
        private long lastKey;
        private boolean valid;
        private PalettedContainer<BlockState> last;
        private final java.util.IdentityHashMap<BlockState, Boolean> opaque = new java.util.IdentityHashMap<>();
        @Override public boolean solid(int x, int y, int z) {
            long key = SectionPos.asLong(x >> 4, y >> 4, z >> 4);
            if (!valid || lastKey != key) {
                lastKey = key;
                valid = true;
                last = sections.get(key);
            }
            var section = last;
            if (section == null) return false;
            var state = section.get(x & 15, y & 15, z & 15);
            if (state.isAir()) return false;
            Boolean answer = opaque.get(state);
            if (answer == null) {
                answer = !state.getBlock().hasDynamicShape() && state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                opaque.put(state, answer);
            }
            return answer;
        }
    }
}
