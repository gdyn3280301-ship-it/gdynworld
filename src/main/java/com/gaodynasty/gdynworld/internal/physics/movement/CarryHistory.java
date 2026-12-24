package com.gaodynasty.gdynworld.internal.physics.movement;

import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayDeque;

/** Client receipts can only retire offsets measured by the server, never add movement credit. */
public final class CarryHistory {
    public interface Listener { void gdynworld$shiftBaseline(Vec3 delta); boolean gdynworld$waiting(); }
    // Rebase the displacement relative to the last server contact, including any slide
    // that the server actually allowed. A translation alone loses the player's walking
    // direction as the platform turns between sending a move and receiving it.
    private record Shift(long revision,long tick,Vec3 start,Vec3 delta,Pose rotation,boolean riding) {
        Vec3 apply(Vec3 pos) {
            if(rotation==null) return pos.add(delta);
            return start.add(delta).add(rotation.rotate(pos.subtract(start)));
        }
    }
    final Platform platform;
    private final ArrayDeque<Shift> pending=new ArrayDeque<>();

    private CarryHistory(Platform p){platform=p;}
    static void record(Platform p,ServerPlayer player,long revision,Vec3 start,boolean riding) {
        Vec3 displacement=player.position().subtract(start);
        ((Listener)player.connection).gdynworld$shiftBaseline(displacement);
        if(!p.viewers.contains(player)) return;
        var history=p.world.history;
        var h=history.get(player);
        if(h==null || h.platform!=p) history.put(player,h=new CarryHistory(p));
        if(h.pending.size()>=10) h.pending.removeFirst();
        Pose rotation=null;
        if(riding) {
            var turn=p.pose.rotation().mul(p.previous.rotation().conjugate());
            if(Math.abs(turn.w)<1-1e-14) rotation=new Pose(Vec3.ZERO,turn);
        }
        h.pending.addLast(new Shift(revision,player.level().getGameTime(),start,displacement,rotation,riding));
    }
    static void acknowledge(ServerPlayer player,long id,long revision) {
        var world=Platforms.WORLDS.get(player.level());
        if(world==null) return;
        var h=world.history.get(player);
        if(h==null || h.platform.id!=id || revision>h.platform.revision) return;
        while(!h.pending.isEmpty() && h.pending.getFirst().revision<=revision) h.pending.removeFirst();
        if(h.pending.isEmpty()) world.history.remove(player);
    }
    public static ServerboundMovePlayerPacket rebase(ServerPlayer player,ServerboundMovePlayerPacket packet) {
        var world=Platforms.WORLDS.get(player.level());
        if(world==null || !packet.hasPosition() || !player.serverLevel().getServer().isSameThread() || player.isPassenger() || player.isSpectator()) return packet;
        Vec3 aboard=Riding.place(player,packet);
        if(aboard!=null) return with(packet,aboard);
        var h=world.history.get(player);
        if(h==null) return packet;
        // An underside push also needs its packet baseline until the client receives
        // that revision. Only accept it while still touching that same ceiling.
        var box=player.getBoundingBox();
        if(player.level().getGameTime()-h.pending.getFirst().tick>10 || !h.platform.bounds.inflate(.01).intersects(box)
                || !(h.pending.getLast().riding ? Movement.supported(h.platform,box)
                                                : Movement.underCeiling(h.platform,box))) {
            world.history.remove(player);
            return packet;
        }
        Vec3 pos=new Vec3(packet.getX(0),packet.getY(0),packet.getZ(0));
        double turn=0;
        for(var shift:h.pending) {
            pos=shift.apply(pos);
            if(shift.rotation!=null) turn+=shift.rotation.rotation().angle();
        }
        if(!(pos.distanceToSqr(player.position())<4)) return packet;
        // At a crest the previous support point can be on the flat section while
        // the new one is already on a slope. Re-evaluate the upright feet in this pose.
        if(turn>0 && packet.isOnGround() && Movement.supported(h.platform,player.getBoundingBox())) {
            var offset=pos.subtract(player.position());
            pos=player.position().add(Movement.settle(h.platform.solids(player.getBoundingBox().inflate(1)),player.getBoundingBox(),offset,turn));
        }
        return with(packet,pos);
    }
    private static ServerboundMovePlayerPacket with(ServerboundMovePlayerPacket packet,Vec3 pos) {
        return packet.hasRotation()
                ? new ServerboundMovePlayerPacket.PosRot(pos.x,pos.y,pos.z,packet.getYRot(0),packet.getXRot(0),packet.isOnGround())
                : new ServerboundMovePlayerPacket.Pos(pos.x,pos.y,pos.z,packet.isOnGround());
    }
}
