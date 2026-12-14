package com.gaodynasty.gdynworld.api.script;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** 不可变附加模型。偏移用模型像素（16 = 一格），旋转为角度，几何体原点对齐骨骼枢轴。 */
public record ScriptModel(String id, String geometry, String texture, Bone bone,
                          Vec3 offset, Vec3 rotation, double scale) {
    public enum Bone { HEAD, BODY, LEFT_ARM, RIGHT_ARM, LEFT_LEG, RIGHT_LEG }

    public ScriptModel {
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
        return new ScriptModel(id, id, "", Bone.BODY, Vec3.ZERO, Vec3.ZERO, 1);
    }

    public ScriptModel geometry(String path) { return new ScriptModel(id, path, texture, bone, offset, rotation, scale); }
    public ScriptModel texture(String path) { return new ScriptModel(id, geometry, path, bone, offset, rotation, scale); }
    public ScriptModel attach(Bone part) { return new ScriptModel(id, geometry, texture, part, offset, rotation, scale); }
    public ScriptModel offset(double x, double y, double z) { return new ScriptModel(id, geometry, texture, bone, new Vec3(x,y,z), rotation, scale); }
    public ScriptModel rotate(double x, double y, double z) { return new ScriptModel(id, geometry, texture, bone, offset, new Vec3(x,y,z), scale); }
    public ScriptModel scale(double value) { return new ScriptModel(id, geometry, texture, bone, offset, rotation, value); }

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
        return t;
    }

    public static ScriptModel load(CompoundTag t) {
        return new ScriptModel(t.getString("id"), t.getString("geo"), t.getString("tex"),
                Bone.valueOf(t.getString("bone")), new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z")),
                new Vec3(t.getDouble("rx"), t.getDouble("ry"), t.getDouble("rz")), t.getDouble("scale"));
    }
}
