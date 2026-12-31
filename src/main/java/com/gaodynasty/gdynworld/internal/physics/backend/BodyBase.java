package com.gaodynasty.gdynworld.internal.physics.backend;

import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.physics.movement.Platforms;
import com.gaodynasty.gdynworld.internal.physics.Forms;
import com.gaodynasty.gdynworld.internal.physics.space.Lattice;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import com.gaodynasty.gdynworld.internal.script.AttachmentList;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** 各个后端的刚体共用的部分：这一刻的姿态、外观、撞击回调、给生物站的表面。同步只看这里。 */
public abstract class BodyBase extends Shown implements RigidBody, com.gaodynasty.gdynworld.internal.physics.space.Building.Site {
    public static final double DT = 0.05;

    protected final UUID id;
    protected final ServerLevel level;
    protected double mass;
    /** 每个盒子属于哪个零件。 */
    protected String[] parts;
    private List<String> partNames = List.of();
    private java.util.Set<String> partSet = java.util.Set.of();

    private void replaceParts(String[] names) {
        parts = names;
        var distinct = new java.util.LinkedHashSet<String>();
        for (String name : names) if (!name.isEmpty()) distinct.add(name);
        partNames = List.copyOf(distinct);
        partSet = distinct;
    }
    int pieceRevision;
    private final List<Piece> pieces = new ArrayList<>(0);
    private final List<Piece> pieceView = java.util.Collections.unmodifiableList(pieces);
    /** 盒子加上身上的方块，物体坐标。 */
    private List<Colliders.Box> boxes;
    private boolean buildable = true;
    /** 不让放方块的零件，和划出来能放的地方。 */
    private java.util.Set<String> bare = java.util.Set.of();
    private List<BuildArea> areas = List.of();
    private java.util.Map<String, PartLook> named = java.util.Map.of();
    /** 归世界的是 null。 */
    protected @Nullable ScriptBase owner;
    protected final String tag;
    protected boolean closed;
    /** 钉在原地的，见 {@link com.gaodynasty.gdynworld.api.physics.Bodies.Builder#still}。 */
    protected boolean still;

    // 这一刻的状态
    protected Vec3 linear = Vec3.ZERO, spin = Vec3.ZERO;
    private @Nullable Platforms.Surface surface;
    private final List<Listener> listeners = new ArrayList<>(0);
    private final List<Ear<Touch>> feelers = new ArrayList<>(0);
    private final List<Ear<Damage>> hurts = new ArrayList<>(0);
    private net.minecraft.nbt.CompoundTag data;
    private AttachmentList scripts;

    protected BodyBase(UUID id, @Nullable ScriptBase owner, ServerLevel level, Colliders.Shape shape, double mass, String tag,
                       @Nullable BlockState block, @Nullable ScriptModel model) {
        super(shape, block, model);
        this.id = id;
        this.owner = owner;
        this.level = level;
        this.mass = mass;
        this.tag = tag;
        parts = new String[shape.boxes().size()];
        java.util.Arrays.fill(parts, "");
        boxes = shape.boxes();
        moved = dressed = now();
    }

    // 父类构造时 level 还没填
    @Override protected final int now() {
        return level == null ? 0 : level.getServer().getTickCount();
    }

    @Override final boolean solid() {
        return !ignores.contains(com.gaodynasty.gdynworld.api.physics.Bodies.LIVING);
    }

    private java.util.Set<String> groups = java.util.Set.of(), ignores = java.util.Set.of();

    @Override public final java.util.Set<String> groups() {
        return groups;
    }

    @Override public final java.util.Set<String> ignores() {
        return ignores;
    }

    @Override public final void groups(java.util.Collection<String> in, java.util.Collection<String> ignore) {
        require();
        if (!in.isEmpty() || !ignore.isEmpty()) Backends.require(Backends.of(level), com.gaodynasty.gdynworld.api.physics.Bodies.Feature.GROUPS);
        if (in.contains(com.gaodynasty.gdynworld.api.physics.Bodies.WORLD) || in.contains(com.gaodynasty.gdynworld.api.physics.Bodies.LIVING)) throw new IllegalArgumentException("Bodies cannot join the world or living group");
        boolean was = solid();
        groups = java.util.Set.copyOf(in);
        ignores = java.util.Set.copyOf(ignore);
        if (was != solid()) redress();
        filtered();
    }

    /** 碰撞分组变了。 */
    protected void filtered() {}

    private com.gaodynasty.gdynworld.internal.physics.solver.Shape probe;
    private List<Colliders.Box> probed;

    /** 现在摆着的样子，拿来判断碰没碰着。 */
    final Probe.Placed placed() {
        if (probed != boxes) {
            probe = Forms.shape(boxes);
            probed = boxes;
        }
        return Probe.Placed.of(probe, pose(), radius * 2, this);   // radius 是按原点量的，质心可能偏
    }

    public final boolean touchable() {
        return !feelers.isEmpty() || fragile();
    }

    @Override public final boolean still() {
        return still;
    }

    @Override final boolean visible() {
        return active() && simulated();
    }

    protected final void thread() {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Rigid bodies require the server thread");
    }

    public final @Nullable Platforms.Surface surface() {
        return surface;
    }

    /** 正有一半在传送门那边，过门由后端自己管。 */
    public boolean halves() {
        return false;
    }

    /** 收掉站人的表面，下一刻在新的地方重新摆。 */
    protected final void lift() {
        surface(null);
    }

    final void surface(@Nullable Platforms.Surface s) {
        if (surface != null) surface.close();
        surface = s;
        spatialChanged();
    }

    /** 引擎给它的重力加速度（格/秒²，向下为正）。 */
    public double gravity() {
        return 9.81 * 2;
    }

    public final net.minecraft.world.phys.AABB bounds() {
        return surface != null ? surface.bounds() : new net.minecraft.world.phys.AABB(x - radius, y - radius, z - radius, x + radius, y + radius, z + radius);
    }

    /** 这一刻的合力和合力矩（世界方向，作用在质心）。 */
    public abstract void force(double fx, double fy, double fz, double tx, double ty, double tz);

    /** 作用在一点上的力，也算进结构受力。 */
    public void forceAt(Vec3 at, Vec3 f) {
        Vec3 t = at.subtract(center()).cross(f);
        force(f.x, f.y, f.z, t.x, t.y, t.z);
    }

    @Override public final List<com.gaodynasty.gdynworld.api.physics.Wing> wings() { return List.copyOf(fins); }
    /** 还有几刻有人要看风力，和上一刻的。 */
    public int airWatched;
    public List<Lift> lifts = List.of();

    @Override public final List<Lift> lifts() {
        airWatched = 40;
        return lifts;
    }

    @Override public final int syncId() { return net; }
    @Override public UUID id() { return id; }
    @Override public ServerLevel level() { return level; }
    @Override public Colliders.Shape shape() { return shape; }
    @Override public double mass() { return mass; }
    @Override public Vec3 position() { return pose().position(); }
    @Override public Vec3 center() { return position(); }
    @Override public final double radius() { return radius; }
    @Override public Quaterniond orientation(Quaterniond out) { return out.set(qx, qy, qz, qw); }
    @Override public Vec3 velocity() { return linear; }
    @Override public Vec3 spin() { return spin; }
    @Override public String tag() { return tag; }
    @Override public boolean active() { return !closed; }

    public final void require() {
        thread();
        if (!active()) throw new IllegalStateException("Closed rigid body");
    }

    @Override public void look(BlockState b) {
        require();
        dress(b, null);
    }

    @Override public void look(ScriptModel m) {
        require();
        dress(null, m);
    }

    @Override public boolean hasData(String key) { return data!=null && data.contains(key); }

    @Override public net.minecraft.nbt.CompoundTag data() {
        return data == null ? data = new net.minecraft.nbt.CompoundTag() : data;
    }

    /** 没人用过是 null。 */
    public final @Nullable net.minecraft.nbt.CompoundTag dataOrNull() {
        return data;
    }

    public final void data(net.minecraft.nbt.CompoundTag t) {
        data = t;
    }

    /** 挂着的刚体脚本，没有是 null。 */
    public final @Nullable AttachmentList scripts() {
        return scripts;
    }

    public final void scripts(AttachmentList list) {
        scripts = list;
        ScriptRuntime.bodyJoined(this);
    }

    // ---- 玩家点它 ----

    /** 登记在这个刚体上的一个回调。 */
    private final class Ear<T> implements Handle {
        final ScriptBase owner;
        final Consumer<T> action;
        final List<Ear<T>> in;
        boolean on = true;

        Ear(ScriptBase owner, Consumer<T> action, List<Ear<T>> in) {
            this.owner = owner;
            this.action = action;
            this.in = in;
        }

        @Override public void close() {
            if (!on) return;
            on = false;
            int was = clicks();
            in.remove(this);
            owner.disown(this);
            if (was != clicks()) redress();
        }

        @Override public boolean active() {
            return on;
        }
    }

    private int clicks() {
        return (feelers.isEmpty() ? 0 : 1) + (fragile() ? 2 : 0);
    }

    private <T> Handle listen(ScriptBase owner, Consumer<T> action, List<Ear<T>> in) {
        require();
        var e = new Ear<>(owner, action, in);
        int was = clicks();
        in.add(e);
        if (was != clicks()) redress();
        return owner.own(e);
    }

    private <T> void tell(List<Ear<T>> to, T what) {
        for (var e : List.copyOf(to)) {
            if (!e.on || !active()) continue;
            try {
                e.action.accept(what);
            } catch (Throwable t) {
                com.mojang.logging.LogUtils.getLogger().error("Rigid body callback failed, removing it", t);
                e.close();
            }
        }
    }

    @Override public Handle onTouch(ScriptBase owner, Consumer<Touch> action) {
        return listen(owner, action, feelers);
    }

    public final void touch(Touch t) {
        tell(feelers, t);
    }

    // ---- 挨打 ----

    @Override public Handle onDamage(ScriptBase owner, Consumer<Damage> action) {
        return listen(owner, action, hurts);
    }

    // ---- 方块变了 ----

    private final List<Ear<BlockChange>> eyes = new ArrayList<>(0);
    /** 这一刻变了的，同一格合成一次。 */
    private final java.util.Map<Object, BlockChange> edits = new java.util.LinkedHashMap<>(0);

    @Override public Handle onBlock(ScriptBase owner, Consumer<BlockChange> action) {
        return listen(owner, action, eyes);
    }

    public final void edited(Piece piece, BlockPos cell, BlockState from, BlockState to) {
        if (eyes.isEmpty() || from == to) return;
        edits.merge(List.of(piece.local(), cell), new BlockChange(this, piece, cell.immutable(), from, to), (a, b) -> new BlockChange(this, piece, a.cell(), a.from(), b.to()));
    }

    /** 每刻一次。 */
    final void tellEdits() {
        if (!splits.isEmpty()) {
            var news = List.copyOf(splits);
            splits.clear();
            for (var s : news) com.gaodynasty.gdynworld.api.physics.Bodies.SPLIT.emit(s);
        }
        if (edits.isEmpty()) return;
        var list = List.copyOf(edits.values());
        edits.clear();
        for (var e : list) if (e.from() != e.to()) tell(eyes, e);
    }

    /** 登记了 {@link #onTouch}。 */
    final boolean feels() {
        return !feelers.isEmpty();
    }

    public final boolean fragile() {
        return !hurts.isEmpty() || holds.stream().anyMatch(h -> !tacks.containsKey(h.part));
    }

    /** 左键点到一个零件：告诉脚本；挖不动又登记了挨打的，这一下算打它。 */
    public final void punch(net.minecraft.server.level.ServerPlayer p, int box) {
        String part = partName(box);
        var hit = BodyRay.hit(shape.boxes(), pose(), p.getEyePosition(), p.getLookAngle(), p.blockInteractionRange() + 4);
        Vec3 at = hit != null && hit.box() == box ? hit.point() : cell(box).nearest(null, p.getEyePosition());
        touch(new Touch(this, part, p, at, true));
        if (!active() || !fragile() || digs.containsKey(part)) return;
        float ready = p.getAttackStrengthScale(0.5F);
        p.resetAttackStrengthTicker();
        damage(new Damage(this, part, at, p.getAttributeValue(Attributes.ATTACK_DAMAGE) * (0.2 + ready * ready * 0.8), p));
    }

    /** 原版伤害 1 点让连接松多少。 */
    private static final double PER_HIT = 40;

    public final void damage(Damage d) {
        if (d.amount() > 0 && !d.part().isEmpty()) loosen(d.part(), d.point(), d.amount() * PER_HIT);
        if (!active()) return;
        tell(hurts, d);
    }

    // ---- 零件 ----

    /** 刚造好、读档时：盒子各属于哪个零件，零件的外观。 */
    public final void parts(String @Nullable [] names, java.util.Map<String, PartLook> looks, java.util.Map<String, PartDig> digs) {
        if (names != null) replaceParts(names.clone());
        release();
        this.digs = java.util.Map.copyOf(digs);
        digList = List.copyOf(this.digs.values());
        digged = new byte[parts.length];
        if (!digList.isEmpty()) {
            var ids = new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<PartDig>(digList.size());
            for (int i = 0; i < digList.size(); i++) ids.putIfAbsent(digList.get(i), i + 1);
            for (int i = 0; i < parts.length; i++) {
                PartDig d = this.digs.get(parts[i]);
                if (d != null) digged[i] = (byte) ids.getInt(d);
            }
        }
        named = java.util.Map.copyOf(looks);
        List<PartLook> list = new ArrayList<>(looks.size());
        looked = new byte[parts.length];
        if (!named.isEmpty()) {
            var ids = new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<PartLook>(named.size());
            for (int i = 0; i < parts.length; i++) {
                PartLook l = named.get(parts[i]);
                if (l == null) continue;
                int id = ids.getInt(l);
                if (id == 0) {
                    list.add(l);
                    ids.put(l, id = list.size());
                }
                looked[i] = (byte) id;
            }
        }
        this.looks = List.copyOf(list);
        redress();
    }

    private java.util.Map<String, PartDig> digs = java.util.Map.of();
    private int @Nullable [] cells;

    /** 挖得动的零件，空串是主体。 */
    public final java.util.Map<String, PartDig> digs() {
        return digs;
    }

    @Override final int[] cells() {
        if (cells == null) cells = shape.boxes().isEmpty() ? new int[0] : com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel.of(level).parts().take(this);
        return cells;
    }

    /** 第几个盒子对应的那一格。 */
    public final com.gaodynasty.gdynworld.internal.physics.space.PartCell cell(int box) {
        return com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel.of(level).parts().at(cells()[box]);
    }

    private void release() {
        // 关服时隐藏世界先没了，不用还
        var space = cells == null || cells.length == 0 ? null : com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel.existing(level);
        if (space != null) space.parts().drop(cells);
        cells = null;
    }

    /** 零件被挖掉了：和它一起的方块掉下来。挖的是主体就整个没了。 */
    public final void demolish(String part, boolean drop) {
        BodyBase gone = part.isEmpty() ? this : (BodyBase) breakOff(part);
        if (gone == null) gone = this;
        for (Piece p : List.copyOf(gone.pieces)) p.each((cell, s) -> p.destroy(cell, drop));
        gone.close();
    }

    public final String partName(int box) {
        return box >= 0 && box < parts.length ? parts[box] : "";
    }

    public final java.util.Map<String, PartLook> partLooks() {
        return named;
    }

    @Override public List<String> parts() {
        return partNames;
    }

    @Override public String partAt(Vec3 point) {
        Vec3 p = pose().local(point);
        double best = Double.MAX_VALUE;
        String out = "";
        for (int i = 0; i < parts.length; i++) {
            var b = shape.boxes().get(i);
            Vec3 q = b.local().local(p), h = b.size().scale(0.5);
            double x = Math.max(0, Math.abs(q.x) - h.x), y = Math.max(0, Math.abs(q.y) - h.y), z = Math.max(0, Math.abs(q.z) - h.z), d = x * x + y * y + z * z;
            if (d >= best) continue;
            best = d;
            out = parts[i];
        }
        if (best > 0.0025) for (Piece s : pieces) {   // 撞的是方块就不算零件
            for (BlockPos n : BlockPos.betweenClosed(BlockPos.containing(s.pose().local(point).subtract(0.05, 0.05, 0.05)), BlockPos.containing(s.pose().local(point).add(0.05, 0.05, 0.05))))
                if (!s.get(n).isAir()) return "";
        }
        return out;
    }

    /** 换成少了几个盒子的形状。 */
    protected void reform(Colliders.Shape shape, double @Nullable [] masses) {
        throw new UnsupportedOperationException("This physics backend cannot take bodies apart");
    }

    protected double @Nullable [] boxMasses() {
        return null;
    }

    // ---- 零件的连接 ----

    public List<Hold> holds = List.of();
    public java.util.Map<String, Hold.Tack> tacks = java.util.Map.of();
    /** 连接变一次加一。 */
    public int holdVersion;
    private final List<Ear<Loose>> loose = new ArrayList<>(0);

    public final void holds(List<Hold> all, java.util.Map<String, Hold.Tack> tacks) {
        holds = List.copyOf(all);
        java.util.Map<String, Double> totals = null;
        for (Hold h : holds) if (h.total == 0) {
            if (totals == null) {
                totals = new java.util.HashMap<>();
                for (Hold o : holds) totals.merge(o.part, (double) o.strength, Double::sum);
            }
            h.total = totals.get(h.part);
        }
        this.tacks = java.util.Map.copyOf(tacks);
        holdVersion++;
        redress();
    }

    @Override public final Handle onLoose(ScriptBase owner, Consumer<Loose> action) {
        return listen(owner, action, loose);
    }

    @Override public final double firmness(String part) {
        double left = 0, all = 0;
        for (Hold h : holds) if (h.part.equals(part)) {
            left += h.left;
            all = h.total;
        }
        return all == 0 ? partSet.contains(part) ? 1 : 0 : Math.max(0, left / all);
    }

    @Override public final void loosen(String part, Vec3 at, double amount) {
        require();
        Vec3 p = pose().local(at);
        // 一处不够就接着松下一处
        while (amount > 0) {
            Hold near = null;
            for (Hold h : holds) if (h.part.equals(part) && (near == null || h.at.distanceToSqr(p) < near.at.distanceToSqr(p))) near = h;
            if (near == null) return;
            double was = Math.max(0, near.left);
            near.left = was - amount;
            amount -= was;
            if (near.left <= 0) loosen(List.of(near));
        }
    }

    /** 这几处断了。 */
    public final void loosen(List<Hold> gone) {
        if (!active()) return;
        var news = new ArrayList<Loose>();
        for (Hold h : gone) {
            if (!holds.contains(h)) continue;   // 跟着别的零件一起走了
            Vec3 at = pose().world(h.at);
            if (com.gaodynasty.gdynworld.api.physics.Bodies.denied(new com.gaodynasty.gdynworld.api.physics.Breaking(com.gaodynasty.gdynworld.api.physics.Breaking.Kind.HOLD, this, h.part, null, at))) {
                h.left = Math.max(h.left, h.strength * 0.1);
                holdVersion++;
                continue;
            }
            var remaining = new ArrayList<Hold>(holds.size());
            int left = 0;
            for (Hold o : holds) if (o != h) {
                remaining.add(o);
                if (o.part.equals(h.part)) left++;
            }
            holds(remaining, tacks);
            if (left > 0) {
                news.add(new Loose(this, h.part, at, left, null));
                continue;
            }
            var kin = family(h.part);
            RigidBody piece = partSet.contains(h.part) ? breakOff(h.part) : null;
            news.add(new Loose(this, h.part, at, 0, piece));
            kin.remove(h.part);
            for (String k : kin) news.add(new Loose(this, k, at, 0, piece));
            holds(holds.stream().filter(o -> !kin.contains(o.part)).toList(), tacks);
        }
        for (var l : news) tell(loose, l);
    }

    @Override public final void dent(Vec3 at, Vec3 push, double radius, double depth) {
        require();
        if (!(radius > 0 && radius <= 16 && depth > 0 && depth <= radius) || push.lengthSqr() < 1e-8) throw new IllegalArgumentException("A dent needs 0 < depth <= radius <= 16 and a direction");
        if (model == null && looks.stream().noneMatch(l -> l.model() != null)) return;   // 没有模型外壳
        var turn = pose().rotation().conjugate();
        var in = turn.transform(new org.joml.Vector3d(push.x, push.y, push.z)).normalize();
        Vec3 d = at.subtract(position());
        var p = turn.transform(new org.joml.Vector3d(d.x, d.y, d.z));
        dents(Dents.add(dents, new Vec3(p.x, p.y, p.z), new Vec3(in.x, in.y, in.z), radius, depth));
    }

    @Override public final int dents() {
        return dents.length / Dents.SIZE;
    }

    @Override public final void mend() {
        require();
        dents(new float[0]);
    }

    public final float[] dentData() {
        return dents;
    }

    public final void dents(float[] all) {
        if (dents == all || dents.length + all.length == 0) return;
        dents = all;
        dented = now() + 1;
    }

    private boolean fixedGeometry(String part) {
        var look = named.get(part);
        if (look!=null && look.model()!=null || look==null && model!=null) return true;
        return part.isEmpty() || pieces.stream().anyMatch(piece -> piece.on.equals(part))
                || areas.stream().anyMatch(area -> area.part().equals(part))
                || holds.stream().anyMatch(h -> h.on.equals(part));
    }

    protected final double indentBox(String part,Vec3 point,Vec3 push,double radius,double depth,double minimum) {
        require();
        if (!(radius>=.001 && depth>=0 && minimum>=.001 && push.lengthSqr()>1e-16
                && Double.isFinite(radius+depth+minimum+point.lengthSqr()+push.lengthSqr())))
            throw new IllegalArgumentException("Invalid indentation");
        if (depth==0 || fixedGeometry(part)) return 0;
        var old=shape.boxes();
        var cut=Indentation.plan(old,parts,part,pose(),point,push.normalize(),radius,depth,minimum);
        if (cut==null || old.size()+cut.pieces().size()-1>64) return 0;
        double[] prior=boxMasses();
        if (prior==null) prior=Forms.split(old,boxMass());
        int count=old.size()+cut.pieces().size()-1;
        double[] mass=new double[count];
        String[] names=new String[count];
        var boxes=new ArrayList<Colliders.Box>(count);
        for (int i=0;i<old.size();i++) {
            if (i==cut.index()) {
                double left=prior[i];
                for (var fragment : cut.pieces()) {
                    int j=boxes.size();
                    names[j]=part;
                    mass[j]=fragment.pressed() ? left : prior[i]*fragment.fraction();
                    if (!(mass[j]>0)) return 0;
                    left-=mass[j];
                    boxes.add(fragment.box());
                }
            } else {
                names[boxes.size()]=parts[i];
                mass[boxes.size()]=prior[i];
                boxes.add(old.get(i));
            }
        }
        shape=new Colliders.Shape(boxes);
        parts(names,named,digs);
        reform(shape,mass);
        for (Piece piece : pieces) piece.rebacked();
        blocksChanged();
        return cut.travel();
    }

    protected final double compressBox(String part,net.minecraft.core.Direction face,double distance,double minimum) {
        require();
        if (!(distance>=0 && minimum>=.001 && Double.isFinite(distance+minimum)))
            throw new IllegalArgumentException("Invalid compression");
        if (distance==0 || fixedGeometry(part)) return 0;
        int index=-1;
        for (int i=0;i<parts.length;i++) if (part.equals(parts[i])) {
            if (index>=0) return 0;
            index=i;
        }
        if (index<0) return 0;
        var boxes = new ArrayList<>(shape.boxes());
        var original = boxes.get(index);
        if (Forms.form(original)!=null) return 0;
        Vec3 axis=Vec3.atLowerCornerOf(face.getNormal());
        Vec3 size=original.size();
        double extent=Math.abs(axis.dot(size));
        double next=Math.max(minimum,extent-distance);
        if (next>=extent) return 0;
        double travel=extent-next;
        var local=original.local();
        var at=new Colliders.Pose(local.world(axis.scale(-travel*.5)),local.rotation());
        Vec3 smaller=new Vec3(axis.x==0?size.x:next,axis.y==0?size.y:next,axis.z==0?size.z:next);
        double[] masses=boxMasses();
        if (masses==null) masses=Forms.split(boxes,boxMass());
        boxes.set(index,Forms.make(at,smaller,null,Forms.skin(original)));
        shape=new Colliders.Shape(boxes);
        reform(shape,masses);
        for (Piece piece : pieces) piece.rebacked();
        blocksChanged();
        redress();
        return travel;
    }

    @Override public final void shift(String part, Colliders.Pose by) {
        require();
        if (part.isEmpty() || !partSet.contains(part) || pieces.stream().anyMatch(p -> p.on.equals(part))) return;
        List<Colliders.Box> all = new ArrayList<>(shape.boxes());
        double[] weight = boxMasses();
        if (weight == null) weight = Forms.split(all, boxMass());
        for (int i = 0; i < parts.length; i++) if (parts[i].equals(part)) {
            var b = all.get(i);
            all.set(i, Forms.move(b, by.then(b.local())));
        }
        shape = new Colliders.Shape(all);
        reform(shape, weight);
        for (Piece p : pieces) p.rebacked();
        blocksChanged();
        var looks = new java.util.LinkedHashMap<>(named);
        looks.computeIfPresent(part, (k, l) -> new PartLook(l.block(), l.model(), by.then(l.at())));
        parts(null, looks, digs);
        building(bare, areas.stream().map(a -> a.part().equals(part) ? new BuildArea(part, by.then(a.at()), a.width(), a.depth()) : a).toList());
    }

    /** 它自己，和一层层装在它上面的。 */
    private java.util.Set<String> family(String part) {
        var out = new java.util.LinkedHashSet<String>();
        out.add(part);
        for (boolean more = true; more; ) {
            more = false;
            for (Hold h : holds) if (out.contains(h.on)) more |= out.add(h.part);
        }
        return out;
    }

    @Override public @Nullable RigidBody breakOff(String part) {
        require();
        if (part.isEmpty()) throw new IllegalArgumentException("Name a part to break off");
        var kin = family(part);
        List<String> went = new ArrayList<>();
        List<Colliders.Box> off = new ArrayList<>(), left = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < parts.length; i++) {
            if (kin.contains(parts[i])) {
                off.add(shape.boxes().get(i));
                went.add(parts[i]);
            }
            else {
                left.add(shape.boxes().get(i));
                names.add(parts[i]);
            }
        }
        if (off.isEmpty() || left.isEmpty() && pieces.isEmpty()) return null;
        double[] all = boxMasses();
        if (all == null) {
            all = Forms.split(shape.boxes(), boxMass());
        }
        double[] gone = new double[off.size()], rest = new double[left.size()];
        for (int i = 0, a = 0, b = 0; i < all.length; i++) {
            if (kin.contains(parts[i])) gone[a++] = all[i];
            else rest[b++] = all[i];
        }
        // 原点不变，外观和方块片的位置都不用换算
        var spec = new BodySpec(scriptOwner(), level, new Colliders.Shape(off));
        spec.at(position()).rotation(pose().rotation());
        spec.masses = gone;
        spec.mass = java.util.Arrays.stream(gone).sum();
        spec.parts = went.toArray(String[]::new);
        for (String k : kin) {
            if (named.containsKey(k)) spec.looks.put(k, named.get(k));
            if (digs.containsKey(k)) spec.digs.put(k, digs.get(k));
            if (bare.contains(k)) spec.closed.add(k);
            if (tacks.containsKey(k)) spec.tacks.put(k, tacks.get(k));
        }
        for (Hold h : holds) if (kin.contains(h.part) && !h.part.equals(part)) spec.holds.add(h);
        for (var a : areas) if (kin.contains(a.part())) spec.areas.add(a);
        spec.block = block;
        material(spec);
        Vec3 c = Vec3.ZERO;
        for (int i = 0; i < gone.length; i++) c = c.add(off.get(i).local().position().scale(gone[i] / spec.mass));
        spec.velocity(velocityAt(pose().world(c)), spin);
        spec.keep((tag.isEmpty() ? "lordera:part" : tag) + "#" + part);
        BodyBase out = (BodyBase) spec.spawn();
        inheritMotion(out);
        out.dents(dents);   // 原点没变，坑还在原来的地方
        for (Piece p : List.copyOf(pieces)) if (kin.contains(p.on)) p.split(out, off::contains);
        out.blocksChanged();
        replaceParts(names.toArray(String[]::new));
        shape = new Colliders.Shape(left);
        reform(shape, rest);
        for (Piece p : pieces) p.rebacked();
        blocksChanged();
        var kept = new java.util.LinkedHashMap<>(named);
        kept.keySet().removeAll(kin);
        var still = new java.util.HashMap<>(digs);
        still.keySet().removeAll(kin);
        parts(null, kept, still);
        building(bare.stream().filter(k -> !kin.contains(k)).collect(java.util.stream.Collectors.toSet()), areas.stream().filter(a -> !kin.contains(a.part())).toList());
        var tacked = new java.util.HashMap<>(tacks);
        tacked.keySet().removeAll(kin);
        holds(holds.stream().filter(h -> !kin.contains(h.part)).toList(), tacked);
        return out;
    }

    /** Called once after the child has its actual mass properties, before the parent is rebuilt. */
    public void inheritMotion(BodyBase child) {}

    private static final ScriptBase NOBODY = new ScriptBase() {};

    private ScriptBase scriptOwner() {
        return owner != null ? owner : NOBODY;
    }

    /** 拆下来的那块沿用摩擦、弹性、重力倍率。 */
    protected void material(com.gaodynasty.gdynworld.api.physics.Bodies.Builder spec) {}

    /** 模型零件一共多重，不含方块。 */
    protected double boxMass() {
        return mass;
    }

    public final void building(java.util.Set<String> closed, List<BuildArea> areas) {
        bare = java.util.Set.copyOf(closed);
        this.areas = List.copyOf(areas);
        redress();
    }

    public final java.util.Set<String> closed() {
        return bare;
    }

    public final List<BuildArea> areas() {
        return areas;
    }

    @Override public String mount(String part, Colliders.Pose at, Consumer<com.gaodynasty.gdynworld.api.physics.BodyPlan> plan) {
        require();
        if (part.isEmpty()) throw new IllegalArgumentException("Name the part to mount");
        String name = part;
        for (int i = 2; partSet.contains(name); i++) name = part + i;
        var spec = BodySpec.of(com.gaodynasty.gdynworld.api.physics.Bodies.part(level, name, at, plan));
        List<Colliders.Box> all = new ArrayList<>(shape.boxes());
        all.addAll(spec.shape.boxes());
        double[] old = boxMasses();
        if (old == null) old = Forms.split(shape.boxes(), boxMass());
        double[] weight = java.util.Arrays.copyOf(old, all.size());
        System.arraycopy(spec.masses, 0, weight, old.length, spec.masses.length);
        Colliders.Shape next = new Colliders.Shape(all);
        String[] names = java.util.Arrays.copyOf(parts, all.size());
        java.util.Arrays.fill(names, parts.length, names.length, name);
        var looks = new java.util.LinkedHashMap<>(named);
        looks.putAll(spec.looks);
        var shut = new java.util.HashSet<>(bare);
        shut.addAll(spec.closed);
        var open = new ArrayList<>(areas);
        open.addAll(spec.areas);
        shape = next;
        reform(shape, weight);
        var dig = new java.util.HashMap<>(digs);
        dig.putAll(spec.digs);
        parts(names, looks, dig);
        building(shut, open);
        var more = new ArrayList<>(holds);
        for (Hold h : spec.holds) more.add(h.part.equals(name) ? h : h.relocated(name,h.at));
        var tack = new java.util.HashMap<>(tacks);
        for (var t : spec.tacks.values()) tack.put(name, t);
        holds(more, tack);
        for (var e : spec.blocks) {
            BlockPiece piece = piece(e.local(), name);
            e.cells().forEach(piece::set);
        }
        blocksChanged();
        return name;
    }

    // ---- 方块 ----

    @Override public List<Piece> pieces() {
        return pieceView;
    }

    @Override public BlockPiece piece(Colliders.Pose local) {
        for (Piece p : pieces) if (Lattice.same(p.local(), local)) return p;
        return piece(local, "");
    }

    /** 从这个零件上盖起来的那一片，没有就开一片。 */
    public final Piece piece(Colliders.Pose local, String on) {
        require();
        for (Piece p : pieces) if (p.on.equals(on) && Lattice.same(p.local(), local)) return p;
        Backends.require(Backends.of(level), com.gaodynasty.gdynworld.api.physics.Bodies.Feature.BLOCKS);
        var p = new Piece(this, local, on);
        pieces.add(p);
        pieceRevision++;
        blocksChanged();
        return p;
    }

    public final void adopt(Piece p) {
        pieces.add(p);
        pieceRevision++;
        blocksChanged();
    }

    /** 身上的方块变了，下一次交出计算前重建形状。 */
    public void blocksChanged() {}

    @Override public void buildable(boolean on) {
        if (buildable == on) return;
        buildable = on;
        redress();
    }

    @Override public final BuildRules rules() {
        return new BuildRules(buildable(), feels(), List.of(parts), bare, areas);
    }

    @Override public final Piece open(Colliders.Pose local, String on) {
        return piece(local, on);
    }

    final boolean buildable() {
        return buildable && Backends.of(level).supports(com.gaodynasty.gdynworld.api.physics.Bodies.Feature.BLOCKS);
    }

    // Parts can be replaced before the solver remeasures the combined hull.
    // Keep the small ray index independent of the potentially huge block hull.
    private Colliders.Shape rayShape;
    private ImpactIndex rayGroups;
    final ImpactIndex rayGroups() {
        if (rayShape != shape) {
            rayGroups = new ImpactIndex(shape.boxes());
            rayShape = shape;
        }
        return rayGroups;
    }

    private ImpactIndex impact;
    final ImpactIndex impactIndex() {
        if (boxes.size()<32) return null;
        if (impact==null) impact=new ImpactIndex(boxes);
        return impact;
    }

    /** 盒子加上身上的方块。前面 {@code shape().boxes().size()} 个是零件。 */
    public final List<Colliders.Box> boxes() {
        return boxes;
    }

    private double strength = 1;
    private final List<com.gaodynasty.gdynworld.api.physics.Bodies.Split> splits = new ArrayList<>(0);

    @Override public final double strength() {
        return strength;
    }

    // 后端不会算受力的就一直是没事
    @Override public double stress() {
        return 0;
    }

    @Override public @Nullable Vec3 weakest() {
        return null;
    }

    @Override public void strength(double times) {
        if (!(times >= 0) || !Double.isFinite(times)) throw new IllegalArgumentException("Invalid strength");
        strength = times;
    }

    /** 这几格断开了，变成单独的物体。 */
    protected final void sever(Piece p, it.unimi.dsi.fastutil.longs.LongList cells, @Nullable Vec3 at, boolean overloaded) {
        if (cells.size() <= CRUMB && !Debris.room(level)) {   // 一下子碎太多了，小的直接掉成物品
            for (long c : cells) p.destroy(BlockPos.of(c), true);
            return;
        }
        var spec = com.gaodynasty.gdynworld.api.physics.Bodies.create(scriptOwner(), level).strength(strength).keep(tag.isEmpty() ? "lordera:piece" : tag.endsWith("#piece") ? tag : tag + "#piece");
        material(spec);
        BodyBase made = p.sever(cells, spec);
        if (made == null) return;
        splits.add(new com.gaodynasty.gdynworld.api.physics.Bodies.Split(this, made, at != null ? at : made.center(), overloaded));
    }

    /** 碎成这么小的算残渣。 */
    private static final int CRUMB = 6;

    /** 身上有什么变了，睡着的要醒来重新算。 */
    public void stir() {}

    /** 把方块的变化算进来，返回形状有没有变。求解器闲着的时候调。 */
    protected final boolean settlePieces() {
        boolean any = false;
        for (Piece p : List.copyOf(pieces)) {
            any |= p.settle();
            for (var cut = p.cuts(); !cut.isEmpty(); cut = p.cuts()) {
                for (var part : cut) sever(p, part, null, false);
                any |= p.settle();
            }
            if (!p.empty()) continue;
            if (pieces.remove(p)) pieceRevision++;
            p.close();
        }
        return any;
    }

    @Override public List<com.gaodynasty.gdynworld.api.physics.AirRoom> rooms() {
        if (pieces.isEmpty()) return List.of();
        List<com.gaodynasty.gdynworld.api.physics.AirRoom> out = new ArrayList<>();
        for (Piece p : pieces) p.air.rooms(out);
        return out;
    }

    /** 绕自己 x y z 三根轴的转动惯量。 */
    public double[] inertia() {
        double i = 0.4 * mass * radius * radius;
        return new double[]{i, i, i};
    }

    /** 脚本装上的翼面。 */
    public final List<com.gaodynasty.gdynworld.api.physics.Wing> fins = new ArrayList<>(0);
    private double drag = 1;

    @Override public final double drag() {
        return drag;
    }

    @Override public final void drag(double times) {
        if (!(times >= 0 && times <= 100)) throw new IllegalArgumentException("Invalid drag");
        drag = times;
    }

    /** 盒子表重做一遍，半径、给生物站的表面跟着变。 */
    protected final void remeasure() {
        List<Colliders.Box> all = new ArrayList<>(shape.boxes());
        for (Piece p : pieces) Lattice.boxes(p.shape, p.local(), p.bender(), all);
        boxes = List.copyOf(all);
        impact=null;
        if (rayShape != shape) {
            rayShape = null;
            rayGroups = null;
        }
        double r = 0;
        for (var b : boxes) r = Math.max(r, b.local().position().length() + b.size().length() / 2);
        radius = r;
        spatialChanged();
        if (surface != null) surface.reshape(boxes);
    }

    // ---- 撞击 ----

    private final class Listener implements Handle {
        final ScriptBase owner;
        final double min;
        final Consumer<Hit> action;
        boolean on = true;

        Listener(ScriptBase owner, double min, Consumer<Hit> action) {
            this.owner = owner;
            this.min = min;
            this.action = action;
        }

        @Override public void close() {
            if (!on) return;
            on = false;
            listeners.remove(this);
            owner.disown(this);
            listening(threshold());
        }

        @Override public boolean active() {
            return on;
        }
    }

    @Override public Handle onHit(ScriptBase owner, double minImpulse, Consumer<Hit> action) {
        require();
        Backends.require(Backends.of(level), com.gaodynasty.gdynworld.api.physics.Bodies.Feature.HIT);
        var l = new Listener(owner, Math.max(1e-6, minImpulse), action);
        listeners.add(l);
        listening(threshold());
        return owner.own(l);
    }

    /** 最低的门槛，没人听是 0。 */
    public final double threshold() {
        double min = 0;
        for (var l : listeners) min = min == 0 ? l.min : Math.min(min, l.min);
        return min;
    }

    protected void listening(double threshold) {}

    protected final void hit(Hit hit) {
        if (hit.impulse() >= mass() * com.gaodynasty.gdynworld.api.physics.Bodies.IMPACT_SPEED) com.gaodynasty.gdynworld.api.physics.Bodies.IMPACT.emit(hit);
        for (var l : listeners.toArray(Listener[]::new)) {
            if (!l.on || hit.impulse() < l.min) continue;
            try {
                l.action.accept(hit);
            } catch (Throwable t) {
                com.mojang.logging.LogUtils.getLogger().error("Rigid body hit callback failed, removing it", t);
                l.close();
            }
        }
    }

    /** 脚本换了：归它的刚体没了，它登记的回调也没了。返回这个刚体要不要关。 */
    public final boolean purge(Predicate<Class<?>> stale) {
        for (var l : listeners.toArray(Listener[]::new)) if (stale.test(l.owner.getClass())) l.close();
        for (var list : List.of(feelers, hurts, eyes)) for (Ear<?> e : List.copyOf(list)) if (stale.test(e.owner.getClass())) e.close();
        return owner != null && stale.test(owner.getClass());
    }

    /** 关掉时调一次。 */
    protected final void retire() {
        closed = true;
        if (scripts != null) ScriptRuntime.bodyGone(this);
        for (var l : listeners.toArray(Listener[]::new)) l.close();
        for (var list : List.of(feelers, hurts, eyes)) for (Ear<?> e : List.copyOf(list)) e.close();
        for (Piece p : pieces) p.close();
        pieces.clear();
        pieceRevision++;
        release();
        surface(null);
        if (owner != null) {
            owner.disown(this);
            owner = null;
        }
    }
}
