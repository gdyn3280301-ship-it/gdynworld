package com.gaodynasty.gdynworld.internal.physics.builtin;

import net.minecraft.world.level.block.Block;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.Forms;
import com.gaodynasty.gdynworld.internal.physics.solver.Shape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniondc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 内置引擎的刚体。读的是这一刻开头抄出来的数，改动排队到交出下一步之前做。 */
final class BuiltinBody extends BodyBase {
    final BuiltinWorld world;
    BodyGrid.Entry spatial;

    private double centerOffset;
    @Override protected void spatialChanged() {
        // Blast distance is measured from the moving centre of mass minus half the hull radius.
        if (spatial!=null) world.grid.update(this,x,z,Math.max(radius,centerOffset+radius*0.5));
    }
    // Trailing members can still be behind the exit plane when the leading member crosses.
    int arrivalDoor;

    ScriptBase transferOwner() { return owner; }
    final float friction, restitution, gravityScale;
    /** 求解器的形状，和质心相对形状原点的位置。 */
    Shape solid;
    /** 每个盒子的质量，null 是按体积分。 */
    double @Nullable [] masses;
    private double boxMass;
    double cx, cy, cz;
    /** 身上的方块或零件变了，交出下一步之前重建形状。 */
    boolean reshape;
    /** 求解器里的编号，0 = 不在里面（还没放进去，或者区块没加载）。 */
    int index;
    boolean frozen, sleeping;
    final List<BuiltinJoint> joints = new ArrayList<>(0);
    final List<BuiltinWheel> wheels = new ArrayList<>(0);
    /** 上次备好地形的范围。 */
    long ground = Long.MIN_VALUE;
    // 这一刻的力，和上一刻的（不变的力不叫醒睡着的）
    double fx, fy, fz, tx, ty, tz, lx, ly, lz, ltx, lty, ltz;
    double listen;
    @Nullable Strain strain;
    final com.gaodynasty.gdynworld.internal.physics.air.Buoyancy air = new com.gaodynasty.gdynworld.internal.physics.air.Buoyancy(this);
    /** 求解器里的质量是自己的几倍，多的是灌进来的水。 */
    private double heavier = 1;
    private boolean floats;
    /** 一半在传送门那边。 */
    Halves.@Nullable Half half;

    BuiltinBody(BuiltinWorld world, UUID id, @Nullable ScriptBase owner, Colliders.Shape shape, double mass, String tag,
                @Nullable BlockState block, @Nullable ScriptModel model, double friction, double restitution, double gravityScale, double @Nullable [] masses) {
        super(id, owner, world.level, shape, mass, tag, block, model);
        this.world = world;
        this.masses = masses;
        this.friction = (float) friction;
        this.restitution = (float) restitution;
        this.gravityScale = (float) gravityScale;
        boxMass = shape.boxes().isEmpty() ? 0 : mass;
        if (!shape.boxes().isEmpty()) form();
    }

    /** 盒子加方块，拼出求解器的形状。什么都没剩下返回 false。 */
    private boolean bentCollision, geometryDirty;

    // A bent unit cell keeps its original mass. Do not expand an entire large ship into
    // individual boxes, or detach a material cell from the pressure solver's grid.
    private static boolean bendable(com.gaodynasty.gdynworld.internal.physics.space.Piece piece) {
        return piece.dents.length!=0 && piece.bender()!=null && piece.size()<=128
                && piece.shape.loose.isEmpty() && piece.shape.grid.cells()>0;
    }

    private boolean bentGrid(Shape target,com.gaodynasty.gdynworld.internal.physics.space.Piece piece) {
        if (!bendable(piece)) return false;
        var grid = piece.shape.grid;
        int[] cells = piece.shape.strongCells();
        if (cells.length != grid.cells()*3) return false;
        for (int k=0;k<cells.length;k+=3) {
            int x=cells[k], y=cells[k+1], z=cells[k+2];
            if (!grid.solid(x,y,z) || grid.hasBearing(x,y,z)) return false;
        }
        var bend = piece.bender();
        for (int k=0;k<cells.length;k+=3) {
            int x=cells[k], y=cells[k+1], z=cells[k+2];
            var cell = new net.minecraft.core.BlockPos(x,y,z);
            var skin = com.gaodynasty.gdynworld.internal.physics.backend.Surfaces.skin(piece.get(cell));
            bend.boxes(new net.minecraft.world.phys.AABB(cell),(box,local) -> {
                var pose = piece.local().then(local);
                var center = pose.position();
                target.add(center.x,center.y,center.z,.5,.5,.5,Forms.turn(pose),grid.mass(x,y,z)).skin(skin);
            });
        }
        return true;
    }

    private boolean form() {
        bentCollision = false;
        geometryDirty = false;
        solid = null;
        if (boxMass <= 0 && pieces().stream().allMatch(p -> p.shape.empty())) return false;
        Shape s = Shape.compound();
        double[] each = masses != null ? masses : Forms.split(shape.boxes(), boxMass);
        for (int i = 0; i < each.length; i++) Forms.add(s, shape.boxes().get(i), each[i]);
        for (var piece : pieces()) {
            if (bentGrid(s,piece)) {
                bentCollision = true;
                continue;
            }
            var l = piece.local();
            float[] r = Forms.turn(l);
            for (var one : piece.shape.loose.values()) {
                if (one.hull() != null) {
                    var center = l.world(one.center());
                    s.add(center.x,center.y,center.z,one.hull().form,r,one.mass()).skin(one.skin());
                    continue;
                }
                double v = 0;
                for (var b : one.boxes()) v += b.getXsize() * b.getYsize() * b.getZsize();
                for (var b : one.boxes()) {
                    var p = l.world(b.getCenter());
                    double x = b.getXsize(), y = b.getYsize(), z = b.getZsize();
                    s.add(p.x, p.y, p.z, x / 2, y / 2, z / 2, r, one.mass() * x * y * z / v).skin(one.skin());
                }
            }
            if (piece.shape.grid.cells() > 0) s.grid(piece.shape.grid, l.position().x, l.position().y, l.position().z, r);
        }
        solid = s.seal();
        double[] c = solid.centerOfMass();
        cx = c[0];
        cy = c[1];
        cz = c[2];
        centerOffset = Math.sqrt(cx*cx+cy*cy+cz*cz);
        spatialChanged();
        mass = pieces().stream().allMatch(p -> p.shape.empty()) ? boxMass : solid.mass();
        return true;
    }

    @Override public void blocksChanged() {
        reshape = true;
        world.changed();
    }

    /** 求解器闲着时调：把方块的变化算进形状。东西在世界里不动，只是质心和重量变了。 */
    void settle(boolean forced) {
        reshape = false;
        boolean any = settlePieces();
        if (still) {
            stay();
            return;
        }
        if (frozen) for (var p : pieces()) p.sleep();
        if (!any && !forced && !geometryDirty) return;
        world.halves.drop(this);
        double x = cx, y = cy, z = cz;
        if (!form()) {   // 方块挖光了
            close();
            return;
        }
        Vec3 d = new Vec3(cx - x, cy - y, cz - z);
        if (index != 0) world.solver.reshape(index, solid);
        heavier = 1;
        linear = linear.add(spin.cross(pose().rotate(d)));
        for (var j : joints) j.shift(this, d);
        ground = Long.MIN_VALUE;
        remeasure();
    }

    /** 钉着的：方块变了就换个新的摆上，只剩火把、红石这种没碰撞的也留着。 */
    private void stay() {
        if (pieces().isEmpty() && shape.boxes().isEmpty()) {
            close();
            return;
        }
        boolean had = form();
        if (!had) centerOffset = cx = cy = cz = 0;
        remeasure();
        if (frozen) return;
        if (index == 0) insert();
        else if (had) world.solver.reshape(index, solid);
        else extract();
    }

    /** 弯了：给生物站的表面跟着变。 */
    void measure() {
        if (bentCollision || pieces().stream().anyMatch(BuiltinBody::bendable)) {
            geometryDirty = true;
            blocksChanged();
        }
        remeasure();
    }

    void still(boolean on) {
        still = on;
    }

    /** 刚造好，还没进求解器。 */
    void ready() {
        settlePieces();
        if (!form() && !still) throw new IllegalArgumentException("A body needs at least one solid block or box");
        remeasure();
        reshape = false;
    }

    @Override public void inheritMotion(BodyBase child) {
        if (!(child instanceof BuiltinBody fragment) || fragment.world!=world || !fragment.active()) return;
        // The centroid of hulls, thin blocks or attached components need not be a cell center.
        Vec3 v=velocityAt(fragment.center());
        if (v.distanceToSqr(fragment.velocity())>1e-18) fragment.velocity(v,spin);
        if (!still && !fragment.still) world.splitMotion.link(this,fragment);
    }

    @Override public double indent(String part,Vec3 point,Vec3 push,double radius,double depth,double minimum) {
        return indentBox(part,point,push,radius,depth,minimum);
    }

    @Override public double compress(String part,net.minecraft.core.Direction face,double distance,double minimum) {
        return compressBox(part,face,distance,minimum);
    }

    @Override protected void reform(Colliders.Shape shape, double @Nullable [] masses) {
        this.masses = masses;
        boxMass = 0;
        if (masses != null) for (double m : masses) boxMass += m;
        world.later(() -> {
            if (active()) settle(true);
        });
    }

    @Override protected double @Nullable [] boxMasses() {
        return masses;
    }

    double[] eachMass() {
        return masses != null ? masses : Forms.split(shape.boxes(), boxMass);
    }

    @Override protected double boxMass() {
        return boxMass;
    }

    @Override protected void material(Bodies.Builder spec) {
        spec.material(friction, restitution).gravityScale(gravityScale).group(groups()).ignore(ignores());
    }

    static BuiltinBody of(BuiltinWorld world, Bodies.Builder b) {
        var body = new BuiltinBody(world, UUID.randomUUID(), b.tag.isEmpty() ? b.owner : null, b.shape, b.mass, b.tag, b.block, b.model,
                b.friction, b.restitution, b.gravityScale, b.masses);
        body.still = b.still;
        var q = b.orientation;
        var s = com.gaodynasty.gdynworld.internal.physics.backend.BodySpec.of(b);
        body.parts(b.parts, s.looks, s.digs);
        body.building(b.closed, s.areas);
        body.holds(s.holds, s.tacks);
        body.groups(b.groups, b.ignores);
        body.state(b.position.x, b.position.y, b.position.z, q.x, q.y, q.z, q.w, b.velocity, b.spin);
        for (var e : b.blocks) {
            var piece = body.piece(e.local(), e.on());
            piece.shape.decorative = b.decorative;
            // 先摆好再通知邻居，不然火把会因为墙还没放而掉
            e.cells().forEach((c, state) -> piece.level().setBlock(piece.at(c), state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));
            for (var c : e.cells().keySet()) piece.support(c);
        }
        body.strength(b.strength);
        try {
            body.ready();
        } catch (IllegalArgumentException e) {
            for (var p : body.pieces()) p.close();
            throw e;
        }
        // 成了物体再让方块互相知道：红石旁边的 TNT 会马上点着没掉，只剩它的话物体下一刻自己消失
        for (var e : b.blocks) {
            var piece = body.piece(e.local(), e.on());
            for (var c : e.cells().keySet()) piece.level().blockUpdated(piece.at(c), piece.get(c).getBlock());
        }
        return body;
    }

    void state(double x, double y, double z, double qx, double qy, double qz, double qw, Vec3 v, Vec3 w) {
        pose(x, y, z, qx, qy, qz, qw);
        linear = v;
        spin = w;
    }

    // ---- 和求解器来回抄 ----

    void insert() {
        if (solid == null) return;
        Vec3 c = center();
        index = still ? world.solver.addStatic(solid, c.x, c.y, c.z) : world.solver.add(solid, c.x, c.y, c.z);
        heavier = 1;
        world.solver.setPose(index, c.x, c.y, c.z, (float) qx, (float) qy, (float) qz, (float) qw);
        world.solver.setVelocity(index, linear.x, linear.y, linear.z, spin.x, spin.y, spin.z);
        world.solver.material(index, friction, restitution);
        world.solver.gravityScale(index, gravityScale);
        filtered();
        world.at(index, this);
        ground = Long.MIN_VALUE;
        sleeping = still;
        lx = ly = lz = ltx = lty = ltz = 0;
        for (var w : wheels) w.insert();
    }

    @Override public double[] inertia() {
        if (solid == null) return super.inertia();
        return solid.inertia.clone();
    }

    /** 水和气囊的力。睡着了、水没动，就用上次算的。 */
    void drift(int tick) {
        for (var p : pieces()) p.air.refresh(tick, world.leaks::add);
        if (!sleeping || (tick + net) % 20 == 0 || air.busy()) {
            boolean shows = !sleeping && (strength() > 0 && (!pieces().isEmpty() || !holds.isEmpty()) || probing > 0);
            air.edit = Bodies.AIR_FORCE.listened() || Bodies.WATER_FORCE.listened() ? this::edit : null;
            edited = presses.size();
            floats = air.compute(shows ? this::press : null);
            if (air.waterImpulse > 0)
                world.waterHits.add(new Hit(this, null, air.waterPoint, new Vec3(0,1,0), air.waterImpulse));
            double want = (mass + air.ballast) / mass;
            if (Math.abs(want / heavier - 1) > 0.003 || want == 1 && heavier != 1) {
                world.solver.ballast(index, want / heavier);
                if (half != null) world.solver.ballast(half.twin, want / heavier);
                heavier = want;
                if (sleeping) world.solver.wake(index);
            }
        }
        if (floats) force(air.fx, air.fy, air.fz, air.tx, air.ty, air.tz);
    }

    /** 从第几条开始是还没问过脚本的。 */
    private int edited;

    private void edit(int which, double[] v) {
        var signal = which == 0 ? Bodies.WATER_FORCE : Bodies.AIR_FORCE;
        if (signal.listened()) {
            Vec3 was = new Vec3(v[0], v[1], v[2]);
            signal.emit(new com.gaodynasty.gdynworld.api.physics.Forcing(this, v));
            Vec3 now = new Vec3(v[0], v[1], v[2]);
            if (!now.equals(was)) {
                // 结构里传的也按同样的倍数变，剩下对不上的算推在质心
                double k = was.lengthSqr() > 1e-9 ? Math.clamp(now.dot(was) / was.lengthSqr(), 0, 100) : 1;
                for (int i = edited; i < presses.size(); i++) presses.get(i)[1] = presses.get(i)[1].scale(k);
                Vec3 rest = now.subtract(was.scale(k));
                if (presses.size() > edited && rest.lengthSqr() > 1e-9) press(center(), rest);
            }
        }
        edited = presses.size();
    }

    /** 还要替脚本记几刻受力。 */
    int probing;
    java.util.List<Load> seen = List.of();

    @Override public java.util.List<Load> loads() {
        require();
        // 一直睡着的从来没记过，叫醒一次记下来
        if (sleeping && probing == 0) world.later(() -> {
            if (index != 0) world.solver.wake(index);
        });
        probing = 40;
        return seen;
    }

    @Override public void forceAt(Vec3 at, Vec3 f) {
        super.forceAt(at, f);
        if (!sleeping) press(at, f);
    }

    @Override protected void filtered() {
        world.later(() -> {
            if (index != 0) world.solver.filter(index, world.bits(groups()), world.bits(ignores()));
            if (half != null) world.solver.filter(half.twin, world.bits(groups()), world.bits(ignores()));
        });
    }

    double heavier() {
        return heavier;
    }

    @Override public com.gaodynasty.gdynworld.internal.portal.Fold fold() {
        return half == null ? null : half.fold();
    }

    @Override public boolean halves() {
        return half != null;
    }

    /** 挪到了门的另一边：站人的表面重新摆，不能一路扫过去。 */
    void jumped() {
        lift();
    }

    void extract() {
        world.halves.drop(this);
        strain = null;
        for (var w : wheels) w.lost();
        world.at(index, null);
        world.solver.remove(index);
        index = 0;
    }

    /** 返回 false：算飞了，不能要。 */
    boolean copy(double[] p, float[] f) {
        boolean asleep = world.solver.asleep(index);
        if (asleep && sleeping) return true;
        world.solver.position(index, p);
        world.solver.rotation(index, f);
        double a = f[0], b = f[1], c = f[2], w = f[3];
        // 形状原点 = 质心 - R·偏移
        double ox = 2 * (b * cz - c * cy), oy = 2 * (c * cx - a * cz), oz = 2 * (a * cy - b * cx);
        double x = p[0] - (cx + w * ox + b * oz - c * oy), y = p[1] - (cy + w * oy + c * ox - a * oz), z = p[2] - (cz + w * oz + a * oy - b * ox);
        world.solver.velocity(index, f);
        if (!Double.isFinite(x + y + z + a + b + c + w + f[0] + f[1] + f[2] + f[3] + f[4] + f[5])) return false;
        // 睡着的那一刻也要发一次最后的位置
        pose(x, y, z, a, b, c, w);
        linear = asleep ? Vec3.ZERO : new Vec3(f[0], f[1], f[2]);
        spin = asleep ? Vec3.ZERO : new Vec3(f[3], f[4], f[5]);
        sleeping = asleep;
        return true;
    }

    // ---- 接口 ----

    @Override public Vec3 center() {
        return cx == 0 && cy == 0 && cz == 0 ? position() : pose().world(new Vec3(cx, cy, cz));
    }

    @Override public double gravity() {
        return -world.solver.gravity * gravityScale;
    }

    @Override public boolean asleep() {
        return sleeping;
    }

    @Override public boolean simulated() {
        return !closed && !frozen;
    }

    @Override public void push(Vec3 j) {
        require();
        if (still) return;
        if (!Double.isFinite(j.lengthSqr())) throw new IllegalArgumentException("Invalid impulse");
        if (frozen) {
            linear = linear.add(j.scale(1 / mass));
            return;
        }
        world.later(() -> {
            if (index != 0) {
                world.solver.position(index, world.p3);
                world.solver.impulse(index, j.x, j.y, j.z, world.p3[0], world.p3[1], world.p3[2]);
            }
        });
    }

    @Override public float loose() {
        return joints.isEmpty() && wheels.isEmpty() && !still && !frozen ? (float) mass() : 0;
    }

    @Override public void pushAt(Vec3 at, Vec3 j) {
        require();
        if (still) return;
        if (!Double.isFinite(j.lengthSqr() + at.lengthSqr())) throw new IllegalArgumentException("Invalid impulse");
        if (frozen) {
            push(j);
            return;
        }
        // 记相对质心的偏移：排队期间物体又走了一刻
        Vec3 arm = at.subtract(center());
        press(at, j.scale(1 / DT));
        world.later(() -> {
            if (index != 0) {
                world.solver.position(index, world.p3);
                world.solver.impulse(index, j.x, j.y, j.z, world.p3[0] + arm.x, world.p3[1] + arm.y, world.p3[2] + arm.z);
            }
        });
    }

    @Override public void velocity(Vec3 v, Vec3 w) {
        require();
        if (still) return;
        if (!Double.isFinite(v.lengthSqr() + w.lengthSqr())) throw new IllegalArgumentException("Invalid velocity");
        linear = v;
        spin = w;
        world.later(() -> {
            if (index == 0) return;
            world.solver.setVelocity(index, v.x, v.y, v.z, w.x, w.y, w.z);
            world.halves.speed(this, v, w);
        });
    }

    @Override public void teleport(Vec3 at, Quaterniondc q) {
        require();
        if (!(at.lengthSqr() < 4e15) || !(q.lengthSquared() > 1e-12) || !q.isFinite()) throw new IllegalArgumentException("Invalid pose");
        double n = 1 / Math.sqrt(q.lengthSquared());
        pose(at.x, at.y, at.z, q.x() * n, q.y() * n, q.z() * n, q.w() * n);
        sleeping = still;
        Vec3 c = center();
        var p = pose();
        world.later(() -> {
            world.halves.drop(this);
            if (index != 0) world.solver.setPose(index, c.x, c.y, c.z, (float) p.x(), (float) p.y(), (float) p.z(), (float) p.w());
            ground = Long.MIN_VALUE;
        });
    }

    @Override public void force(double x, double y, double z, double a, double b, double c) {
        if (still) return;
        fx += x; fy += y; fz += z;
        tx += a; ty += b; tz += c;
    }

    /** 这一刻在哪些地方受了力，算结构撑不撑得住用：位置相对质心，都是物体自己的方向。 */
    final List<Vec3[]> presses = new ArrayList<>(0);

    void press(Vec3 at, Vec3 f) {
        if (still) return;
        if (strain == null) {
            if (pieces().isEmpty() && holds.isEmpty() && probing == 0) return;
            strain = new Strain();
        }
        var back = pose().rotation().conjugate();
        var r = back.transform(new org.joml.Vector3d(at.x - center().x, at.y - center().y, at.z - center().z));
        var g = back.transform(new org.joml.Vector3d(f.x, f.y, f.z));
        presses.add(new Vec3[]{new Vec3(r.x, r.y, r.z), new Vec3(g.x, g.y, g.z)});
    }

    @Override public void stir() {
        if (sleeping && !still) world.later(() -> {
            if (index != 0) world.solver.wake(index);
        });
    }

    /** 这一刻挨了一下重的，睡着也要算受力。 */
    boolean knocked;

    /** 硬碰硬只有百分之一秒左右，比一刻短得多，所以吃的力比平均到一刻的大。 */
    private static final double SHARP = 5;

    @Override public void knock(Vec3 at, Vec3 impulse) {
        if (still) return;
        pushAt(at, impulse);
        press(at, impulse.scale((SHARP - 1) / DT));
        knocked = true;
    }

    @Override public double stress() {
        Strain current = strain;
        return current == null ? 0 : current.peak.use();
    }

    @Override public @Nullable Vec3 weakest() {
        Strain current = strain;
        Vec3 local = current == null ? null : current.peak.worst();
        return local == null ? null : pose().world(local);
    }

    /** 过载断开。断的时候方块又变过了就算了，下一刻重新算。 */
    void snap(Strain.Break b) {
        if (!active() || b.piece().closed() || b.piece().body() != this || b.piece().shape.version != b.version()) return;
        var cells = new it.unimi.dsi.fastutil.longs.LongArrayList(b.cells().size());
        for (var c : b.cells()) cells.add(c.asLong());
        if (b.piece().sliding(cells)) return;
        if (Bodies.denied(new com.gaodynasty.gdynworld.api.physics.Breaking(com.gaodynasty.gdynworld.api.physics.Breaking.Kind.BLOCKS, this, "", null, pose().world(b.at())))) return;
        sever(b.piece(), cells, pose().world(b.at()), true);
    }

    @Override protected void listening(double threshold) {
        listen = threshold;
    }

    void report(Hit h) {
        hit(h);
    }

    @Override public void close() {
        if (closed) return;
        thread();
        List<BuiltinJoint> lost = new ArrayList<>(0);
        for (var j : joints.toArray(BuiltinJoint[]::new)) {
            if (j.b == this && j.a.active() && world.alive()) lost.add(j);
            j.close();
        }
        for (var w : wheels.toArray(BuiltinWheel[]::new)) w.close();
        retire();
        world.removed(this);
        for (var j : lost) j.lost();
    }

}
