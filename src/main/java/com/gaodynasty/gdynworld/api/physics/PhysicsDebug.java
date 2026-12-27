package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.Subscription;
import com.gaodynasty.gdynworld.api.script.VanillaEvents;
import com.gaodynasty.gdynworld.internal.physics.backend.DebugLines;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** Opt-in server-thread inspector. The caller decides which players may inspect a body. */
public final class PhysicsDebug {
    private PhysicsDebug() {}

    /** Draw within 96 blocks. Stops on close, detach, disconnect, dimension change or body removal.
     * Force and impulse lengths are logarithmic (N and N s). Velocity shows 0.1 seconds, capped at 4 blocks. */
    public static Subscription watch(ScriptBase owner, ServerPlayer viewer, RigidBody body) {
        if (viewer.level()!=body.level() || !body.level().getServer().isSameThread() || !body.active())
            throw new IllegalArgumentException("Expected an active body in the viewer's level on the server thread");
        return owner.own(new Watch(owner,viewer,body));
    }

    private static final class Watch implements Subscription {
        final ScriptBase owner;
        final ServerPlayer viewer;
        final RigidBody body;
        final Subscription contacts, ticks;
        final List<DebugLines.Line> lines = new ArrayList<>();
        boolean closed;

        Watch(ScriptBase owner, ServerPlayer viewer, RigidBody body) {
            this.owner=owner;
            this.viewer=viewer;
            this.body=body;
            contacts=Bodies.CONTACT.on(this::contact);
            try {
                ticks=VanillaEvents.on(ServerTickEvent.Post.class,e -> tick());
            } catch (RuntimeException error) {
                contacts.close();
                throw error;
            }
        }

        void line(Vec3 a, Vec3 b, int color) {
            if (lines.size()>=DebugLines.LIMIT || a.distanceToSqr(b)<1e-10) return;
            var pose=body.pose();
            lines.add(new DebugLines.Line(pose.local(a),pose.local(b),color));
        }

        void contact(Bodies.Contact c) {
            if (closed || lines.size()>=32 || c.phase()==Bodies.Phase.END || c.body()!=body && c.other()!=body) return;
            double length=.15+.15*Math.log1p(c.impulse());
            line(c.point(),c.point().add(c.normal().scale(c.body()==body ? -length : length)),0xff6338);
        }

        void tick() {
            if (closed) return;
            if (!body.active() || viewer.isRemoved() || viewer.hasDisconnected() || viewer.level()!=body.level()) {
                close();
                return;
            }
            if ((body.level().getGameTime()&1)!=0) return;
            Vec3 c=body.center();
            if (viewer.position().distanceToSqr(c)>96*96) {
                lines.clear();
                return;
            }
            for (var axis : List.of(new Vec3(.18,0,0),new Vec3(0,.18,0),new Vec3(0,0,.18)))
                line(c.subtract(axis),c.add(axis),0xffff44);
            var v=body.velocity();
            line(c,c.add(v.scale(Math.min(.1,4/Math.max(.01,v.length())))),0x55ff88);
            for (var j : Joints.of(body)) {
                if (lines.size()>=64) break;
                var at=j.first()==body ? j.at() : j.atSecond();
                line(c,at,0xd477ff);
                var axis=j.axis().scale(.25);
                line(at.subtract(axis),at.add(axis),0xd477ff);
            }
            for (var load : body.loads()) {
                if (lines.size()>=DebugLines.LIMIT) break;
                var f=load.force();
                line(load.at(),load.at().add(f.normalize().scale(.15*Math.log1p(f.length()))),0x37beff);
            }
            PacketDistributor.sendToPlayer(viewer,new DebugLines(body.level().dimension().location(),body.syncId(),List.copyOf(lines)));
            lines.clear();
        }

        @Override public void close() {
            if (closed) return;
            closed=true;
            contacts.close();
            ticks.close();
            owner.disown(this);
            lines.clear();
        }
    }
}
