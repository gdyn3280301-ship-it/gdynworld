package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.SoftBody;
import com.gaodynasty.gdynworld.api.physics.Softs;
import com.gaodynasty.gdynworld.internal.physics.soft.Lattice;
import com.gaodynasty.gdynworld.internal.physics.soft.SoftSync;
import com.gaodynasty.gdynworld.internal.physics.solver.Soft;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.Arrays;
import java.util.UUID;

/** 主线程这边的一块软东西。脚本的改动先记着，每刻末尾求解器闲着时一起交过去；位置每刻开头抄回来。 */
public final class BuiltinSoft implements SoftBody, SoftSync.Shown {
    private static int nets;
    public final int net = ++nets;
    final BuiltinWorld world;
    final Soft solver;
    private final UUID id;
    private final Lattice lattice;
    private final BlockState block;
    private final String texture, tag;
    private final CompoundTag spec = new CompoundTag();
    private final double[] points;
    private Vec3 center = Vec3.ZERO;
    private boolean in, dead, moved = true;
    /** 钉子：钉着没有、钉在谁身上（null = 世界）、在它坐标里的位置、已经交给求解器的编号（-1 = 没交）。 */
    private final boolean[] pinned;
    private final RigidBody[] on;
    private final Vec3[] hook;
    private final int[] applied;
    private final UUID[] wanted;
    // 攒到刻末的
    private float @Nullable [] force;
    private Vec3 kick = Vec3.ZERO, wind = Vec3.ZERO;
    private boolean pushed, loose;

    static BuiltinSoft of(BuiltinWorld w, Softs.Builder b) {
        var t = new CompoundTag();
        t.putDouble("mass", b.mass);
        t.putDouble("softness", b.softness);
        t.putDouble("tear", b.tear);
        t.putDouble("friction", b.friction);
        t.putDouble("damping", b.damping);
        t.putDouble("gravity", b.gravityScale);
        Lattice l = b.lattice();
        double[] p = l.points();
        var v = new Vector3d();
        for (int i = 0; i < p.length; i += 3) {
            b.orientation.transform(v.set(p[i], p[i + 1], p[i + 2]));
            p[i] = v.x + b.position.x;
            p[i + 1] = v.y + b.position.y;
            p[i + 2] = v.z + b.position.z;
        }
        // 一点不平都没有的话，竖着的布会像纸板一样立着
        var random = new java.util.Random(42);
        if (l.cloth()) for (int i = 0; i < p.length; i++) p[i] += (random.nextDouble() - 0.5) * 0.01;
        return new BuiltinSoft(w, UUID.randomUUID(), l, b.block, b.texture, b.tag, t, p);
    }

    private BuiltinSoft(BuiltinWorld w, UUID id, Lattice l, BlockState block, String texture, String tag, CompoundTag t, double[] points) {
        world = w;
        this.id = id;
        lattice = l;
        this.block = block;
        this.texture = texture;
        this.tag = tag;
        this.points = points;
        for (String k : new String[]{"mass", "softness", "tear", "friction", "damping", "gravity"}) spec.putDouble(k, t.getDouble(k));
        int n = l.size();
        pinned = new boolean[n];
        on = new RigidBody[n];
        hook = new Vec3[n];
        applied = new int[n];
        wanted = new UUID[n];
        Arrays.fill(applied, -1);
        int[] links = l.links();
        float[] mass = new float[n], give = new float[links.length / 2];
        Arrays.fill(mass, (float) (t.getDouble("mass") / n));
        Arrays.fill(give, (float) t.getDouble("softness"));
        // 布斜着拉容易变形，这样才垂得下来、皱得起来
        if (l.cloth()) for (int k = 0; k < give.length; k++) if (links[k * 2] / l.nx() != links[k * 2 + 1] / l.nx() && links[k * 2] % l.nx() != links[k * 2 + 1] % l.nx()) give[k] += 3e-3F;
        double gap = Math.min(l.sx() / (l.nx() - 1), l.sz() / (l.nz() - 1));
        if (!l.cloth()) gap = Math.min(gap, l.sy() / (l.ny() - 1));
        solver = new Soft(l.points(), mass, (float) (l.cloth() ? Math.min(0.1, gap * 0.38) : gap * 0.35), links, give, l.quads());
        solver.solid(l.cells());
        for (int i = 0; i < n; i++) solver.place(i, points[i * 3], points[i * 3 + 1], points[i * 3 + 2]);
        solver.slack = l.cloth() ? 100 : 1;
        solver.tear = (float) t.getDouble("tear");
        solver.friction = (float) t.getDouble("friction");
        solver.damping = (float) t.getDouble("damping");
        solver.gravityScale = (float) t.getDouble("gravity");
        middle();
    }

    private void middle() {
        double x = 0, y = 0, z = 0;
        for (int i = 0; i < points.length; i += 3) {
            x += points[i];
            y += points[i + 1];
            z += points[i + 2];
        }
        int n = lattice.size();
        center = new Vec3(x / n, y / n, z / n);
    }

    // ---- 刻 ----

    /** 刻开头：抄回来。坏了返回 false。 */
    boolean copy() {
        if (!in || solver.held || solver.still() && !moving) return true;
        moving = !solver.still();
        solver.positions(points);
        middle();
        moved = true;
        return Double.isFinite(center.x + center.y + center.z);
    }

    private boolean moving = true;

    /** 刻末：交过去。 */
    void apply() {
        var s = world.solver;
        boolean hold = !world.level.isPositionEntityTicking(BlockPos.containing(center));
        for (int i = 0; i < pinned.length; i++) {
            if (!pinned[i]) {
                if (applied[i] >= 0) solver.unpin(i);
                applied[i] = -1;
                continue;
            }
            if (wanted[i] != null) {   // 读档时那个刚体可能还没好
                on[i] = com.gaodynasty.gdynworld.api.physics.Bodies.find(world.level, wanted[i]);
                if (on[i] == null) pinned[i] = false;
                wanted[i] = null;
            }
            if (on[i] == null) {
                if (applied[i] == 0) continue;
                solver.place(i, hook[i].x, hook[i].y, hook[i].z);
                solver.pin(s, i, 0);
                applied[i] = 0;
                continue;
            }
            var b = (BuiltinBody) on[i];
            if (!b.active()) {
                pinned[i] = false;
                on[i] = null;
                solver.unpin(i);
                applied[i] = -1;
            } else if (b.index == 0) {
                hold = true;
                applied[i] = -1;
            } else if (applied[i] != b.index) {
                Vec3 p = b.pose().world(hook[i]);
                solver.place(i, p.x, p.y, p.z);
                solver.pin(s, i, b.index);
                applied[i] = b.index;
            }
        }
        solver.held = hold;
        if (!in) s.add(solver);
        in = true;
        if (loose) solver.unload();
        loose = pushed;
        if (pushed) {
            for (int i = 0; i < pinned.length; i++) if (force[i * 3] != 0 || force[i * 3 + 1] != 0 || force[i * 3 + 2] != 0) solver.push(i, force[i * 3], force[i * 3 + 1], force[i * 3 + 2]);
            Arrays.fill(force, 0);
            pushed = false;
        }
        if (kick != Vec3.ZERO) {
            for (int i = 0; i < pinned.length; i++) if (!pinned[i]) solver.kick(i, kick.x, kick.y, kick.z);
            kick = Vec3.ZERO;
        }
        if (solver.windX != wind.x || solver.windY != wind.y || solver.windZ != wind.z) {
            solver.windX = wind.x;
            solver.windY = wind.y;
            solver.windZ = wind.z;
            solver.wake();
        }
    }

    boolean busy() {
        return in && !solver.held && !solver.still();
    }

    // ---- 脚本 ----

    @Override public UUID id() {
        return id;
    }

    @Override public String tag() {
        return tag;
    }

    @Override public int size() {
        return lattice.size();
    }

    @Override public Vec3 point(int i) {
        return new Vec3(points[i * 3], points[i * 3 + 1], points[i * 3 + 2]);
    }

    @Override public Vec3 center() {
        return center;
    }

    @Override public int nearest(Vec3 at) {
        int best = 0;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < lattice.size(); i++) {
            double d = at.distanceToSqr(points[i * 3], points[i * 3 + 1], points[i * 3 + 2]);
            if (d >= least) continue;
            least = d;
            best = i;
        }
        return best;
    }

    @Override public int[] edge(Direction side) {
        return lattice.edge(side);
    }

    @Override public void pin(int i, @Nullable RigidBody body) {
        world.thread();
        if (body != null && !(body instanceof BuiltinBody && body.active())) throw new IllegalArgumentException("Expected an active rigid body");
        pinned[i] = true;
        on[i] = body;
        wanted[i] = null;
        hook[i] = body == null ? point(i) : body.pose().local(point(i));
        applied[i] = -1;
        dirty();
    }

    @Override public void unpin(int i) {
        world.thread();
        pinned[i] = false;
        on[i] = null;
        wanted[i] = null;
        dirty();
    }

    @Override public boolean pinned(int i) {
        return pinned[i];
    }

    @Override public void push(Vec3 f) {
        Vec3 each = f.scale(1.0 / size());
        for (int i = 0; i < size(); i++) push(i, each);
    }

    @Override public void push(int i, Vec3 f) {
        if (force == null) force = new float[size() * 3];
        force[i * 3] += (float) f.x;
        force[i * 3 + 1] += (float) f.y;
        force[i * 3 + 2] += (float) f.z;
        pushed = true;
    }

    @Override public void kick(Vec3 velocity) {
        kick = kick.add(velocity);
    }

    @Override public void wind(Vec3 speed) {
        wind = speed;
    }

    @Override public double stretch() {
        return solver.stretch;
    }

    @Override public int torn() {
        return solver.rips;
    }

    @Override public boolean asleep() {
        return in && solver.still();
    }

    @Override public boolean active() {
        return !dead;
    }

    @Override public void close() {
        if (dead) return;
        world.thread();
        dead = true;
        world.removed(this);
    }

    private void dirty() {
        if (!tag.isEmpty()) world.changed();
    }

    // ---- 同步 ----

    @Override public int net() {
        return net;
    }

    @Override public Lattice lattice() {
        return lattice;
    }

    @Override public BlockState block() {
        return block;
    }

    @Override public String texture() {
        return texture;
    }

    @Override public double[] points() {
        return points;
    }

    @Override public boolean[] holes() {
        boolean[] out = new boolean[lattice.quads().length / 4];
        for (int i = 0; i < out.length; i++) out[i] = solver.torn(i);
        return out;
    }

    @Override public boolean takeMoved() {
        boolean m = moved;
        moved = false;
        return m;
    }

    // ---- 存档 ----

    CompoundTag save() {
        var t = spec.copy();
        t.putUUID("id", id);
        t.putString("tag", tag);
        t.putString("texture", texture);
        t.put("block", NbtUtils.writeBlockState(block));
        t.putIntArray("count", new int[]{lattice.nx(), lattice.ny(), lattice.nz()});
        t.putFloat("sx", lattice.sx());
        t.putFloat("sy", lattice.sy());
        t.putFloat("sz", lattice.sz());
        t.putLongArray("points", Arrays.stream(points).mapToLong(Double::doubleToLongBits).toArray());
        int[] cut = solver.cuts();
        if (cut.length > 0) t.putIntArray("cuts", cut);
        var pins = new ListTag();
        for (int i = 0; i < pinned.length; i++) {
            if (!pinned[i]) continue;
            UUID to = wanted[i] != null ? wanted[i] : on[i] == null ? null : on[i].id();
            var p = new CompoundTag();
            p.putInt("point", i);
            if (to != null) p.putUUID("body", to);
            BodySaves.vec(p, "at", hook[i]);
            pins.add(p);
        }
        t.put("pins", pins);
        return t;
    }

    static BuiltinSoft load(BuiltinWorld w, CompoundTag t, HolderGetter<Block> blocks) {
        int[] c = t.getIntArray("count");
        var l = new Lattice(c[0], c[1], c[2], t.getFloat("sx"), t.getFloat("sy"), t.getFloat("sz"));
        double[] p = Arrays.stream(t.getLongArray("points")).mapToDouble(Double::longBitsToDouble).toArray();
        if (p.length != l.size() * 3) throw new IllegalArgumentException("Expected " + l.size() * 3 + " numbers, got " + p.length);
        var s = new BuiltinSoft(w, t.getUUID("id"), l, NbtUtils.readBlockState(blocks, t.getCompound("block")), t.getString("texture"), t.getString("tag"), t, p);
        for (int k : t.getIntArray("cuts")) s.solver.cut(k);
        for (Tag raw : t.getList("pins", Tag.TAG_COMPOUND)) {
            var q = (CompoundTag) raw;
            int i = q.getInt("point");
            s.pinned[i] = true;
            s.hook[i] = BodySaves.vec(q, "at");
            if (q.hasUUID("body")) s.wanted[i] = q.getUUID("body");
        }
        return s;
    }

    void bad() {
        LogUtils.getLogger().error("Soft body {} got a non-finite state, removing it", id);
        close();
    }
}
