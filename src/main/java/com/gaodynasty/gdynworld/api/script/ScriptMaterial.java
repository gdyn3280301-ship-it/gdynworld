package com.gaodynasty.gdynworld.api.script;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import java.util.EnumMap;
import java.util.Map;

/** Immutable per-mount overrides. RGB values are 0xRRGGBB. Durations are in seconds. */
public record ScriptMaterial(int tint, int color, double strength, double rainbowSeconds,
                             double pulseSeconds, double minimum, Map<Channel,String> maps) {
    public enum Channel { ALBEDO, NORMAL, METALLIC_ROUGHNESS, OCCLUSION, EMISSION }

    public ScriptMaterial(int tint,int color,double strength,double rainbowSeconds,double pulseSeconds,double minimum) {
        this(tint,color,strength,rainbowSeconds,pulseSeconds,minimum,Map.of());
    }

    public ScriptMaterial {
        maps=Map.copyOf(maps);
        for(String id:maps.values()) {
            var rl=ResourceLocation.tryParse(id);
            if(id.length()>160 || !id.contains(":") || rl==null || rl.getPath().isEmpty()
                    || rl.getPath().startsWith("/") || rl.getPath().contains("..") || rl.getPath().contains("//"))
                throw new IllegalArgumentException("Invalid GLB material texture ID: "+id);
        }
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
        private final EnumMap<Channel,String> maps=new EnumMap<>(Channel.class);

        /** Resource ID or local:relative/path, resolved only through the asset index. */
        public Builder albedo(String id) { maps.put(Channel.ALBEDO,id); return this; }
        public Builder normal(String id) { maps.put(Channel.NORMAL,id); return this; }
        /** glTF packing: G roughness, B metallic. */
        public Builder metallicRoughness(String id) { maps.put(Channel.METALLIC_ROUGHNESS,id); return this; }
        public Builder occlusion(String id) { maps.put(Channel.OCCLUSION,id); return this; }
        /** Emission mask. Choose emissive(strength) for a material without intrinsic emission. */
        public Builder emissionMap(String id) { maps.put(Channel.EMISSION,id); return this; }

        /** Multiply only the non-emissive base color. */
        public Builder tint(int rgb) { tint=rgb; return this; }
        /** Set emission color, retaining the embedded emission mask. */
        public Builder color(int rgb) { color=rgb; rainbow=0; return this; }
        public Builder emissive(double value) { strength=value; return this; }
        public Builder rainbow(double seconds) { rainbow=seconds; return this; }
        public Builder pulse(double seconds,double floor) { pulse=seconds; minimum=floor; return this; }
        public ScriptMaterial build() { return new ScriptMaterial(tint,color,strength,rainbow,pulse,minimum,maps); }
    }

    CompoundTag save() {
        var tag=new CompoundTag();
        tag.putInt("tint",tint);
        tag.putInt("color",color);
        tag.putDouble("strength",strength);
        tag.putDouble("rainbow",rainbowSeconds);
        tag.putDouble("pulse",pulseSeconds);
        tag.putDouble("minimum",minimum);
        maps.forEach((channel,id)->tag.putString(channel.name(),id));
        return tag;
    }

    static ScriptMaterial load(CompoundTag tag) {
        var maps=new EnumMap<Channel,String>(Channel.class);
        for(var channel:Channel.values()) if(tag.contains(channel.name()))
            maps.put(channel,tag.getString(channel.name()));
        return new ScriptMaterial(tag.getInt("tint"),tag.getInt("color"),tag.getDouble("strength"),
                tag.getDouble("rainbow"),tag.getDouble("pulse"),tag.getDouble("minimum"),maps);
    }
}
