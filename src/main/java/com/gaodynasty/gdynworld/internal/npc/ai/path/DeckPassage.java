package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.physics.NavLinks;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.Predicate;

/** Server-thread index, scoped to the source/destination pair. */
public final class DeckPassage implements Handle {
    private record Pair(ServerLevel level, Piece from, Piece to) {}
    private static final Map<Pair,List<DeckPassage>> LINKS = new HashMap<>();
    final Object queueKey=new Object();
    private final Pair pair;
    private final DeckLink link;
    private final double cost;
    public final int capacity;
    private Predicate<GdynNpc> allowed;
    private NavLinks.Action action;
    private static final org.slf4j.Logger LOG = com.mojang.logging.LogUtils.getLogger();

    private DeckPassage(Pair pair, DeckLink link, int capacity, double cost,
                        Predicate<GdynNpc> allowed, NavLinks.Action action) {
        this.pair=pair;
        this.link=link;
        this.capacity=capacity;
        this.cost=cost;
        this.allowed=Objects.requireNonNull(allowed);
        this.action=Objects.requireNonNull(action);
    }

    public static DeckPassage register(ServerLevel level, NavLinks.End a, NavLinks.End b, int capacity,
                                       double cost, Predicate<GdynNpc> allowed, NavLinks.Action action) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Server thread required");
        if (capacity<1 || !Double.isFinite(cost) || cost<0 || a.piece()==b.piece())
            throw new IllegalArgumentException("Expected distinct spaces, positive capacity and non-negative cost");
        Piece src = piece(level,a), dest = piece(level,b);
        Pair pair = new Pair(level,src,dest);
        DeckPassage result = new DeckPassage(pair,new DeckLink(src,dest,a.floor(),b.floor(),false),
                capacity,cost,allowed,action);
        LINKS.computeIfAbsent(pair,k->new ArrayList<>()).add(result);
        return result;
    }

    private static Piece piece(ServerLevel level, NavLinks.End end) {
        if (end.piece()==null) return null;
        if (end.piece() instanceof Piece p && !p.closed() && p.space().owner()==level) return p;
        throw new IllegalArgumentException("Expected a live piece in this level");
    }

    public static DeckPassage find(GdynNpc npc, Piece from, Piece to, Vec3 goal) {
        if (LINKS.isEmpty()) return null;
        var group=LINKS.get(new Pair((ServerLevel)npc.level(),from,to));
        if (group==null) return null;
        DeckPassage best=null;
        double distance=Double.POSITIVE_INFINITY;
        for (var r:List.copyOf(group)) {
            if (!r.valid(npc)) continue;
            double score=r.entry().distanceTo(npc.position())+r.cost+r.link.landing().distanceTo(goal);
            if (score<distance) { best=r; distance=score; }
        }
        return best;
    }

    public Vec3 entry() { return link.approach(); }
    public Piece source() { return pair.from; }

    public boolean valid(GdynNpc npc) {
        if (!active() || npc.level()!=pair.level) return false;
        if (pair.from!=null && pair.from.closed() || pair.to!=null && pair.to.closed()) {
            close();
            return false;
        }
        if (pair.from!=null && !DeckPath.usable(pair.from,npc) || !link.landingSafe(npc)
                || !DeckLink.clear(npc,pair.from,link.entry())) return false;
        try { return allowed.test(npc) && active(); }
        catch (RuntimeException e) { LOG.warn("Navigation condition failed",e); close(); return false; }
    }

    public NavLinks.Result tick(GdynNpc npc,int ticks) {
        if (!active() || ticks>=400) return NavLinks.Result.FAILED;
        if (link.landed(npc)) return NavLinks.Result.COMPLETE;
        try {
            var result=action.tick(npc,entry(),link.landing(),ticks);
            if (!active() || result==null || result==NavLinks.Result.COMPLETE && !link.landed(npc))
                return NavLinks.Result.FAILED;
            return result;
        } catch (RuntimeException e) {
            LOG.warn("Navigation action failed",e);
            close();
            return NavLinks.Result.FAILED;
        }
    }

    static void sweep(ServerLevel level, boolean unload) {
        DeckQueue.sweep(level,unload);
        if (LINKS.isEmpty()) return;
        LINKS.entrySet().removeIf(entry -> {
            Pair key=entry.getKey();
            if (key.level!=level || !unload && (key.from==null || !key.from.closed())
                    && (key.to==null || !key.to.closed())) return false;
            for (var link:entry.getValue()) {
                link.action=null;
                link.allowed=null;
            }
            return true;
        });
    }

    @Override public boolean active() { return action!=null; }
    @Override public void close() {
        if (!active()) return;
        var group=LINKS.get(pair);
        group.remove(this);
        if (group.isEmpty()) LINKS.remove(pair);
        allowed=null;
        action=null;
    }
}
