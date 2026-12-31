package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.phys.Vec3;

/** Server-side approach to an actual ladder or a low freeboard water exit.
 * Only local cells survive across ticks. No attachment or forced position changes. */
public record DeckBoard(Piece ship, BlockPos bottom, BlockPos exit, int height, boolean water) {
    public boolean ladder() { return height > 0; }
    public Vec3 approach() { return DeckPath.world(ship,Vec3.atBottomCenterOf(bottom)); }
    public Vec3 landing() { return DeckLink.feet(ship,exit); }

    private static boolean wet(GdynNpc npc, Vec3 p) {
        BlockPos at = BlockPos.containing(p);
        return npc.level().hasChunkAt(at) && npc.level().getFluidState(at).is(FluidTags.WATER);
    }

    private static boolean waterAccess(GdynNpc npc, Vec3 p) {
        return (wet(npc,p.add(0,.3,0)) || wet(npc,p.add(0,-.4,0))) && !wet(npc,p.add(0,1.25,0));
    }

    private static boolean rung(Piece p, BlockPos at, Direction facing) {
        var state = p.get(at);
        return state.getBlock() instanceof LadderBlock && state.getValue(LadderBlock.FACING) == facing;
    }

    public boolean valid(GdynNpc npc) {
        if (!DeckPath.usable(ship,npc) || npc.isPassenger() || ship.turn(new Vec3(0,1,0)).y < .98
                || !DeckLink.clear(npc,ship,exit)) return false;
        if (ladder()) {
            Direction out = Direction.fromDelta(bottom.getX()-exit.getX(),0,bottom.getZ()-exit.getZ());
            if (out == null) return false;
            for (int i=0;i<height;i++) if (!rung(ship,bottom.above(i),out)) return false;
            if (!ship.get(bottom.above(height)).isAir() || !ship.get(bottom.above(height+1)).isAir()) return false;
        }
        return true;
    }

    public static DeckBoard find(GdynNpc npc, Piece ship, boolean swim, boolean aboard, Vec3 goal, int attempt) {
        if (ship == null || !DeckPath.usable(ship,npc)) return null;
        DeckBoard best = null;
        double score = Double.POSITIVE_INFINITY;
        var ladders = DeckLink.ladders(ship);
        for (int n=0;n<Math.min(32,ladders.size());n++) {
            BlockPos base = ladders.get(Math.floorMod(attempt*32+n,ladders.size()));
            var state = ship.get(base);
            if (!(state.getBlock() instanceof LadderBlock)) continue;
            Direction out = state.getValue(LadderBlock.FACING);
            int h=1;
            while (h<32 && rung(ship,base.above(h),out)) h++;
            BlockPos exit = base.above(h-1).relative(out.getOpposite());
            Vec3 start = DeckPath.world(ship,Vec3.atBottomCenterOf(base));
            Vec3 end = DeckLink.feet(ship,exit);
            if (end.y > goal.y+1.1 || end.y < npc.getY()+.6) continue;
            boolean water = !aboard && waterAccess(npc,start);
            if (water && !swim) continue;
            if (aboard && !Double.isFinite(DeckPath.top(ship,base.below()))) continue;
            if (!aboard && !water) {
                BlockPos floor = BlockPos.containing(start.subtract(0,.35,0));
                if (!DeckLink.clear(npc,null,floor) || Math.abs(floor.getY()+1-start.y)>.55) continue;
            }
            double cost = start.distanceTo(npc.position())+end.distanceTo(goal)+h;
            if (cost >= score) continue;
            DeckBoard candidate = new DeckBoard(ship,base,exit,h,water);
            if (candidate.valid(npc)) { best=candidate; score=cost; }
        }
        if (!swim || aboard) return best;
        var edges = DeckLink.edges(ship);
        for (int n=0;n<Math.min(96,edges.size());n++) {
            var edge = edges.get(Math.floorMod(attempt*96+n,edges.size()));
            BlockPos base = edge.floor().relative(edge.out());
            Vec3 start = DeckPath.world(ship,Vec3.atBottomCenterOf(base));
            if (!waterAccess(npc,start) || !ship.get(base.above()).isAir()
                    || !ship.get(base.above(2)).isAir()) continue;
            double cost = start.distanceTo(npc.position())+DeckLink.feet(ship,edge.floor()).distanceTo(goal)+2;
            if (cost >= score) continue;
            DeckBoard candidate = new DeckBoard(ship,base,edge.floor(),0,true);
            if (candidate.valid(npc)) { best=candidate; score=cost; }
        }
        return best;
    }

    /** Last stroke at a low lip only. Keep vanilla collision and gravity. */
    public boolean stroke(GdynNpc npc) {
        Vec3 start = approach();
        if (!waterAccess(npc,start) || npc.position().distanceToSqr(start)>36) return false;
        if (!ladder() && npc.isInWater() && npc.position().subtract(start).horizontalDistanceSqr()<.36
                && npc.getY() < landing().y && npc.getY() >= start.y-.65 && npc.horizontalCollision) {
            Vec3 v = npc.getDeltaMovement();
            npc.setDeltaMovement(v.x, Math.max(v.y,.24), v.z);
        }
        return true;
    }

    public boolean landed(GdynNpc npc) {
        return npc.onGround() && DeckLink.source(npc)==ship && npc.position().distanceToSqr(landing())<.65;
    }

    public boolean atRungs(GdynNpc npc) {
        Vec3 delta = npc.position().subtract(approach());
        return ladder() && delta.horizontalDistanceSqr()<.26 && delta.y>=-.65 && delta.y<=height+.6;
    }

    /** Finite climb speed, including tangential velocity of the rung. Vanilla travel
     * still resolves walls, head hits and gravity. A broken ladder releases immediately. */
    public boolean climb(GdynNpc npc) {
        Vec3 start = approach(), end = landing(), pos = npc.position();
        boolean over = pos.y >= end.y+.025 || pos.y >= end.y-.08
                && pos.subtract(end).horizontalDistanceSqr()<.48;
        if (!atRungs(npc) && (!over || pos.distanceToSqr(end)>1.6)) return false;
        Vec3 target = over ? end : DeckPath.world(ship,Vec3.atBottomCenterOf(bottom)
                .add(0,Math.min(height,DeckPath.local(ship,pos).y-bottom.getY()+.4),0));
        Vec3 drift = ship.velocityAt(pos).scale(.05);
        Vec3 steer = target.subtract(pos).multiply(1,0,1);
        if (steer.lengthSqr()>.0144) steer=steer.normalize().scale(.12);
        if (drift.lengthSqr()>.25 || pos.y < start.y-.7) return false;
        double up = .17;
        if (over) up = pos.subtract(end).horizontalDistanceSqr()<.31 || pos.y>end.y+.12 ? -.08 : .01;
        npc.setDeltaMovement(steer.add(drift).add(0,up,0));
        return true;
    }
}
