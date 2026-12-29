package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.client.fx.Clip;
import com.gaodynasty.gdynworld.internal.client.portal.ClientDoors;
import com.gaodynasty.gdynworld.internal.portal.Door;
import com.gaodynasty.gdynworld.internal.portal.Way;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.List;
import java.util.Map;

/** 一半在传送门那边的刚体：两处各画一次，都在自己那边的门面切开，拼起来正好一个。 */
final class ClientHalves {
    /** 画在哪，门面后面的切掉。 */
    record View(Colliders.Pose pose, Door door) {
        void clip(Vec3 cam, Matrix4f view, Matrix4f projection) {
            Vec3 n = door.normal();
            Clip.on(new Vector4f((float) n.x, (float) n.y, (float) n.z, (float) door.front(cam)), view, projection);
        }
    }

    private ClientHalves() {}

    /** 射线、放方块用：这个物体有没有一半在门那边。 */
    static com.gaodynasty.gdynworld.internal.portal.@Nullable Fold fold(ClientBodies.Entry e, float frame) {
        List<Door> doors = e.still ? List.of() : frame < 0 ? ClientDoors.all() : ClientDoors.shown();
        if (doors.isEmpty()) return null;
        var v = of(e, frame < 0 ? e.now : e.shown(frame), doors);
        if (v == null || ClientSlices.localDoor(e.id)!=0) return null;
        Door out = v.getLast().door;
        return new com.gaodynasty.gdynworld.internal.portal.Fold(ClientDoors.exit(doors, out), out);
    }

    /** 分两处画同一样东西：门面后面的切掉。没有骑在门上就照常画一次。 */
    static void each(ClientBodies.Entry e, Vec3 cam, float partial, Runnable draw, Runnable flush) {
        List<Door> doors = e == null || e.still || e.as != null ? List.of() : ClientDoors.shown();
        var views = doors.isEmpty() ? null : of(e, e.shown(partial), doors);
        if (views == null) {
            draw.run();
            return;
        }
        flush.run();
        for (var v : views) {
            v.clip(cam, com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrix(), com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix());
            try {
                ClientBodies.as(e, v, draw);
                flush.run();
            } finally {
                Clip.off();
            }
        }
    }

    /** 这一帧要分两处画的。 */
    static Map<ClientBodies.Entry, List<View>> all(float partial) {
        List<Door> doors = ClientDoors.shown();
        if (doors.isEmpty() || ClientBodies.BODIES.isEmpty()) return Map.of();
        Map<ClientBodies.Entry, List<View>> out = null;
        for (var e : ClientBodies.BODIES.values()) {
            var v = e.still ? null : of(e, e.shown(partial), doors);
            if (v != null) (out == null ? out = new java.util.IdentityHashMap<>() : out).put(e, v);
        }
        return out == null ? Map.of() : out;
    }

    private static @Nullable List<View> of(ClientBodies.Entry e, Colliders.Pose pose, List<Door> doors) {
        int local=ClientSlices.localDoor(e.id);
        if (local!=0) for (Door d:doors) if (d.id()==local) return List.of(new View(pose,d));
        Vec3 c = pose.world(e.low.add(e.high).scale(0.5)), h = e.high.subtract(e.low).scale(0.5);
        for (Door d : doors) {
            Door out = d.to() == 0 ? null : ClientDoors.exit(doors, d);
            if (out == null) continue;
            boolean came = e.back == d.id();   // 刚从这扇门里出来，画面上还没走完
            double front = d.front(c);
            Vec3 n = d.normal();
            double reach = Math.abs(pose.rotate(new Vec3(h.x, 0, 0)).dot(n)) + Math.abs(pose.rotate(new Vec3(0, h.y, 0)).dot(n)) + Math.abs(pose.rotate(new Vec3(0, 0, h.z)).dot(n));
            if (front >= reach) {
                if (came) e.back = 0;
                continue;
            }
            if (!came && (front < -0.05 || !d.within(c, e.radius))) continue;
            var there = new View(new Way(d, out).rigid(pose), out);
            return front <= -reach ? List.of(there) : List.of(new View(pose, d), there);
        }
        return null;
    }
}
