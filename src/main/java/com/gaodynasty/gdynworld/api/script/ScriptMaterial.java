package com.gaodynasty.gdynworld.api.script;

import net.minecraft.nbt.CompoundTag;

/** Immutable per-mount overrides. RGB values are 0xRRGGBB. Durations are in seconds. */
public record ScriptMaterial(int tint, int color, double strength, double rainbowSeconds,
                             double pulseSeconds, double minimum) {
    public ScriptMaterial {
        if (tint<0 || tint>0xffffff || color< -1 || color>0xffffff
                || strength!=-1 && !(strength>=0 && strength<=64)
                || !period(rainbowSeconds) || !period(pulseSeconds) || !(minimum>=0 && minimum<=1))
            throw new IllegalArgumentException("Invalid GLB material parameters");
    }

    private static boolean period(double value) {
        return value==0 || value>=0.25 && value<=3600;
    }

    public static final class Builder {
        private int tint=0xffffff, color=-1;
        private double strength=-1, rainbow, pulse, minimum;

        /** Multiply only the non-emissive base color. */
        public Builder tint(int rgb) { tint=rgb; return this; }
        /** Set emission color, retaining the embedded emission mask. */
        public Builder color(int rgb) { color=rgb; rainbow=0; return this; }
        public Builder emissive(double value) { strength=value; return this; }
        public Builder rainbow(double seconds) { rainbow=seconds; return this; }
        public Builder pulse(double seconds,double floor) { pulse=seconds; minimum=floor; return this; }
        public ScriptMaterial build() { return new ScriptMaterial(tint,color,strength,rainbow,pulse,minimum); }
    }

    CompoundTag save() {
        var tag=new CompoundTag();
        tag.putInt("tint",tint);
        tag.putInt("color",color);
        tag.putDouble("strength",strength);
        tag.putDouble("rainbow",rainbowSeconds);
        tag.putDouble("pulse",pulseSeconds);
        tag.putDouble("minimum",minimum);
        return tag;
    }

    static ScriptMaterial load(CompoundTag tag) {
        return new ScriptMaterial(tag.getInt("tint"),tag.getInt("color"),tag.getDouble("strength"),
                tag.getDouble("rainbow"),tag.getDouble("pulse"),tag.getDouble("minimum"));
    }
}
