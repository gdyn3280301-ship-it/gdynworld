package com.gaodynasty.gdynworld.internal.physics.backend;

import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Server-thread scratch. Compare topology once per level, not once per viewer. No retained body references. */
final class SyncActivity {
    private static final class Entry {
        int id, moved, dressed, revision;
        double radius, x, z;
        boolean visible;
    }
    static final class Viewer {
        double x, z, distance;
        boolean initial = true, membership;
        final BitSet deferred = new BitSet();
        boolean full(ServerPlayer p, double view, boolean reset) {
            boolean full = reset || initial || x != p.getX() || z != p.getZ() || distance != view;
            x = p.getX();
            z = p.getZ();
            distance = view;
            if (full) deferred.clear();
            initial = membership = false;
            return full;
        }
    }
    final Map<ServerPlayer, Viewer> viewers = new IdentityHashMap<>();
    private final List<Shown> active = new ArrayList<>();
    private final BitSet activeSlots = new BitSet();
    // Only merge when a sleeping body missed its lower-frequency send slot.
    // Preserve source order and never retain the body itself between frames.
    Collection<Shown> incremental(Viewer viewer) {
        BitSet pending = viewer.deferred;
        if (pending.isEmpty()) return active;
        // A still-moving body is already present, even if its previous send was deferred.
        pending.andNot(activeSlots);
        if (pending.isEmpty()) return active;
        pending.or(activeSlots);
        nearby.clear();
        for (int i=pending.nextSetBit(0); i>=0; i=pending.nextSetBit(i+1)) nearby.add(indexed.get(i));
        pending.clear();
        return nearby;
    }

    private final List<Entry> previous = new ArrayList<>();
    boolean rebuildPieces;
    private int tick;

    boolean prepare(Collection<? extends Shown> bodies, int now) {
        boolean reset = previous.size() != bodies.size() || now != tick + 1;
        tick = now;
        int i = 0;
        rebuildPieces=false;
        activeSlots.clear();
        active.clear();
        for (Shown b : bodies) {
            if (i == previous.size()) previous.add(new Entry());
            b.syncSlot = i;
            indexed.add(b);
            Entry e = previous.get(i++);
            boolean visible = b.visible();
            if (e.id != b.net) reset = true;
            if (b instanceof BodyBase body) {
                if (e.revision!=body.pieceRevision || e.visible!=visible && !body.pieces().isEmpty())
                    rebuildPieces=true;
                e.revision=body.pieceRevision;
            }
            if (e.visible != visible || e.x != b.x || e.z != b.z || e.radius != b.radius
                    || e.moved != b.moved || e.dressed != b.dressed || b.dented == now
                    || b.dressed >= now || b.moved >= now) {
                active.add(b);
                activeSlots.set(b.syncSlot);
            }
            e.id = b.net; e.visible = visible; e.x = b.x; e.z = b.z; e.radius = b.radius;
            e.moved = b.moved; e.dressed = b.dressed;
        }
        if (i < previous.size()) previous.subList(i, previous.size()).clear();
        rebuildPieces |= reset;
        return reset;
    }

    // Only build for large multi-viewer frames. Keep big ships outside the grid so
    // a single very large radius cannot inflate the search of every other body.
    private static final int SHIFT = 7;
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap heads = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private int[] next = new int[0];
    private final List<Shown> indexed = new ArrayList<>(), nearby = new ArrayList<>();
    private final BitSet large = new BitSet(), selected = new BitSet();
    private double range;
    private boolean gridBuilt;

    Collection<? extends Shown> candidates(Collection<? extends Shown> bodies, ServerPlayer player, double view) {
        if (bodies.size() < 256) return bodies;
        if (!gridBuilt) {
            gridBuilt = true;
            if (next.length < bodies.size()) next = new int[bodies.size()];
            range = 0;
            for (int i=0; i<indexed.size(); i++) {
                Shown b = indexed.get(i);
                double reach = BodySync.reach(b.radius, view) + 16;
                if (!(reach <= 256)) {
                    large.set(i);
                    continue;
                }
                range = Math.max(range, reach);
                next[i] = heads.put(key(cell(b.x), cell(b.z)), i + 1);
            }
        }
        selected.clear();
        selected.or(large);
        int x1 = cell(player.getX() + range), z1 = cell(player.getZ() + range);
        for (int x = cell(player.getX() - range); x <= x1; x++) {
            for (int z = cell(player.getZ() - range); z <= z1; z++) {
                for (int k = heads.get(key(x, z)); k != 0; k = next[k - 1]) selected.set(k - 1);
            }
        }
        nearby.clear();
        for (int i = selected.nextSetBit(0); i >= 0; i = selected.nextSetBit(i + 1)) nearby.add(indexed.get(i));
        return nearby;
    }

    private static int cell(double v) { return (int)Math.floor(v) >> SHIFT; }
    private static long key(int x, int z) { return net.minecraft.world.level.ChunkPos.asLong(x, z); }

    void endFrame() {
        active.clear();
        if (gridBuilt) {
            heads.clear();
            gridBuilt = false;
        }
        indexed.clear();
        nearby.clear();
        large.clear();
    }

}
