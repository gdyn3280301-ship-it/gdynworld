package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.script.ScriptClasses;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import java.util.function.Consumer;

/** Owner-thread point events, in world blocks. Bounds are half-open. Close subscriptions on detach.
 * Script subscriptions also follow Signal's reload cleanup. Large regions use a separate fallback list. */
public final class SpatialSignal<T> implements AutoCloseable {
    private final String name;
    private final Long2ObjectOpenHashMap<java.util.List<Region>> chunks = new Long2ObjectOpenHashMap<>();
    private java.util.List<Region> large = java.util.List.of();
    private final ActiveSet<Region> regions = new ActiveSet<>();
    public SpatialSignal(String name) { this.name = java.util.Objects.requireNonNull(name); }

    private final class Region extends Signal<T> {
        final AABB bounds;
        Subscription link;
        Region(AABB box) { super(SpatialSignal.this.name); bounds = box; }
        @Override void remove(Sub<T> sub) {
            super.remove(sub);
            if (!listened() && regions.remove(this)) index(this, false);
        }
    }

    public Subscription on(AABB bounds, Consumer<? super T> listener) {
        if (!(bounds.getXsize() > 0 && bounds.getYsize() > 0 && bounds.getZsize() > 0))
            throw new IllegalArgumentException("Empty spatial subscription");
        Region r = new Region(bounds);
        r.link = r.subscribe(0, java.util.Objects.requireNonNull(listener), ScriptClasses.caller());
        regions.add(r);
        index(r, true);
        return r.link;
    }

    private java.util.List<Region> edit(java.util.List<Region> old, Region r, boolean add) {
        var next = old == null ? new java.util.ArrayList<Region>() : new java.util.ArrayList<>(old);
        if (add) next.add(r); else next.remove(r);
        return java.util.List.copyOf(next);
    }

    private void index(Region r, boolean add) {
        AABB b = r.bounds;
        int x0 = (int)Math.floor(b.minX) >> 4, x1 = (int)Math.floor(Math.nextDown(b.maxX)) >> 4;
        int z0 = (int)Math.floor(b.minZ) >> 4, z1 = (int)Math.floor(Math.nextDown(b.maxZ)) >> 4;
        if ((long)(x1-x0+1)*(z1-z0+1) > 256) { large = edit(large, r, add); return; }
        for (int x=x0; x<=x1; x++) for (int z=z0; z<=z1; z++) {
            long key = ChunkPos.asLong(x,z);
            var list = edit(chunks.get(key), r, add);
            if (list.isEmpty()) chunks.remove(key); else chunks.put(key, list);
        }
    }

    public boolean listened() { return regions.size() != 0; }
    public void emit(double x, double y, double z, T value) {
        var local = chunks.get(ChunkPos.asLong((int)Math.floor(x)>>4, (int)Math.floor(z)>>4));
        var global = large;
        if (local != null) for (Region r : local) if (r.bounds.contains(x,y,z)) r.emit(value);
        for (Region r : global) if (r.bounds.contains(x,y,z)) r.emit(value);
    }
    @Override public void close() { regions.forEach(r -> r.link.close()); }

    /** One notification per changed world block at level tick end. Uses the block centre. */
    public static Subscription blocks(ServerLevel level, AABB bounds, Consumer<BlockPos> listener) {
        return com.gaodynasty.gdynworld.internal.concurrent.BlockSignals.of(level).on(bounds, listener);
    }
}
