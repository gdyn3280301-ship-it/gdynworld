package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.Subscription;
import com.gaodynasty.gdynworld.api.script.VanillaEvents;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyRay;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Server-thread, opt-in hit history. One snapshot per server tick, up to 40 ticks.
 * No world rewind. Check the client's permitted time window, reach and world occlusion separately.
 * Snapshots share immutable collision lists until the shape changes. Close to release old shapes.
 */
public final class BodyHistory implements Handle {
    public record Hit(int serverTick, Vec3 point, Vec3 normal, double distance, int box, Vec3 localPoint) {}
    private record Frame(int tick, Colliders.Pose pose, List<Colliders.Box> boxes) {}
    private final Frame[] frames;
    private final ScriptBase owner;
    private final BodyBase body;
    private final Subscription listener;
    private boolean closed;

    public static BodyHistory track(ScriptBase owner, RigidBody body, int ticks) {
        if (!(body instanceof BodyBase base) || !body.active() || !body.level().getServer().isSameThread()
                || ticks<1 || ticks>40) throw new IllegalArgumentException("Expected live body and 1..40 ticks");
        return owner.own(new BodyHistory(owner,base,ticks));
    }

    private BodyHistory(ScriptBase owner, BodyBase body, int ticks) {
        this.owner=owner;
        this.body=body;
        frames=new Frame[ticks];
        recordFrame();
        listener=VanillaEvents.on(ServerTickEvent.Post.class,e -> {
            if (!body.active()) close();
            else if (!closed) recordFrame();
        });
    }

    private void recordFrame() {
        int tick=body.level().getServer().getTickCount();
        frames[Math.floorMod(tick,frames.length)]=new Frame(tick,body.pose(),body.boxes());
    }

    /** Absolute server tick and world segment in blocks. Returns null on miss or unavailable tick.
     * The box index refers to the historical shape, not necessarily the current one. */
    public @Nullable Hit ray(int serverTick, Vec3 from, Vec3 to) {
        var server=body.level().getServer();
        if (!server.isSameThread()) throw new IllegalStateException("Server thread required");
        int age=server.getTickCount()-serverTick;
        if (!active() || age<0 || age>=frames.length) return null;
        Frame frame=frames[Math.floorMod(serverTick,frames.length)];
        if (frame==null || frame.tick!=serverTick) return null;
        var delta=to.subtract(from);
        double length=delta.length();
        if (!Double.isFinite(length) || length<1e-8) return null;
        var hit=BodyRay.hit(frame.boxes,frame.pose,from,delta.scale(1/length),length);
        return hit==null ? null : new Hit(serverTick,hit.point(),hit.normal(),hit.distance(),hit.box(),
                frame.pose.local(hit.point()));
    }

    @Override public boolean active() { return !closed && body.active(); }

    @Override public void close() {
        if (closed) return;
        closed=true;
        listener.close();
        owner.disown(this);
        java.util.Arrays.fill(frames,null);
    }
}
