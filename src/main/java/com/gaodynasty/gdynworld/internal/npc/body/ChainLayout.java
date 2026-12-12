package com.gaodynasty.gdynworld.internal.npc.body;

import com.gaodynasty.gdynworld.api.script.BodyLayout;
import com.gaodynasty.gdynworld.api.script.BodyTrail;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** 链（{@code NpcBody.chain}）：每节按弧长沿本体走过的路排开，朝向前一节。 */
public final class ChainLayout implements BodyLayout {
    private final List<Segment> segments;
    private final double spacing, gap;

    public ChainLayout(CompoundTag t) {
        int count = Math.max(1, Math.min(64, t.contains("count") ? t.getInt("count") : 4));
        spacing = t.contains("spacing") ? t.getDouble("spacing") : 1.0;
        gap = t.contains("gap") ? t.getDouble("gap") : spacing;
        float w = t.contains("width") ? t.getFloat("width") : 0.8F, h = t.contains("height") ? t.getFloat("height") : 0.8F;
        float taper = t.contains("taper") ? t.getFloat("taper") : 1F;
        float all = t.contains("damageAll") ? t.getFloat("damageAll") : 1F;
        CompoundTag dmg = t.getCompound("damage");
        List<Segment> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            float s = count == 1 ? 1F : Mth.lerp(i / (float) (count - 1), 1F, taper);
            String key = Integer.toString(i);
            list.add(new Segment("segment_" + i, w * s, h * s, dmg.contains(key) ? dmg.getFloat(key) : all));
        }
        segments = List.copyOf(list);
    }

    @Override
    public List<Segment> segments() {
        return segments;
    }

    @Override
    public double trailLength() {
        return gap + spacing * segments.size() + 2;
    }

    @Override
    public void place(GdynNpc npc, BodyTrail trail, Pose[] out) {
        Vec3 prev = npc.position();
        for (int i = 0; i < out.length; i++) {
            Vec3 p = trail.at(gap + spacing * i);
            double dx = prev.x - p.x, dy = prev.y - p.y, dz = prev.z - p.z;
            float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90F;
            float pitch = (float) -(Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * Mth.RAD_TO_DEG);
            out[i].set(p.x, p.y, p.z, dx * dx + dz * dz < 1e-6 ? npc.yBodyRot : yaw, pitch);
            prev = p;
        }
    }
}
