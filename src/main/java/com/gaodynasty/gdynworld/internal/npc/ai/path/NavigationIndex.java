package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.pathfinder.Path;
import java.util.BitSet;
import java.util.Iterator;
import java.util.Set;

/** Server-thread broad phase for bursts of block edits. The vanilla predicate still runs in original order. */
public final class NavigationIndex {
    public interface Owner {
        NavigationIndex gdynworld$navigation();
    }
    public interface PathWatch {
        void gdynworld$track();
    }
    private static final java.util.concurrent.atomic.AtomicLong PATH_EDITS = new java.util.concurrent.atomic.AtomicLong();
    public static void pathEdited() { PATH_EDITS.incrementAndGet(); }
    public static void changed(Mob mob) {
        if (mob.level() instanceof ServerLevel level && level.getServer().isSameThread()) {
            NavigationIndex index = ((Owner)level).gdynworld$navigation();
            if (index != null && index.mobs != null) {
                int i = index.positions.getInt(mob);
                if (i >= 0) index.always.set(i);
            }
        }
    }
    private final Long2ObjectOpenHashMap<BitSet> nearby = new Long2ObjectOpenHashMap<>();
    private final Reference2IntOpenHashMap<Mob> positions = new Reference2IntOpenHashMap<>();
    private final BitSet always = new BitSet();
    private Mob[] mobs;
    private int queries;
    private long tick = Long.MIN_VALUE, edits;

    public NavigationIndex() { positions.defaultReturnValue(-1); }

    public void reset() {
        if (mobs != null) {
            mobs = null;
            nearby.clear();
            positions.clear();
            always.clear();
        }
        queries = 0;
    }

    public Iterator<Mob> candidates(Set<Mob> set, BlockPos pos, long now) {
        if (now != tick || (mobs != null && (edits != PATH_EDITS.get() || mobs.length != set.size()))) {
            reset();
            tick = now;
        }
        // Isolated updates cost less as a straight scan. Only index repeated changes in large worlds.
        if (++queries < 3) return set.iterator();
        if (mobs == null) {
            edits = PATH_EDITS.get();
            mobs = set.toArray(Mob[]::new);
            for (int i=0; i<mobs.length; i++) {
                positions.put(mobs[i], i);
                index(mobs[i], i);
            }
        }
        BitSet local = nearby.get(ChunkPos.asLong(pos));
        Mob[] snapshot = mobs;
        BitSet selected = (BitSet)always.clone();
        if (local != null) selected.or(local);
        return new Iterator<>() {
            int next = selected.nextSetBit(0);
            public boolean hasNext() { return next >= 0; }
            public Mob next() {
                if (next < 0) throw new java.util.NoSuchElementException();
                Mob result = snapshot[next];
                next = selected.nextSetBit(next + 1);
                return result;
            }
        };
    }

    private void index(Mob mob, int i) {
        var nav = mob.getNavigation();
        if (nav == null || !(nav.getClass() == GroundPathNavigation.class && mob.getClass().getModule() == Mob.class.getModule()
                || nav.getClass() == NpcNavigation.class && mob.getClass() == GdynNpc.class
                && !((NpcNavigation)nav).hasFailureBounds())) {
            always.set(i);
            return;
        }
        Path path = nav.getPath();
        if (path == null) return;
        if (path.getClass() != Path.class || path.getNodeCount() > 96 || path.getNextNodeIndex() < 0) {
            always.set(i);
            return;
        }
        var end = path.getEndNode();
        if (end == null) return;
        ((PathWatch)path).gdynworld$track();
        // Vanilla uses midpoint and remaining nodes. Full count + half a chunk accommodates
        // movement inside this chunk. A section change marks the mob unconditional.
        double x = (mob.getX()+end.x)*.5, z = (mob.getZ()+end.z)*.5;
        int r = path.getNodeCount()+9;
        int x0 = (int)Math.floor(x-r)>>4, x1 = (int)Math.floor(x+r)>>4;
        int z0 = (int)Math.floor(z-r)>>4, z1 = (int)Math.floor(z+r)>>4;
        if ((x1-x0+1)*(z1-z0+1) > 64 || nearby.size() >= 1024) { always.set(i); return; }
        for (int a=x0; a<=x1; a++) for (int b=z0; b<=z1; b++)
            nearby.computeIfAbsent(ChunkPos.asLong(a,b), k -> new BitSet()).set(i);
    }
}
