package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.WeakHashMap;

/** Server-thread walking seam. Null space denotes real terrain in the NPC's level.
 * Cached geometry contains only local coordinates, never a strong reference to a ship. */
public record DeckLink(Piece from, Piece to, BlockPos entry, BlockPos exit, boolean jump) {
    private static final Direction[] SIDES = {Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST};
    record Edge(BlockPos floor, Direction out) {}
    private record Pair(BlockPos inner, BlockPos outer, Vec3 a, Vec3 b, boolean jump) {}
    private record Window(long tick, int start, int version, ArrayList<Pair> pairs) {}
    private record Rim(int version, ArrayList<Edge> edges, ArrayList<BlockPos> ladders, WeakHashMap<Piece,Window> windows) {}
    private static final WeakHashMap<Piece,Rim> RIMS = new WeakHashMap<>();

    private static Rim rim(Piece p) {
        Rim cached = RIMS.get(p);
        if (cached != null && cached.version == p.shape.version) return cached;
        var edges = new ArrayList<Edge>();
        var ladders = new ArrayList<BlockPos>();
        var it = p.filled().iterator();
        while (it.hasNext()) {
            BlockPos cell = BlockPos.of(it.nextLong());
            if (p.get(cell).getBlock() instanceof net.minecraft.world.level.block.LadderBlock
                    && !(p.get(cell.below()).getBlock() instanceof net.minecraft.world.level.block.LadderBlock))
                ladders.add(cell);
            if (!p.get(cell.above()).isAir()) continue;
            for (Direction side : SIDES)
                if (p.get(cell.relative(side)).isAir()) edges.add(new Edge(cell,side));
        }
        Rim result = new Rim(p.shape.version,edges,ladders,new WeakHashMap<>());
        RIMS.put(p,result);
        return result;
    }

    static java.util.List<Edge> edges(Piece p) { return rim(p).edges; }
    static java.util.List<BlockPos> ladders(Piece p) { return rim(p).ladders; }

    static Vec3 feet(Piece p, BlockPos floor) {
        Vec3 pos = Vec3.atBottomCenterOf(floor.above());
        return p == null ? pos : DeckPath.world(p,pos);
    }

    public Vec3 approach() { return feet(from,entry); }
    public Vec3 landing() { return feet(to,exit); }

    static boolean clear(GdynNpc npc, Piece p, BlockPos floor) {
        if (p == null && !npc.level().hasChunkAt(floor)) return false;
        var level = p == null ? npc.level() : p.space();
        BlockPos at = p == null ? floor : p.at(floor);
        var state = level.getBlockState(at);
        if (!state.getFluidState().isEmpty() || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS)
                || !state.isCollisionShapeFullBlock(level,at)) return false;
        for (int i=1;i<=2;i++) {
            BlockPos head = at.above(i);
            var block = level.getBlockState(head);
            if (!block.getFluidState().isEmpty() || block.is(Blocks.FIRE) || block.is(Blocks.SOUL_FIRE)
                    || !block.getCollisionShape(level,head).isEmpty()) return false;
        }
        return true;
    }

    private static boolean active(GdynNpc npc, Piece p) {
        return p == null || DeckPath.usable(p,npc) && p.turn(new Vec3(0,1,0)).y > .98;
    }

    public boolean landingSafe(GdynNpc npc) {
        return active(npc,to) && clear(npc,to,exit);
    }

    public boolean valid(GdynNpc npc) {
        if (!active(npc,from) || !active(npc,to)) return false;
        Vec3 a = approach(), b = landing();
        double gap = a.subtract(b).horizontalDistanceSqr();
        if (jump) return gap >= .56 && gap <= 11 && Math.abs(a.y-b.y) <= 2.35
                && clear(npc,from,entry) && clear(npc,to,exit);
        if (gap < .64 || gap > 1.30 || Math.abs(a.y-b.y) > Math.min(.25,npc.maxUpStep())) return false;
        Vec3 va = from == null ? Vec3.ZERO : from.velocityAt(a);
        Vec3 vb = to == null ? Vec3.ZERO : to.velocityAt(b);
        return va.distanceToSqr(vb) <= .25 && clear(npc,from,entry) && clear(npc,to,exit)
                && npc.level().noCollision(npc, new net.minecraft.world.phys.AABB(
                        Math.min(a.x,b.x)-npc.getBbWidth()/2, Math.max(a.y,b.y)+.001,
                        Math.min(a.z,b.z)-npc.getBbWidth()/2, Math.max(a.x,b.x)+npc.getBbWidth()/2,
                        Math.max(a.y,b.y)+npc.getBbHeight(), Math.max(a.z,b.z)+npc.getBbWidth()/2));
    }

    public boolean landed(GdynNpc npc) {
        if (!npc.onGround() || DeckPath.standing(npc) != to) return false;
        if (to == null && !npc.getOnPos().equals(exit)) return false;
        Vec3 b = landing();
        return npc.position().subtract(b).horizontalDistanceSqr() <= .16 && Math.abs(npc.getY()-b.y)<.32;
    }

    public static Piece source(GdynNpc npc) { return DeckPath.standing(npc); }

    /** Probe the other space just outside each local rim, not every pair of deck cells.
     * Rotate the bounded probe window on subsequent retries for very large vessels. */
    public static DeckLink find(GdynNpc npc, Piece src, Piece dest, Vec3 goal, int attempt, DeckLink previous) {
        if (src == dest || !active(npc,src) || !active(npc,dest)) return null;
        Piece p = src != null ? src : dest;
        Piece other = src != null ? dest : null;
        Rim rim = rim(p);
        if (rim.edges.isEmpty()) return null;
        int start = rim.edges.size() <= 128 ? 0 : Math.floorMod(attempt*128,rim.edges.size());
        long tick = npc.level().getGameTime();
        int version = other == null ? 0 : other.shape.version;
        Window window = rim.windows.get(other);
        if (window == null || window.tick != tick || window.start != start || window.version != version) {
            window = new Window(tick,start,version,probe(npc,p,other,rim.edges,start));
            rim.windows.put(other,window);
        }
        double best = Double.POSITIVE_INFINITY;
        DeckLink chosen = null;
        for (Pair pair : window.pairs) {
            double cost = (pair.jump ? 5 : 0) + npc.position().distanceTo(src == null ? pair.b : pair.a)
                    + goal.distanceTo(src == null ? pair.a : pair.b);
            if (previous != null && previous.from == src && previous.to == dest
                    && previous.entry.equals(src == null ? pair.outer : pair.inner)) cost += 16;
            if (cost >= best) continue;
            DeckLink link = src == null ? new DeckLink(null,dest,pair.outer,pair.inner,pair.jump)
                    : new DeckLink(src,dest,pair.inner,pair.outer,pair.jump);
            if (link.valid(npc) && (!link.jump || DeckJump.plan(npc,link,DeckJump.takeoff(link),false) != null)) {
                chosen = link;
                best = cost;
            }
        }
        return chosen;
    }

    private static ArrayList<Pair> probe(GdynNpc npc, Piece p, Piece other, ArrayList<Edge> edges, int start) {
        var pairs = new ArrayList<Pair>();
        int count = Math.min(128,edges.size());
        for (int i=0;i<count;i++) {
            Edge edge = edges.get((start+i)%edges.size());
            Vec3 a = feet(p,edge.floor);
            if (!clear(npc,p,edge.floor)) continue;
            // A recessed floor below the gap must not hide a level landing farther out.
            search: for (int span=1;span<=3;span++) {
                Vec3 outside = feet(p,edge.floor.relative(edge.out,span));
                Vec3 local = other == null ? outside : DeckPath.local(other,outside);
                BlockPos base = BlockPos.containing(local.x,local.y-.5,local.z);
                for (int dy=2;dy>=-2;dy--) {
                    BlockPos opposite = base.offset(0,dy,0);
                    if (!clear(npc,other,opposite)) continue;
                    Vec3 end = feet(other,opposite);
                    if (outside.subtract(end).horizontalDistanceSqr() > .48) continue;
                    boolean jump = span > 1 || Math.abs(a.y-end.y) > .25
                            || a.subtract(end).horizontalDistanceSqr() > 1.30;
                    pairs.add(new Pair(edge.floor,opposite,a,end,jump));
                    if (dy >= 0 || !jump) break search;
                    break;
                }
            }
        }
        return pairs;
    }
}
