package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.physics.Forms;
import com.gaodynasty.gdynworld.internal.physics.solver.Cut;
import com.gaodynasty.gdynworld.internal.physics.solver.Shape;
import com.gaodynasty.gdynworld.internal.portal.Door;
import com.gaodynasty.gdynworld.internal.portal.DoorNet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.network.PacketDistributor;
import com.gaodynasty.gdynworld.internal.portal.Doors;
import com.gaodynasty.gdynworld.internal.portal.Way;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keep one authoritative solver until the center crosses. Map exit block shapes into the
 * source frame on the server thread. Both halves contribute torque about the same center.
 * No foreign world or chunk is touched by solver workers.
 */
final class ExitTerrain {
    private final BuiltinWorld world;
    private final Map<BuiltinBody,Slice> slices = new IdentityHashMap<>();
    private static final int MAX_BOXES = 1024;

    private static final class Slice {
        Door in, out;
        int frame, terrain;
        boolean blocked;
        final Map<ServerPlayer,Boolean> viewers=new IdentityHashMap<>();
        List<DoorNet.Part> mesh=List.of();
        long version=Long.MIN_VALUE;

        void stop(BuiltinBody b) {
            for (var p:viewers.keySet()) if (!p.hasDisconnected() && !p.isRemoved())
                PacketDistributor.sendToPlayer(p,new DoorNet.Slice(p.level().dimension().location(),
                        b.net,0,false,b.pose(),List.of()));
            viewers.clear();
        }

        void show(BuiltinBody b,ServerLevel target,Way way) {
            if (blocked || b.pieces().isEmpty() || in.front(b.center())>b.radius+.25) {
                if (!viewers.isEmpty()) stop(b);
                return;
            }
            int size=0;
            long key=1;
            for (var piece:b.pieces()) {
                size+=piece.size();
                key=31*(key*31+piece.net)+piece.shape.version;
                if (size>DoorNet.Slice.LIMIT) break;
            }
            if (size==0 || size>DoorNet.Slice.LIMIT) {
                if (!viewers.isEmpty()) stop(b);
                return;
            }
            boolean changed=version!=key;
            if (changed) {
                var next=new ArrayList<DoorNet.Part>();
                for (var piece:b.pieces()) {
                    var cells=new ArrayList<DoorNet.Cell>();
                    piece.each((pos,state)->cells.add(new DoorNet.Cell(pos,state)));
                    if (!cells.isEmpty()) next.add(new DoorNet.Part(piece.local(),cells));
                }
                mesh=List.copyOf(next);
                version=key;
            }
            viewers.entrySet().removeIf(e->{
                var p=e.getKey();
                return p.isRemoved() || p.hasDisconnected() || p.level()!=(e.getValue()?target:b.level())
                        || p.position().distanceToSqr((e.getValue()?out:in).at())>64*64;
            });
            send(b,b.level(),in,false,b.pose(),changed);
            send(b,target,out,true,way.rigid(b.pose()),changed);
        }

        void send(BuiltinBody b, ServerLevel level, Door d,boolean remote,Colliders.Pose pose,boolean changed) {
            for (var player:level.players()) {
                if (player.position().distanceToSqr(d.at())>64*64) continue;
                boolean first=viewers.put(player,remote)==null;
                if (!remote && !first && level.getGameTime()%4!=0) continue;
                PacketDistributor.sendToPlayer(player,new DoorNet.Slice(level.dimension().location(),b.net,d.id(),
                        remote,pose,remote && (first || changed || level.getGameTime()%40==0) ? mesh : List.of()));
            }
        }
        List<AABB> boxes = List.of();
    }

    ExitTerrain(BuiltinWorld world) { this.world=world; }

    void drop(BuiltinBody b) {
        if (slices.isEmpty()) return;
        var old=slices.remove(b);
        if (old==null) return;
        old.stop(b);
        if (old.frame!=0) world.solver.remove(old.frame);
        if (old.terrain!=0) world.solver.remove(old.terrain);
        if (b.index!=0 && b.half==null) world.solver.cut(b.index,null);
    }

    void update() {
        var gates=Doors.crossings(world.level);
        if (gates==null) {
            if (!slices.isEmpty()) for (var b:List.copyOf(slices.keySet())) drop(b);
            return;
        }
        for (var b:world.all()) {
            if (b.index==0 || b.still() || b.half!=null) { drop(b); continue; }
            Door nearest=null;
            double distance=Double.POSITIVE_INFINITY;
            for (var in:gates.list()) {
                if (!gates.interdimensional(in.id())) continue;
                double d=in.front(b.center());
                if (d<0 && b.arrivalDoor!=in.id() || d>=distance || !Halves.near(b,in,2)) continue;
                nearest=in;
                distance=d;
            }
            if (nearest==null || nearest.id()!=b.arrivalDoor || distance>b.radius+.25) b.arrivalDoor=0;
            var exit=nearest==null ? null : gates.exit(nearest.id());
            if (exit==null) { drop(b); continue; }
            var out=exit.door();
            var target=exit.level();
            var anchor=BlockPos.containing(out.at());
            if (!target.isInWorldBounds(anchor) || !target.getWorldBorder().isWithinBounds(anchor)) {
                drop(b);
                continue;
            }
            target.getChunkSource().addRegionTicket(TicketType.PORTAL,new ChunkPos(anchor),3,anchor);
            if (!Halves.near(b,nearest,.15)) { drop(b); continue; }
            var way=new Way(nearest,out);
            Vec3 c=way.rigid(b.center());
            double radius=b.radius+.2, travel=Math.min(32,.10*b.velocity().length());
            var area=new AABB(c,c).inflate(radius).expandTowards(way.rotate(b.velocity()).scale(.10));
            var bounds=out.bounds(-2*radius-travel,.25);
            if (!bounds.intersects(area)) { drop(b); continue; }
            var scan=bounds.intersect(area);
            if (scan.getXsize()<=0 || scan.getYsize()<=0 || scan.getZsize()<=0) { drop(b); continue; }
            var boxes=new ArrayList<AABB>();
            boolean blocked=scan.getXsize()*scan.getYsize()*scan.getZsize()>32768
                    || !target.isPositionEntityTicking(anchor);
            if (!blocked) {
                outer: for (var shape:target.getBlockCollisions(null,scan)) {
                    for (var box:shape.toAabbs()) {
                        if (boxes.size()>=MAX_BOXES) { blocked=true; break outer; }
                        boxes.add(box);
                    }
                }
            }
            updateSlice(b,nearest,out,boxes,blocked);
            slices.get(b).show(b,target,way);
            if (!blocked && !b.sleeping && b.gravityScale!=0 && Math.abs(way.turn.x())+Math.abs(way.turn.z())>1e-7)
                world.halves.weigh(b,nearest,0,way);
        }
    }

    private void updateSlice(BuiltinBody b,Door in,Door out,List<AABB> boxes,boolean blocked) {
        Slice old=slices.get(b);
        if (old!=null && (old.in!=in || old.out!=out)) { drop(b); old=null; }
        var solver=world.solver;
        if (old==null) {
            old=new Slice();
            old.in=in;
            old.out=out;
            Cut opening=Halves.opening(in,out,false);
            old.frame=solver.frame(b.index,opening);
            solver.cut(b.index,opening);
            slices.put(b,old);
        }
        if (old.blocked==blocked && (blocked || boxes.equals(old.boxes))) return;
        if (old.blocked && !blocked) solver.wake(b.index);
        if (old.terrain!=0) solver.remove(old.terrain);
        old.terrain=0;
        old.boxes=boxes;
        old.blocked=blocked;
        if (boxes.isEmpty() && !blocked) return;
        Shape shape=Shape.compound();
        var at=in.at();
        if (blocked) {
            // Fail closed on excessive geometry, without loading or editing world blocks.
            var rot=Forms.turn(new Colliders.Pose(Vec3.ZERO,in.turn()));
            shape.add(0,0,0,in.width()*.5,in.height()*.5,.05,rot,1);
        } else {
            var back=new Way(out,in);
            var rot=Forms.turn(new Colliders.Pose(Vec3.ZERO,back.turn));
            for (var box:boxes) {
                var v=back.rigid(box.getCenter()).subtract(at);
                shape.add(v.x,v.y,v.z,box.getXsize()*.5,box.getYsize()*.5,box.getZsize()*.5,rot,1);
            }
        }
        var reverse=blocked ? null : new Cut(Halves.array(at),Halves.array(in.normal().scale(-1)),
                Halves.array(in.side()),Halves.array(in.up()),in.width(),in.height(),in.shape(),true);
        old.terrain=solver.exitTerrain(b.index,shape.seal(),at.x,at.y,at.z,reverse);
    }
}
