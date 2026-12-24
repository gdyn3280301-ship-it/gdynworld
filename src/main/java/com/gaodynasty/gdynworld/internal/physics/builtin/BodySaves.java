package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.internal.physics.backend.BuildArea;
import com.gaodynasty.gdynworld.internal.physics.backend.PartLook;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** 归世界的刚体和它们之间的连接，每个维度一份。只写形状、材质、姿态、速度，不写引擎内部的东西。 */
final class BodySaves extends SavedData {
    static final String NAME = "lordera_bodies";
    BuiltinWorld world;
    /** 读进来还没变成刚体的。 */
    private CompoundTag loaded;
    /** 读不出来的原样留着，下次存回去：可能只是少了个模组。 */
    private final List<Tag> broken = new ArrayList<>(0);

    BodySaves() {
        loaded = new CompoundTag();
    }

    private BodySaves(CompoundTag t) {
        loaded = t;
    }

    static Factory<BodySaves> factory() {
        return new Factory<>(BodySaves::new, (t, r) -> new BodySaves(t), null);
    }

    static void vec(CompoundTag t, String k, Vec3 v) {
        t.putDouble(k + "X", v.x);
        t.putDouble(k + "Y", v.y);
        t.putDouble(k + "Z", v.z);
    }

    static Vec3 vec(CompoundTag t, String k) {
        return new Vec3(t.getDouble(k + "X"), t.getDouble(k + "Y"), t.getDouble(k + "Z"));
    }

    private static CompoundTag pose(Colliders.Pose p) {
        var t = new CompoundTag();
        vec(t, "at", p.position());
        t.putDouble("x", p.x());
        t.putDouble("y", p.y());
        t.putDouble("z", p.z());
        t.putDouble("w", p.w());
        return t;
    }

    private static Colliders.Pose pose(CompoundTag t) {
        return new Colliders.Pose(vec(t, "at"), t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getDouble("w"));
    }

    @Override public CompoundTag save(CompoundTag out, HolderLookup.Provider registries) {
        if (world == null) return loaded;
        var bodies = new ListTag();
        var joints = new ListTag();
        for (BuiltinBody b : world.bodies) {
            if (b.tag().isEmpty() || !b.active()) continue;
            var t = new CompoundTag();
            t.putUUID("id", b.id());
            t.putString("tag", b.tag());
            t.put("pose", pose(b.pose()));
            vec(t, "v", b.velocity());
            vec(t, "w", b.spin());
            t.putDouble("mass", b.boxMass());
            t.putFloat("friction", b.friction);
            t.putFloat("restitution", b.restitution);
            t.putFloat("gravity", b.gravityScale);
            if (b.still()) t.putBoolean("still", true);
            if (b.strength() != 1) t.putDouble("strength", b.strength());
            if (b.drag() != 1) t.putDouble("drag", b.drag());
            if (b.dents() > 0) t.putIntArray("dents", com.gaodynasty.gdynworld.internal.physics.backend.Dents.bits(b.dentData()));
            var boxes = new ListTag();
            for (var x : b.shape().boxes()) {
                var c = pose(x.local());
                vec(c, "size", x.size());
                com.gaodynasty.gdynworld.internal.physics.Forms.save(c, x);
                boxes.add(c);
            }
            for (int i = 0; i < boxes.size(); i++) if (!b.partName(i).isEmpty()) boxes.getCompound(i).putString("part", b.partName(i));
            t.put("boxes", boxes);
            if (b.masses != null) for (int i = 0; i < b.masses.length; i++) boxes.getCompound(i).putDouble("mass", b.masses[i]);
            if (b.block() != null) t.put("block", NbtUtils.writeBlockState(b.block()));
            if (b.model() != null) t.put("model", b.model().save());
            if (b.dataOrNull() != null && !b.dataOrNull().isEmpty()) t.put("data", b.dataOrNull().copy());
            if (b.scripts() != null && !b.scripts().isEmpty()) t.put("scripts", b.scripts().save());
            if (!b.partLooks().isEmpty()) {
                var looks = new CompoundTag();
                b.partLooks().forEach((k, v) -> {
                    var l = v.save();
                    l.put("at", pose(v.at()));
                    looks.put(k, l);
                });
                t.put("looks", looks);
            }
            if (!b.digs().isEmpty()) {
                var digs = new CompoundTag();
                b.digs().forEach((k, v) -> digs.put(k, v.save(world.level.registryAccess())));
                t.put("digs", digs);
            }
            if (!b.holds.isEmpty()) {
                var holds = new ListTag();
                for (var h : b.holds) holds.add(h.save());
                t.put("holds", holds);
                var tacks = new CompoundTag();
                b.tacks.forEach((k, v) -> {
                    var c = new CompoundTag();
                    vec(c, "at", v.center());
                    c.putDouble("mass", v.mass());
                    tacks.put(k, c);
                });
                t.put("tacks", tacks);
            }
            names(t, "groups", b.groups());
            names(t, "ignores", b.ignores());
            if (!b.closed().isEmpty()) {
                var closed = new ListTag();
                for (String c : b.closed()) closed.add(net.minecraft.nbt.StringTag.valueOf(c));
                t.put("closed", closed);
            }
            if (!b.areas().isEmpty()) {
                var areas = new ListTag();
                for (var a : b.areas()) {
                    var c = new CompoundTag();
                    c.putString("part", a.part());
                    c.put("at", pose(a.at()));
                    c.putDouble("w", a.width());
                    c.putDouble("d", a.depth());
                    areas.add(c);
                }
                t.put("areas", areas);
            }
            if (!b.pieces().isEmpty()) {
                var pieces = new ListTag();
                for (var p : b.pieces()) {
                    var c = p.save();
                    c.put("local", pose(p.local()));
                    pieces.add(c);
                }
                t.put("pieces", pieces);
            }
            bodies.add(t);
            for (var j : b.joints) if (j.a == b && j.kept()) joints.add(j.save());
        }
        bodies.addAll(broken);
        out.put("bodies", bodies);
        var softs = new ListTag();
        for (var s : world.softs) if (!s.tag().isEmpty() && s.active()) softs.add(s.save());
        if (!softs.isEmpty()) out.put("softs", softs);
        out.put("joints", joints);
        return out;
    }

    private static void names(CompoundTag t, String key, java.util.Set<String> names) {
        if (names.isEmpty()) return;
        var list = new ListTag();
        for (String n : names) list.add(net.minecraft.nbt.StringTag.valueOf(n));
        t.put(key, list);
    }

    private static java.util.Set<String> names(CompoundTag t, String key) {
        var out = new java.util.HashSet<String>();
        for (Tag n : t.getList(key, Tag.TAG_STRING)) out.add(n.getAsString());
        return out;
    }

    /** 维度要卸了：留一份现在的，之后再存也还是它。 */
    void detach() {
        loaded = save(new CompoundTag(), null);
        broken.clear();
        world = null;
    }

    /** 变回刚体。都先冻着，区块加载好了自己接着动。坏掉的一条跳过。 */
    void restore() {
        var blocks = world.level.registryAccess().lookupOrThrow(Registries.BLOCK);
        for (Tag raw : loaded.getList("bodies", Tag.TAG_COMPOUND)) {
            BuiltinBody made = null;
            try {
                var t = (CompoundTag) raw;
                List<Colliders.Box> boxes = new ArrayList<>();
                for (Tag b : t.getList("boxes", Tag.TAG_COMPOUND)) boxes.add(com.gaodynasty.gdynworld.internal.physics.Forms.load((CompoundTag) b, pose((CompoundTag) b), vec((CompoundTag) b, "size")));
                double[] masses = null;
                var parts = new String[boxes.size()];
                for (int i = 0; i < parts.length; i++) parts[i] = t.getList("boxes", Tag.TAG_COMPOUND).getCompound(i).getString("part");
                if (t.getList("boxes", Tag.TAG_COMPOUND).getCompound(0).contains("mass")) {
                    masses = new double[boxes.size()];
                    for (int i = 0; i < masses.length; i++) masses[i] = t.getList("boxes", Tag.TAG_COMPOUND).getCompound(i).getDouble("mass");
                }
                BlockState block = t.contains("block") ? NbtUtils.readBlockState(blocks, t.getCompound("block")) : null;
                ScriptModel model = t.contains("model") ? ScriptModel.load(t.getCompound("model")) : null;
                var body = new BuiltinBody(world, t.getUUID("id"), null, new Colliders.Shape(boxes, List.of()), t.getDouble("mass"), t.getString("tag"),
                        block, model, t.getFloat("friction"), t.getFloat("restitution"), t.getFloat("gravity"), masses);
                made = body;
                body.still(t.getBoolean("still"));
                var p = pose(t.getCompound("pose"));
                body.state(p.position().x, p.position().y, p.position().z, p.x(), p.y(), p.z(), p.w(), vec(t, "v"), vec(t, "w"));
                body.frozen = true;
                var looks = new java.util.LinkedHashMap<String, PartLook>();
                var saved = t.getCompound("looks");
                for (String k : saved.getAllKeys()) looks.put(k, PartLook.load(saved.getCompound(k), blocks, pose(saved.getCompound(k).getCompound("at"))));
                var digs = new java.util.HashMap<String, com.gaodynasty.gdynworld.internal.physics.backend.PartDig>();
                var dug = t.getCompound("digs");
                for (String k : dug.getAllKeys()) digs.put(k, com.gaodynasty.gdynworld.internal.physics.backend.PartDig.load(dug.getCompound(k), blocks, world.level.registryAccess()));
                body.parts(parts, looks, digs);
                var closed = new java.util.HashSet<String>();
                for (Tag c : t.getList("closed", Tag.TAG_STRING)) closed.add(c.getAsString());
                var areas = new java.util.ArrayList<BuildArea>();
                for (Tag c : t.getList("areas", Tag.TAG_COMPOUND)) {
                    var a = (CompoundTag) c;
                    areas.add(new BuildArea(a.getString("part"), pose(a.getCompound("at")), a.getDouble("w"), a.getDouble("d")));
                }
                var holds = new ArrayList<com.gaodynasty.gdynworld.internal.physics.backend.Hold>();
                for (Tag h : t.getList("holds", Tag.TAG_COMPOUND)) holds.add(com.gaodynasty.gdynworld.internal.physics.backend.Hold.load((CompoundTag) h));
                var tacks = new java.util.HashMap<String, com.gaodynasty.gdynworld.internal.physics.backend.Hold.Tack>();
                var tacked = t.getCompound("tacks");
                for (String k : tacked.getAllKeys()) tacks.put(k, new com.gaodynasty.gdynworld.internal.physics.backend.Hold.Tack(vec(tacked.getCompound(k), "at"), tacked.getCompound(k).getDouble("mass")));
                body.holds(holds, tacks);
                if (t.contains("strength")) body.strength(t.getDouble("strength"));
                if (t.contains("drag")) body.drag(t.getDouble("drag"));
                if (t.contains("dents")) body.dents(com.gaodynasty.gdynworld.internal.physics.backend.Dents.of(t.getIntArray("dents")));
                body.building(closed, areas);
                body.groups(names(t, "groups"), names(t, "ignores"));
                for (Tag piece : t.getList("pieces", Tag.TAG_COMPOUND))
                    body.adopt(com.gaodynasty.gdynworld.internal.physics.space.Piece.load(body, pose(((CompoundTag) piece).getCompound("local")), (CompoundTag) piece));
                body.ready();
                for (var one : body.pieces()) Strain.dented(one, body.shape().boxes(), body.strength());
                body.measure();
                for (var one : body.pieces()) one.sleep();
                if (t.contains("data")) body.data(t.getCompound("data"));
                if (t.contains("scripts")) body.scripts(com.gaodynasty.gdynworld.internal.script.AttachmentList.of(t.getCompound("scripts")));
                world.bodies.add(body);
            } catch (RuntimeException e) {
                if (made != null) {
                    boolean bare = made.shape().boxes().isEmpty();
                    for (var one : made.pieces()) {
                        bare &= one.empty();
                        one.close();
                    }
                    if (bare) continue;   // 存的那一刻方块刚被挖光
                }
                broken.add(raw);
                com.mojang.logging.LogUtils.getLogger().error("Skipping a saved rigid body in {}", world.level.dimension().location(), e);
            }
        }
        for (Tag raw : loaded.getList("softs", Tag.TAG_COMPOUND)) {
            try {
                world.softs.add(BuiltinSoft.load(world, (CompoundTag) raw, blocks));
            } catch (RuntimeException e) {
                com.mojang.logging.LogUtils.getLogger().error("Skipping a saved soft body in {}", world.level.dimension().location(), e);
            }
        }
        var byId = new java.util.HashMap<java.util.UUID, BuiltinBody>();
        for (BuiltinBody b : world.bodies) byId.put(b.id(), b);
        for (Tag raw : loaded.getList("joints", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) raw;
            boolean ground = !t.hasUUID("b");
            BuiltinBody a = byId.get(t.getUUID("a")), b = ground ? null : byId.get(t.getUUID("b"));
            if (a == null || !ground && b == null) continue;
            BuiltinJoint.load(world, t, a, b);
        }
    }
}
