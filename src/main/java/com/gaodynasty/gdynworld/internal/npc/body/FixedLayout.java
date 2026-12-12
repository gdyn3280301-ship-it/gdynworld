package com.gaodynasty.gdynworld.internal.npc.body;

import com.gaodynasty.gdynworld.api.script.BodyLayout;
import com.gaodynasty.gdynworld.api.script.BodyTrail;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/** 固定部位（{@code NpcBody.fixed}）：相对本体脚下偏移（x 右、y 上、z 前），跟着身体朝向转。 */
public final class FixedLayout implements BodyLayout {
    private final List<Segment> segments;
    private final double[] ox, oy, oz;

    public FixedLayout(CompoundTag t) {
        ListTag parts = t.getList("parts", Tag.TAG_COMPOUND);
        int n = Math.min(64, parts.size());
        List<Segment> list = new ArrayList<>(n);
        ox = new double[n];
        oy = new double[n];
        oz = new double[n];
        for (int i = 0; i < n; i++) {
            CompoundTag p = parts.getCompound(i);
            list.add(new Segment(p.getString("name"), p.getFloat("w"), p.getFloat("h"), p.contains("damage") ? p.getFloat("damage") : 1F));
            ox[i] = p.getDouble("x");
            oy[i] = p.getDouble("y");
            oz[i] = p.getDouble("z");
        }
        segments = List.copyOf(list);
    }

    @Override
    public List<Segment> segments() {
        return segments;
    }

    @Override
    public double trailLength() {
        return 1;
    }

    @Override
    public void place(GdynNpc npc, BodyTrail trail, Pose[] out) {
        float yaw = npc.yBodyRot;
        double sin = Mth.sin(yaw * Mth.DEG_TO_RAD), cos = Mth.cos(yaw * Mth.DEG_TO_RAD);
        for (int i = 0; i < out.length; i++) {
            // 前方 = (-sin, cos)，右方 = (-cos, -sin)（原版朝向）
            double x = npc.getX() - cos * ox[i] - sin * oz[i];
            double z = npc.getZ() - sin * ox[i] + cos * oz[i];
            out[i].set(x, npc.getY() + oy[i], z, yaw, 0);
        }
    }
}
