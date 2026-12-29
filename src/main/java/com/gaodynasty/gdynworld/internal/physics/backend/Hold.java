package com.gaodynasty.gdynworld.internal.physics.backend;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/** 零件和它装在上面的那一块之间的一处连接：螺栓、焊点、合页。{@code left} 是还剩多结实，挨打、猛撞会变弱。 */
public final class Hold {
    public final String part, on;
    public final Vec3 at;
    public final double strength;
    public volatile double left;
    public final double endurance;
    public final int cycles;
    private double peak, trough, last;
    private boolean rising;

    /** Charge one load excursion at its peak, never a steady preload. */
    public void cycle(double load) {
        if (cycles == 0 || !Double.isFinite(load)) return;
        if (load > last) {
            if (!rising) { trough = last; rising = true; }
            peak = Math.max(peak,load);
        } else if (load < last && rising && peak-load >= .015) {
            rising = false;
            double amplitude = Math.min(1,peak-trough);
            if (amplitude > endurance) {
                double normalized = (amplitude-endurance)/(1-endurance);
                left = Math.max(0,left-strength*normalized*normalized*normalized/cycles);
            }
            peak = 0;
        }
        last = load;
    }

    public Hold relocated(String name,Vec3 position) {
        Hold copy = new Hold(name,on,position,strength,endurance,cycles);
        copy.left=left;
        copy.total=total;
        return copy;
    }
    /** 这个零件刚装好时几处加起来多结实。 */
    double total;

    public Hold(String part, String on, Vec3 at, double strength) {
        this(part,on,at,strength,0,0);
    }

    public Hold(String part,String on,Vec3 at,double strength,double endurance,int cycles) {
        if (!(endurance>=0 && endurance<1) || cycles<0) throw new IllegalArgumentException("Invalid fatigue curve");
        this.endurance = endurance;
        this.cycles = cycles;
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
        if (cycles>0) {
            t.putDouble("endurance",endurance);
            t.putInt("cycles",cycles);
        }
        return t;
    }

    public static Hold load(CompoundTag t) {
        var h = new Hold(t.getString("part"), t.getString("on"), new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z")), t.getDouble("strength"),t.getDouble("endurance"),t.getInt("cycles"));
        h.left = t.getDouble("left");
        h.total = t.getDouble("total");
        return h;
    }
}
