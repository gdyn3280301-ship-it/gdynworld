package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Subscription;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.physics.seat.DriveSync;
import com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;

/** Client-only input ring. Never feeds a predicted position back to the server. */
public final class DriveReplay {
    private static final Seats.Input[] HISTORY=new Seats.Input[32];
    private static final Map<Integer,Seats.Model> MODELS=new HashMap<>();
    private static int seat=-1, sequence, lastSequence;
    private static DriveSync.Ack ack;
    private static Vec3 acceleration=Vec3.ZERO, angular=Vec3.ZERO;
    private static double weight;

    public static Subscription bind(int id,Seats.Model model) {
        if (MODELS.putIfAbsent(id,java.util.Objects.requireNonNull(model))!=null)
            throw new IllegalStateException("Drive predictor already registered");
        return ()->MODELS.remove(id,model);
    }

    static void clear() {
        seat=-1;
        sequence=lastSequence=0;
        reset();
        MODELS.clear();
    }

    private static void reset() {
        ack=null;
        weight=0;
        acceleration=angular=Vec3.ZERO;
        java.util.Arrays.fill(HISTORY,null);
    }

    static void capture(Minecraft mc) {
        if (mc.isPaused()) return;
        var p=mc.player;
        int id=p!=null && p.getVehicle() instanceof SeatEntity s ? s.getId() : -1;
        if (id!=seat) { reset(); seat=id; sequence=lastSequence=0; }
        if (id<0 || !GdynClientConfig.predictRide() || mc.hasSingleplayerServer()) {
            if (ack!=null) reset();
            return;
        }
        HISTORY[++sequence&31]=new Seats.Input(p.input.forwardImpulse,p.input.leftImpulse,p.input.jumping);
        PacketDistributor.sendToServer(new DriveSync.Marker(id,sequence));
    }

    public static void receive(DriveSync.Ack next) {
        if (next.seat()!=seat || next.sequence()>sequence || next.sequence()<=lastSequence ||
                ack!=null && next.sequence()<=ack.sequence()) return;
        if (ack!=null && next.body()==ack.body()) {
            int ticks=next.tick()-ack.tick();
            if (ticks>0 && ticks<=3) {
                Vec3 dv=next.velocity().subtract(ack.velocity()).scale(1.0/ticks);
                Vec3 dw=next.spin().subtract(ack.spin()).scale(1.0/ticks);
                if (dv.lengthSqr()<=2.25 && dw.lengthSqr()<=.25) {
                    acceleration=dv;
                    angular=dw;
                } else { acceleration=angular=Vec3.ZERO; weight=0; }
            } else resetMotion();
        }
        lastSequence=next.sequence();
        ack=next;
    }

    private static void resetMotion() { acceleration=angular=Vec3.ZERO; weight=0; }

    static void forget(int body) {
        MODELS.remove(body);
        if (ack!=null && ack.body()==body) reset();
    }

    static int pending() { return ack==null ? 0 : sequence-ack.sequence(); }

    private static double ratio(double current,double previous) {
        return Math.abs(previous)<.05 ? 0 : Math.clamp(current/previous,-1,1);
    }

    private static Seats.Motion estimate(Seats.Motion s,Seats.Input in) {
        Vec3 velocity=s.velocity().add(acceleration.scale(ratio(in.forward(),ack.input().forward())));
        Vec3 spin=s.spin().add(angular.scale(ratio(in.left(),ack.input().left())));
        var q=new org.joml.Quaterniond(s.pose().rotation()).integrate(.05,spin.x,spin.y,spin.z).normalize();
        return new Seats.Motion(new Colliders.Pose(s.pose().position().add(velocity.scale(.05)),q),velocity,spin);
    }

    static Colliders.Pose replay(int id,Colliders.Pose baseline) {
        int count=pending();
        if (ack==null || ack.body()!=id || count<=0 || count>8 || !GdynClientConfig.predictRide()) return baseline;
        var state=new Seats.Motion(ack.pose(),ack.velocity(),ack.spin());
        var model=MODELS.get(id);
        try {
            for (int i=1;i<=count;i++) {
                var input=HISTORY[(ack.sequence()+i)&31];
                if (input==null) return baseline;
                state=model==null ? estimate(state,input) : model.step(state,input,.05);
                if (state==null || !Double.isFinite(state.pose().position().lengthSqr()) || !state.pose().rotation().isFinite()
                        || Math.abs(state.pose().rotation().lengthSquared()-1)>.001)
                    return baseline;
            }
        } catch (RuntimeException e) {
            MODELS.remove(id);
            com.mojang.logging.LogUtils.getLogger().warn("Disabled drive predictor for {}",id,e);
            return baseline;
        }
        double distance=state.pose().position().distanceTo(baseline.position());
        if (distance>4 || Math.abs(state.pose().rotation().dot(baseline.rotation()))<.92) {
            resetMotion();
            return baseline;
        }
        weight=Math.min(.85,weight+.15);
        return baseline.interpolate(state.pose(),Math.min(weight,.65/Math.max(.001,distance)));
    }
}
