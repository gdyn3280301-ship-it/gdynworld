package com.gaodynasty.gdynworld.api.script;

import java.util.Map;
import java.util.HashMap;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** 不可变附加模型。偏移用模型像素（16 = 一格），旋转为角度，几何体原点对齐骨骼枢轴。 */
public record ScriptModel(String id, String geometry, String texture, Bone bone,
                          Vec3 offset, Vec3 rotation, double scale, String animation, double speed, Map<String,ScriptMaterial> materials,
                          Map<Motion,Action> motions, double transition) {
    /** First matching configured motion wins, in declaration order. */
    public enum Motion { FALL_FLYING, SWIMMING, CROUCHING, AIRBORNE, SPRINTING, WALKING }
    public record Action(String clip,double rate) {
        public Action {
            if (clip.isBlank() || clip.length()>128 || !(rate>=0 && rate<=8))
                throw new IllegalArgumentException("Invalid GLB action");
        }
    }
    /** HAND uses the physical left/right vanilla grip, including the slim-arm correction. */
    public enum Bone { HEAD, BODY, LEFT_ARM, RIGHT_ARM, LEFT_LEG, RIGHT_LEG, LEFT_HAND, RIGHT_HAND }

    public ScriptModel {
        if (animation.length()>128 || !Double.isFinite(speed) || speed<0 || speed>8)
            throw new IllegalArgumentException("Invalid animation");
        motions=Map.copyOf(motions);
        if (!(transition>=0 && transition<=5)) throw new IllegalArgumentException("Invalid GLB fade duration");
        materials=Map.copyOf(materials);
        if (materials.size()>16 || materials.keySet().stream().anyMatch(k->k.isBlank() || k.length()>128))
            throw new IllegalArgumentException("Invalid GLB material names");
        check(id);
        check(geometry);
        if (!texture.isEmpty()) check(texture);
        java.util.Objects.requireNonNull(bone);
        if (!(scale > 0 && scale <= 64) || !Double.isFinite(offset.lengthSqr())
                || !Double.isFinite(rotation.lengthSqr()) || offset.lengthSqr() > 4096 * 4096)
            throw new IllegalArgumentException(id);
    }

    private static void check(String name) {
        if (name.length() > 160 || !name.contains(":") || ResourceLocation.tryParse(name) == null)
            throw new IllegalArgumentException(name);
    }

    public static ScriptModel define(String id) {
        return new ScriptModel(id, id, "", Bone.BODY, Vec3.ZERO, Vec3.ZERO, 1,"",1,Map.of(),Map.of(),0.2);
    }

    public ScriptModel geometry(String path) { return new ScriptModel(id, path, texture, bone, offset, rotation, scale,animation,speed,materials,motions,transition); }
    /** Binary glTF 2.0 mesh. One exported unit is one block. */
    public ScriptModel glb(String path) { return geometry(path.endsWith(".glb") ? path : path + ".glb"); }
    public ScriptModel texture(String path) { return new ScriptModel(id, geometry, path, bone, offset, rotation, scale,animation,speed,materials,motions,transition); }
    public ScriptModel attach(Bone part) { return new ScriptModel(id, geometry, texture, part, offset, rotation, scale,animation,speed,materials,motions,transition); }
    public ScriptModel offset(double x, double y, double z) { return new ScriptModel(id, geometry, texture, bone, new Vec3(x,y,z), rotation, scale,animation,speed,materials,motions,transition); }
    public ScriptModel rotate(double x, double y, double z) { return new ScriptModel(id, geometry, texture, bone, offset, new Vec3(x,y,z), scale,animation,speed,materials,motions,transition); }
    public ScriptModel scale(double value) { return new ScriptModel(id, geometry, texture, bone, offset, rotation, value,animation,speed,materials,motions,transition); }

    /** Loop a named GLB clip. Empty selects the first clip, speed zero selects the bind pose. */
    public ScriptModel animation(String clip) { return animation(clip,1); }
    public ScriptModel animation(String clip,double rate) {
        return new ScriptModel(id,geometry,texture,bone,offset,rotation,scale,clip,rate,materials,motions,transition);
    }

    /** Match the exact glTF material name. Unmatched names leave the model unchanged. */
    public ScriptModel material(String name,Consumer<ScriptMaterial.Builder> configure) {
        var builder=new ScriptMaterial.Builder();
        configure.accept(builder);
        var next=new HashMap<>(materials);
        next.put(name,builder.build());
        return new ScriptModel(id,geometry,texture,bone,offset,rotation,scale,animation,speed,next,motions,transition);
    }

    public ScriptModel when(Motion state,String clip) { return when(state,clip,1); }
    public ScriptModel when(Motion state,String clip,double rate) {
        var next=new HashMap<>(motions);
        next.put(state,new Action(clip,rate));
        return new ScriptModel(id,geometry,texture,bone,offset,rotation,scale,animation,speed,materials,next,transition);
    }

    /** Seconds for a smooth cross-fade, zero for an immediate change. */
    public ScriptModel transition(double seconds) {
        return new ScriptModel(id,geometry,texture,bone,offset,rotation,scale,animation,speed,materials,motions,seconds);
    }

    public CompoundTag save() {
        var t = new CompoundTag();
        t.putString("id", id);
        t.putString("geo", geometry);
        t.putString("tex", texture);
        t.putString("bone", bone.name());
        t.putDouble("x", offset.x);
        t.putDouble("y", offset.y);
        t.putDouble("z", offset.z);
        t.putDouble("rx", rotation.x);
        t.putDouble("ry", rotation.y);
        t.putDouble("rz", rotation.z);
        t.putDouble("scale", scale);
        t.putString("animation",animation);
        t.putDouble("speed",speed);
        if (!materials.isEmpty()) {
            var overrides=new CompoundTag();
            materials.forEach((name,material)->overrides.put(name,material.save()));
            t.put("materials",overrides);
        }
        t.putDouble("fade",transition);
        if (!motions.isEmpty()) {
            var states=new CompoundTag();
            motions.forEach((motion,action)->{
                var entry=new CompoundTag();
                entry.putString("clip",action.clip());
                entry.putDouble("rate",action.rate());
                states.put(motion.name(),entry);
            });
            t.put("motions",states);
        }
        return t;
    }

    public static ScriptModel load(CompoundTag t) {
        var overrides=t.getCompound("materials");
        var map=new HashMap<String,ScriptMaterial>();
        for (String name:overrides.getAllKeys()) map.put(name,ScriptMaterial.load(overrides.getCompound(name)));
        var states=t.getCompound("motions");
        var actions=new HashMap<Motion,Action>();
        for(var state:Motion.values()) if(states.contains(state.name())) {
            var entry=states.getCompound(state.name());
            actions.put(state,new Action(entry.getString("clip"),entry.getDouble("rate")));
        }
        return new ScriptModel(t.getString("id"), t.getString("geo"), t.getString("tex"),
                Bone.valueOf(t.getString("bone")), new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z")),
                new Vec3(t.getDouble("rx"), t.getDouble("ry"), t.getDouble("rz")), t.getDouble("scale"),t.getString("animation"),t.contains("speed")?t.getDouble("speed"):1,map,actions,t.contains("fade")?t.getDouble("fade"):0.2);
    }
}
