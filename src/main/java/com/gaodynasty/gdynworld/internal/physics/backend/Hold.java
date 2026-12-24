package com.gaodynasty.gdynworld.internal.physics.backend;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/** 零件和它装在上面的那一块之间的一处连接：螺栓、焊点、合页。{@code left} 是还剩多结实，挨打、猛撞会变弱。 */
public final class Hold {
    public final String part, on;
    public final Vec3 at;
    public final double strength;
    public volatile double left;
    /** 这个零件刚装好时几处加起来多结实。 */
    double total;

    public Hold(String part, String on, Vec3 at, double strength) {
        this.part = part;
        this.on = on;
        this.at = at;
        this.strength = left = strength;
    }

    /** 没有碰撞盒、但是有重量会被甩掉的零件：车轮。 */
    public record Tack(Vec3 center, double mass) {}

    public CompoundTag save() {
        var t = new CompoundTag();
        t.putString("part", part);
        t.putString("on", on);
        t.putDouble("x", at.x);
        t.putDouble("y", at.y);
        t.putDouble("z", at.z);
        t.putDouble("strength", strength);
        t.putDouble("left", left);
        t.putDouble("total", total);
        return t;
    }

    public static Hold load(CompoundTag t) {
        var h = new Hold(t.getString("part"), t.getString("on"), new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z")), t.getDouble("strength"));
        h.left = t.getDouble("left");
        h.total = t.getDouble("total");
        return h;
    }
}
