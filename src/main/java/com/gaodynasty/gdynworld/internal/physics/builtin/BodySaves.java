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
    long applied;
    final java.util.Set<TransferLog.Ack> pending=java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Override public void save(java.io.File file,HolderLookup.Provider registries) {
        if (pending.isEmpty()) {
            super.save(file,registries);
            return;
        }
        var acks=List.copyOf(pending);
        var snapshot=new CompoundTag();
        snapshot.put("data",save(new CompoundTag(),registries).copy());
        NbtUtils.addCurrentDataVersion(snapshot);
        net.neoforged.neoforge.common.IOUtilities.withIOWorker(()->{
            try {
                net.neoforged.neoforge.common.IOUtilities.writeNbtCompressed(snapshot,file.toPath());
                for (var ack:acks) {
                    ack.written();
                    pending.remove(ack);
                }
            } catch (Exception error) {
                com.mojang.logging.LogUtils.getLogger().error("Keeping pending body transfers for {}",file,error);
            }
        });
        setDirty(false);
    }

    @Override public boolean isDirty() { return !pending.isEmpty() || super.isDirty(); }
    /** 读进来还没变成刚体的。 */
    private CompoundTag loaded;
    /** 读不出来的原样留着，下次存回去：可能只是少了个模组。 */
    private final List<Tag> broken = new ArrayList<>(0);

    private final List<Tag> orphanJoints=new ArrayList<>(), brokenSofts=new ArrayList<>();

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

    private CompoundTag encode(BuiltinBody b) {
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
        return t;
    }

    @Override public CompoundTag save(CompoundTag out, HolderLookup.Provider registries) {
        if (world == null) return loaded;
        out.putLong("transferSequence",applied);
        var bodies = new ListTag();
        var joints = new ListTag();
        for (BuiltinBody b : world.bodies) {
            if (b.tag().isEmpty() || !b.active()) continue;
            var t = encode(b);
            bodies.add(t);
            for (var j : b.joints) if (j.a == b && j.kept()) joints.add(j.save());
        }
        bodies.addAll(broken);
        out.put("bodies", bodies);
        var softs = new ListTag();
        for (var s : world.softs) if (!s.tag().isEmpty() && s.active()) softs.add(s.save());
        softs.addAll(brokenSofts);
        joints.addAll(orphanJoints);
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
        orphanJoints.clear();
        brokenSofts.clear();
        world = null;
    }

    private BuiltinBody decode(CompoundTag t) {
        return decode(t,null);
    }

    private BuiltinBody decode(CompoundTag t,com.gaodynasty.gdynworld.api.script.ScriptBase owner) {
        var blocks=world.level.registryAccess().lookupOrThrow(Registries.BLOCK);
        BuiltinBody made = null;
        try {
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
            var body = new BuiltinBody(world, t.getUUID("id"), owner, new Colliders.Shape(boxes, List.of()), t.getDouble("mass"), t.getString("tag"),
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
            return body;
        } catch(RuntimeException e) {
            if(made!=null) {
                boolean bare=made.shape().boxes().isEmpty() && !made.pieces().isEmpty();
                for(var one:made.pieces()) bare &= one.empty();
                made.close();
                if(bare && !t.contains("scripts")) return null;
            }
            throw e;
        }
    }

    /** 变回刚体。都先冻着，区块加载好了自己接着动。坏掉的一条跳过。 */
    void restore() {
        TransferLog.replay(this,loaded);
        var blocks = world.level.registryAccess().lookupOrThrow(Registries.BLOCK);
        var ids=new java.util.HashSet<java.util.UUID>();
        for (Tag raw : loaded.getList("bodies", Tag.TAG_COMPOUND)) {
            try {
                var t=(CompoundTag)raw;
                if(ids.contains(t.getUUID("id"))) throw new IllegalArgumentException("Duplicate saved body UUID");
                var body=decode(t);
                if(body!=null) {
                    ids.add(body.id());
                    world.bodies.add(body);
                }
            } catch(RuntimeException e) {
                broken.add(raw);
                com.mojang.logging.LogUtils.getLogger().error("Skipping a saved rigid body in {}",world.level.dimension().location(),e);
            }
        }
        for (Tag raw : loaded.getList("softs", Tag.TAG_COMPOUND)) {
            try {
                world.softs.add(BuiltinSoft.load(world, (CompoundTag) raw, blocks));
            } catch (RuntimeException e) {
                brokenSofts.add(raw);
                com.mojang.logging.LogUtils.getLogger().error("Skipping a saved soft body in {}", world.level.dimension().location(), e);
            }
        }
        var byId = new java.util.HashMap<java.util.UUID, BuiltinBody>();
        for (BuiltinBody b : world.bodies) byId.put(b.id(), b);
        for (Tag raw : loaded.getList("joints", Tag.TAG_COMPOUND)) {
            try {
                restoreJoint((CompoundTag)raw,byId);
            } catch(RuntimeException error) {
                orphanJoints.add(raw);
                com.mojang.logging.LogUtils.getLogger().warn("Preserving an unresolved joint in {}",world.level.dimension().location(),error);
            }
        }
        loaded=new CompoundTag();
    }

    /** Copy the same records used for restart. No source mutation until the entire target graph exists. */
    BuiltinBody transfer(BuiltinBody root,BodySaves dst,Vec3 destination,
                         com.gaodynasty.gdynworld.internal.portal.Way way) {
        if(world.transferring || dst.world.transferring || !root.active() || !world.alive() || !dst.world.alive())
            throw new IllegalStateException("Unavailable physics world");
        var group=BuiltinWorld.group(root);
        var delta=destination.subtract(root.position());
        java.util.function.UnaryOperator<Vec3> point=way==null ? v->v.add(delta) : way::rigid;
        var joints=new ArrayList<CompoundTag>();
        var owners=new ArrayList<com.gaodynasty.gdynworld.api.script.ScriptBase>();
        var ids=new java.util.HashSet<java.util.UUID>();
        for(var b:group) {
            if(!b.active() || b.world!=world || !world.bodies.contains(b) || !ids.add(b.id())
                    || b.tag().isEmpty() && (way==null || b.transferOwner()==null))
                throw new IllegalArgumentException("Transfer requires a persistent connected assembly");
            if(b.half!=null) throw new IllegalStateException("Body already crossing another portal");
            var at=net.minecraft.core.BlockPos.containing(point.apply(b.position()));
            if(!dst.world.level.isInWorldBounds(at) || !dst.world.level.getWorldBorder().isWithinBounds(at))
                throw new IllegalArgumentException("Outside destination world");
            for(var j:b.joints) if(j.a==b) {
                if(j.b==null || !j.kept() && (way==null || j.owner==null || !j.a.tag().isEmpty() || !j.b.tag().isEmpty()))
                    throw new IllegalArgumentException("Disconnect world anchors and mixed-lifetime joints before transfer");
                owners.add(j.owner);
                var tag=j.save();
                vec(tag,"onA",point.apply(j.at()));
                vec(tag,"onB",point.apply(j.atSecond()));
                if(way!=null) BuiltinJoint.rotateSaved(tag,way);
                joints.add(tag);
            }
        }
        var seats=new ArrayList<com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity.Passage>();
        for (var member:group) com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity.collect(member,seats);
        for(var b:dst.world.bodies) if(ids.contains(b.id())) throw new IllegalStateException("Duplicate target body");
        for(var raw:dst.broken) if(raw instanceof CompoundTag tag && tag.hasUUID("id") && ids.contains(tag.getUUID("id")))
            throw new IllegalStateException("Duplicate unresolved target body");
        var incoming=new java.util.LinkedHashMap<java.util.UUID,BuiltinBody>();
        var durable=new ListTag();
        int attempted=0;
        world.transferring=dst.world.transferring=true;
        try {
            try {
                for(var b:group) {
                    var tag=encode(b).copy();
                    if(way==null) vec(tag.getCompound("pose"),"at",point.apply(b.position()));
                    else {
                        tag.put("pose",pose(way.rigid(b.pose())));
                        vec(tag,"v",way.rotate(b.velocity()));
                        vec(tag,"w",way.rotate(b.spin()));
                    }
                    // The destination has its own hidden chunk addresses.
                    for(var part:tag.getList("pieces",Tag.TAG_COMPOUND)) {
                        var piece=(CompoundTag)part;
                        piece.putInt("land",-1);
                        var space=com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel.of(dst.world.level);
                        int n=space.getSectionsCount();
                        for(var raw:piece.getList("sections",Tag.TAG_COMPOUND)) {
                            int y=net.minecraft.core.SectionPos.y(((CompoundTag)raw).getLong("at"))+n/2;
                            if(y<0 || y>=n) throw new IllegalArgumentException("Block piece exceeds target build height");
                        }
                    }
                    if(!b.tag().isEmpty()) durable.add(tag.copy());
                    var copy=dst.decode(tag,b.transferOwner());
                    if(copy==null) throw new IllegalStateException("Empty assembly member");
                    incoming.put(copy.id(),copy);
                    if(way!=null) copy.arrivalDoor=way.out.id();
                    if(copy.transferOwner()!=null) copy.transferOwner().own(copy);
                    if(b.scripts()==null || b.scripts().isEmpty())
                        for(var wheel:b.wheels) wheel.transferTo(copy);
                }
                for(int i=0;i<joints.size();i++) {
                    var joint=dst.restoreJoint(joints.get(i),incoming);
                    if(owners.get(i)!=null) {
                        joint.owner=owners.get(i);
                        joint.owner.own(joint);
                    }
                }
                if (!seats.isEmpty()) for(var copy:incoming.values()) {
                    if (!dst.world.level.isPositionEntityTicking(net.minecraft.core.BlockPos.containing(copy.position())))
                        throw new IllegalStateException("Destination not ready for passengers");
                }
                dst.world.restored(incoming.values());
                for (var seat:seats) {
                    attempted++;
                    seat.arrive(incoming.get(seat.bodyId()),way);
                }
                // Later travel events can eject, redirect or disconnect an earlier passenger.
                for (var seat:seats) seat.checkDestination(incoming.get(seat.bodyId()));
                var riders=new ListTag();
                for (var seat:seats) seat.receipt(riders);
                TransferLog.commit(this,dst,durable,joints,riders);
            } catch(RuntimeException ex) {
                while(attempted>0) {
                    try { seats.get(--attempted).rollback(); }
                    catch (RuntimeException rollback) { ex.addSuppressed(rollback); }
                }
                for(var b:incoming.values()) b.close();
                throw ex;
            }
            for(var seat:seats) seat.finish();
            // Explicitly remove the joints first. Migration is not a break event.
            for(var b:group) for(var j:List.copyOf(b.joints)) j.close();
            for(var b:group) b.close();
            var moved=incoming.get(root.id());
            com.gaodynasty.gdynworld.api.physics.Bodies.TRANSFERRED.emit(
                    new com.gaodynasty.gdynworld.api.physics.Bodies.Transfer(world.level,moved,List.copyOf(incoming.values()),way!=null));
            return moved;
        } finally {
            world.transferring=dst.world.transferring=false;
        }
    }

    private BuiltinJoint restoreJoint(CompoundTag t,java.util.Map<java.util.UUID,BuiltinBody> byId) {
        var a=byId.get(t.getUUID("a"));
        var b=t.contains("b")?byId.get(t.getUUID("b")):null;
        if(a==null || t.contains("b") && b==null || a==b) throw new IllegalArgumentException("Missing or invalid joint endpoint");
        int before=a.joints.size();
        try {
            BuiltinJoint.load(world,t,a,b);
            if(a.joints.size()==before) throw new IllegalArgumentException("Unsupported joint "+t.getString("kind"));
            return a.joints.getLast();
        } catch(RuntimeException error) {
            while(a.joints.size()>before) a.joints.getLast().close();
            throw error;
        }
    }
}
