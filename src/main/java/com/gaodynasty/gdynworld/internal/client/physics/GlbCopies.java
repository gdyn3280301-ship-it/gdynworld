package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniondc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 这一帧里长得一样的 GLB 攒到一起，一次画完（{@link WorldDraw#glbInstances}）。会变形、带骨骼、半透明的由那边自己退回一个个画。 */
final class GlbCopies {
    private final Map<ScriptModel, List<WorldDraw.GlbInstance>> groups = new HashMap<>();

    void add(ScriptModel model, Vec3 at, Quaterniondc q) {
        if (Double.isFinite(at.lengthSqr()) && Double.isFinite(q.lengthSquared()) && q.lengthSquared() > 1e-20) {
            groups.computeIfAbsent(model, k -> new ArrayList<>()).add(new WorldDraw.GlbInstance(at, q.x(), q.y(), q.z(), q.w()));
        }
    }

    void draw(WorldDraw draw) {
        groups.forEach(draw::glbInstances);
        groups.clear();
    }
}
