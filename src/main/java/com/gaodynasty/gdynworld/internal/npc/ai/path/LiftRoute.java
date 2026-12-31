package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.physics.NavLinks;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.move.GroundMode;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** One physical cabin, with the script responsible for power, calls and scheduling. */
public final class LiftRoute implements Node {
    private static final Map<ServerLevel,List<Lift>> LIFTS = new IdentityHashMap<>();
    private static final class Lift implements Handle {
        final ServerLevel level;
        final Piece piece;
        final BlockPos floor;
        final int capacity;
        final List<BlockPos> stops;
        final Object queue = new Object();
        java.util.function.BiConsumer<GdynNpc,BlockPos> request;
        boolean closed;
        Lift(ServerLevel level,Piece piece,BlockPos floor,int capacity,List<BlockPos> stops) {
            this.level=level; this.piece=piece; this.floor=floor; this.capacity=capacity; this.stops=stops;
        }
        public boolean active() { return !closed && !piece.closed(); }
        public void close() {
            if (closed) return;
            closed=true;
            request=null;
            var list=LIFTS.get(level);
            if (list!=null && list.remove(this) && list.isEmpty()) LIFTS.remove(level);
        }
    }

    public static Handle register(ServerLevel level, NavLinks.End cabin, int capacity, java.util.function.BiConsumer<GdynNpc,BlockPos> request, BlockPos[] floors) {
        if (!level.getServer().isSameThread() || !(cabin.piece() instanceof Piece p) || p.closed()
                || p.space().owner()!=level || capacity<1 || floors.length<2)
            throw new IllegalArgumentException("Expected a live elevator and at least two stops");
        var stops=Arrays.stream(floors).map(BlockPos::immutable).distinct().toList();
        if (stops.size()<2) throw new IllegalArgumentException("Duplicate elevator stops");
        Lift lift=new Lift(level,p,cabin.floor(),capacity,stops);
        lift.request=Objects.requireNonNull(request);
        LIFTS.computeIfAbsent(level,k->new ArrayList<>()).add(lift);
        return lift;
    }

    static void unload(ServerLevel level) {
        var list=LIFTS.remove(level);
        if (list!=null) for (var lift:list) lift.close();
    }

    private final Lift lift;
    private final DeckLink enter, leave;
    private DeckQueue ticket;
    private boolean aboard, called;
    private int ticks;
    private LiftRoute(Lift lift,BlockPos from,BlockPos to) {
        this.lift=lift;
        enter=new DeckLink(null,lift.piece,from,lift.floor,false);
        leave=new DeckLink(lift.piece,null,lift.floor,to,false);
    }
    public Vec3 entry() { return enter.approach(); }

    public static LiftRoute find(GdynNpc npc,Vec3 target) {
        var lifts=LIFTS.get(npc.level());
        if (lifts==null || Math.abs(npc.getY()-target.y)<2) return null;
        LiftRoute best=null;
        double score=Double.POSITIVE_INFINITY;
        for (var lift:lifts) {
            if (!lift.active()) continue;
            BlockPos from=null,to=null;
            double a=32,b=32;
            for (var stop:lift.stops) {
                double y=stop.getY()+1;
                Vec3 at=Vec3.atBottomCenterOf(stop.above());
                if (Math.abs(y-npc.getY())<1.1 && at.distanceTo(npc.position())<a) {
                    from=stop; a=at.distanceTo(npc.position());
                }
                if (Math.abs(y-target.y)<1.1 && at.distanceTo(target)<b) {
                    to=stop; b=at.distanceTo(target);
                }
            }
            if (from!=null && to!=null && from!=to && a+b<score
                    && DeckLink.clear(npc,null,from) && DeckLink.clear(npc,null,to)) {
                score=a+b;
                best=new LiftRoute(lift,from,to);
            }
        }
        return best;
    }

    @Override public Status tick(GdynNpc npc) {
        if (!lift.active() || npc.level()!=lift.level || npc.isPassenger() || ++ticks>1200
                || !DeckPath.usable(lift.piece,npc) || !DeckLink.clear(npc,lift.piece,lift.floor))
            return Status.FAILURE;
        if (aboard && leave.landed(npc)) return Status.SUCCESS;
        if (!aboard && npc.position().distanceToSqr(entry())>2.25) return Status.FAILURE;
        long now=lift.level.getGameTime();
        if (ticket==null || ticket.expired(now)) {
            if (ticket!=null) ticket.close();
            ticket=new DeckQueue(lift.level,lift.queue,lift.capacity);
        }
        if (!ticket.enter(now)) return Status.RUNNING;
        var support=DeckLink.source(npc);
        if (!aboard && support==lift.piece && npc.onGround()
                && npc.position().distanceToSqr(leave.approach())<.16) {
            aboard=true;
            called=false;
        }
        if (!called) {
            called=true;
            try { lift.request.accept(npc,aboard ? leave.exit() : enter.entry()); }
            catch (RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().warn("Elevator request failed",e);
                return Status.FAILURE;
            }
            if (!lift.active()) return Status.FAILURE;
        }
        Vec3 cabin=leave.approach();
        if (!aboard) {
            if (enter.valid(npc)) GroundMode.INSTANCE.steer(npc,cabin,1);
            else if (support==lift.piece) return Status.FAILURE;
            else if (npc.onGround() && npc.position().distanceToSqr(entry())>.09)
                GroundMode.INSTANCE.steer(npc,entry(),.65);
        } else {
            if (npc.position().distanceToSqr(cabin)>2.25) return Status.FAILURE;
            if (leave.valid(npc)) GroundMode.INSTANCE.steer(npc,leave.landing(),1);
            else if (support==lift.piece && npc.position().distanceToSqr(cabin)>.09)
                GroundMode.INSTANCE.steer(npc,cabin,.7);
            else if (npc.onGround() && support!=lift.piece) return Status.FAILURE;
        }
        return Status.RUNNING;
    }

    @Override public void stop(GdynNpc npc) {
        if (ticket!=null) ticket.close();
        ticket=null;
        npc.getNavigation().stop();
    }
}
