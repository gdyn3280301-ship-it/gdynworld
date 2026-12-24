package com.gaodynasty.gdynworld.internal.testing;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** 拍照时叠加的线：速度箭头（黄）、连接两头（绿）。碰撞箱用原版 F3+B 那一套。 */
public final class Overlay {
    public record Line(Vec3 from, Vec3 to, int color) {}

    private static final int VELOCITY = 0xFFFFE040, JOINT = 0xFF40FF60;

    private Overlay() {}

    public static List<Line> of(ServerLevel level, Vec3 around, double radius) {
        var out = new ArrayList<Line>();
        Set<Joints.Joint> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (RigidBody b : Bodies.near(level, around, radius)) {
            Vec3 c = b.center(), v = b.velocity().scale(0.15);
            if (v.length() > 0.05) arrow(out, c, c.add(v));
            for (Joints.Joint j : Backends.of(level).joints(b)) {
                if (!seen.add(j) || j.second() == null) continue;
                out.add(new Line(j.first().center(), j.second().center(), JOINT));
            }
        }
        return out;
    }

    private static void arrow(List<Line> out, Vec3 a, Vec3 b) {
        out.add(new Line(a, b, VELOCITY));
        Vec3 d = b.subtract(a).normalize(), side = d.cross(Math.abs(d.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize().scale(0.12);
        Vec3 neck = b.subtract(d.scale(0.25));
        out.add(new Line(b, neck.add(side), VELOCITY));
        out.add(new Line(b, neck.subtract(side), VELOCITY));
    }
}
