package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Decor;
import com.gaodynasty.gdynworld.api.script.client.ClientDecor;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.physics.DecorSync;
import com.gaodynasty.gdynworld.internal.physics.Forms;
import com.gaodynasty.gdynworld.internal.physics.builtin.Terrain;
import com.gaodynasty.gdynworld.internal.physics.solver.Crew;
import com.gaodynasty.gdynworld.internal.physics.solver.Joint;
import com.gaodynasty.gdynworld.internal.physics.solver.Shape;
import com.gaodynasty.gdynworld.internal.physics.solver.World;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 装饰物体：这台客户端自己的一个求解器，只有碎块、断肢，加上附近的方块和船。和服务端的刚体没有来往。
 * 在后台算，晚一刻显示；没有东西时整个丢掉，不占内存。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class DecorWorld {
    private static final int STEPS = 3;
    private static final float DT = 0.05F / STEPS;
    /** 分组的位，1、2 是求解器自己的。 */
    private static final int PLAIN = 4, PILE = 8, DECK = 16;
    private static final double WATER = 0.95;

    private static final class Piece implements ClientDecor.Piece {
        final Decor what;
        final ClientDecor.@Nullable Painter painter;
        final Shape shape;
        /** 质心在物体坐标里的位置。 */
        final Vec3 middle;
        final double radius;
        boolean remoteDebris;
        int index, left;
        boolean asleep;
        Colliders.Pose last, now;
        Vec3 velocity;

        Piece(Decor what, Colliders.Pose at, ClientDecor.@Nullable Painter painter) {
            this.what = what;
            this.painter = painter;
            last = now = at;
            velocity = what.velocity;
            left = what.life;
            Shape s = Shape.compound();
            var boxes = what.shape.boxes();
            double[] each = Forms.split(boxes, what.mass);
            for (int i = 0; i < each.length; i++) Forms.add(s, boxes.get(i), each[i]);
            shape = s.seal();
            double[] c = shape.centerOfMass();
            middle = new Vec3(c[0], c[1], c[2]);
            double r = 0;
            for (var b : boxes) r = Math.max(r, b.local().position().subtract(middle).length() + b.size().length() / 2);
            radius = r;
        }

        Vec3 center() {
            return now.world(middle);
        }

        @Override public boolean active() { return left > 0; }
        @Override public Colliders.Pose pose(float partial) { return last == now ? now : last.interpolate(now, partial); }
        @Override public Vec3 velocity() { return velocity; }
        @Override public boolean asleep() { return asleep; }
        @Override public void remove() { left = 0; }
        Colliders.Pose held;

        @Override public void place(Colliders.Pose pose) {
            if (!active()) return;
            if (held == null) LATER.add(() -> {
                if (index != 0) solver.remove(index);
                index = 0;
            });
            held = pose;
        }

        @Override public void push(Vec3 j, Vec3 at) {
            if (!active()) return;
            LATER.add(() -> {
                if (index != 0) solver.impulse(index, j.x, j.y, j.z, at.x, at.y, at.z);
            });
        }
    }

    /** 一艘船在这边的影子：不动的物体，每步按它的速度带着走。 */
    private static final class Deck {
        final ClientBodies.Entry body;
        final int version;
        final Vec3 middle;
        int index;
        Colliders.Pose from, to;
        boolean still;

        Deck(ClientBodies.Entry body) {
            this.body = body;
            version = body.version;
            Shape s = Forms.shape(body.boxes());
            double[] c = s.centerOfMass();
            middle = new Vec3(c[0], c[1], c[2]);
            from = to = body.now;
            Vec3 at = to.world(middle);
            index = solver.addStatic(s, at.x, at.y, at.z);
            solver.filter(index, DECK, 0);
            place(1, new float[6]);
        }

        void place(double t, float[] speed) {
            var p = t >= 1 ? to : from.interpolate(to, t);
            Vec3 at = p.world(middle);
            solver.drive(index, at.x, at.y, at.z, (float) p.x(), (float) p.y(), (float) p.z(), (float) p.w(), speed);
        }

        /** 这一刻走了多少换成速度。 */
        float[] speed() {
            Vec3 v = to.world(middle).subtract(from.world(middle)).scale(20);
            var q = to.rotation().mul(from.rotation().conjugate());
            if (q.w < 0) q.set(-q.x, -q.y, -q.z, -q.w);
            double s = Math.sqrt(q.x * q.x + q.y * q.y + q.z * q.z), k = s < 1e-9 ? 0 : 2 * Math.atan2(s, q.w) / s * 20;
            return new float[]{(float) v.x, (float) v.y, (float) v.z, (float) (q.x * k), (float) (q.y * k), (float) (q.z * k)};
        }
    }

    private static @Nullable ClientLevel level;
    private static World solver;
    private static Terrain terrain;
    private static final ArrayDeque<Piece> PIECES = new ArrayDeque<>();
    private static final List<Deck> DECKS = new ArrayList<>();
    /** 求解器在后台算着，要改它的都等下一刻。 */
    private static final List<Runnable> LATER = new ArrayList<>();
    private static @Nullable CompletableFuture<Void> job;
    private static int ticks;
    /** 泡在水里的受的力：编号，每步的力 3、力矩 3。 */
    private static int[] wet = new int[16];
    private static double[] lift = new double[16 * 6];
    private static int wets;
    /** 平均每刻算多少毫秒，和出过几次错。 */
    public static volatile double ms;
    private static int failures;

    private DecorWorld() {}

    public static int count() {
        return PIECES.size();
    }

    public static int awake() {
        int n = 0;
        for (Piece p : PIECES) if (!p.asleep) n++;
        return n;
    }

    /** 最低的一块的中心多高，测试用。 */
    public static double lowest() {
        double y = Double.MAX_VALUE;
        for (Piece p : PIECES) y = Math.min(y, p.center().y);
        return y;
    }

    public static void receive(DecorSync.Payload p) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().location().equals(p.dimension())) return;
        use(mc.level);
        int cap=GdynClientConfig.decor();
        if (cap<=0 || failures>3) return;
        boolean budget=GdynClientConfig.debrisAdmission();
        Vec3 eye=mc.gameRenderer.getMainCamera().getPosition();
        for (var o:p.list()) {
            var d=o.what();
            if (!budget || d.block==null || d.model!=null || !d.item.isEmpty() || d.shape.boxes().size()!=1) {
                spawn(d,o.at(),null);
                continue;
            }
            boolean near=o.at().position().distanceToSqr(eye)<=24*24;
            if (nearby.size()+distant.size()>=Math.min(512,cap)) {
                if (!near || distant.isEmpty()) continue;
                distant.removeFirst();
            }
            (near ? nearby : distant).addLast(new Pending(o,ticks));
        }
        admit();
    }

    // Network decoration has no script handles or constraints. Do not delay scripted
    // pieces: join/place/push must retain their original ordering in LATER.
    private record Pending(DecorSync.One one,int born) {}
    private static final ArrayDeque<Pending> nearby=new ArrayDeque<>(), distant=new ArrayDeque<>();
    private static int admitted;

    private static void admit() {
        if (nearby.isEmpty() && distant.isEmpty()) return;
        int cap=GdynClientConfig.decor();
        int quota=GdynClientConfig.debrisAdmission() ? (ms>8 ? 32 : ms>4 ? 64 : 96) : Integer.MAX_VALUE;
        if (cap<=0 || failures>3) {
            nearby.clear();
            distant.clear();
            return;
        }
        // Evict only other network debris under burst pressure. A scripted ragdoll
        // must never lose an individual limb to make room for an explosion.
        int free=cap-PIECES.size();
        int need=Math.min(quota-admitted,nearby.size()+distant.size())-free;
        if (need>0 && admitted<quota) {
            for (var it=PIECES.iterator(); it.hasNext() && need>0;) {
                var p=it.next();
                if (p.remoteDebris && p.index!=0 && (p.asleep || p.left<=10)) {
                    it.remove();
                    drop(p);
                    --need;
                }
            }
        }
        while (admitted<quota && (!nearby.isEmpty() || !distant.isEmpty())) {
            boolean near=!nearby.isEmpty();
            Pending pending=(near ? nearby : distant).removeFirst();
            int age=ticks-pending.born();
            var o=pending.one();
            if (age>3 || age>=o.what().life || PIECES.size()>=cap) continue;
            var piece=(Piece)spawn(o.what(),o.at(),null);
            if (piece==null) continue;
            piece.remoteDebris=true;
            piece.left-=age;
            ++admitted;
        }
    }

    public static ClientDecor.@Nullable Piece spawn(Decor what, Colliders.Pose at, ClientDecor.@Nullable Painter painter) {
        var mc = Minecraft.getInstance();
        int most = GdynClientConfig.decor();
        if (mc.level == null || most <= 0 || failures > 3) return null;
        use(mc.level);
        if (solver == null) {
            solver = new World();
            terrain = new Terrain(solver, mc.level);
        }
        while (PIECES.size() >= most) drop(PIECES.poll());
        Piece p = new Piece(what, at, painter);
        PIECES.add(p);
        LATER.add(() -> {
            if (p.left > 0) enter(p);
        });
        return p;
    }

    private static void enter(Piece p) {
        Vec3 c = p.center();
        var d = p.what;
        p.index = solver.add(p.shape, c.x, c.y, c.z);
        solver.setPose(p.index, c.x, c.y, c.z, (float) p.now.x(), (float) p.now.y(), (float) p.now.z(), (float) p.now.w());
        solver.material(p.index, (float) d.friction, (float) d.bounce);
        if (d.gravity != 1) solver.gravityScale(p.index, (float) d.gravity);
        solver.filter(p.index, d.pile ? PILE : PLAIN, d.through ? World.TERRAIN | DECK | PLAIN | PILE : d.pile ? PLAIN : PLAIN | PILE);
        solver.setVelocity(p.index, d.velocity.x, d.velocity.y, d.velocity.z, d.spin.x, d.spin.y, d.spin.z);
    }

    public static void join(ClientDecor.Piece one, ClientDecor.Piece two, Vec3 at, Vec3 axis, double swing, double twist, double stiff) {
        if (!(one instanceof Piece a) || !(two instanceof Piece b) || a == b) return;
        if (!a.active() || !b.active()) return;
        float s = (float) Math.toRadians(Math.clamp(swing, 0, 175)), t = (float) Math.toRadians(Math.clamp(twist, 0, 175));
        LATER.add(() -> {
            if (a.index == 0 || b.index == 0) return;
            var j = solver.six(a.index, b.index, at.x, at.y, at.z, World.along(axis.x, axis.y, axis.z));
            float drag = (float) (stiff * 0.6 * Math.min(a.what.mass, b.what.mass));
            for (int k = 3; k < 6; k++) {
                Joint.Drive d = j.free(k);
                d.limited = true;
                d.upper = k == 3 ? t : s;
                d.lower = -d.upper;
                if (drag <= 0) continue;
                d.spring = d.direct = true;   // 只有阻尼，不往回弹
                d.drag = drag;
                d.most = 1e6F;
            }
        });
    }

    public static void blast(Vec3 center, double radius, double speed) {
        for (Piece p : PIECES) {
            Vec3 way = p.center().subtract(center);
            double d = way.length();
            if (d >= radius) continue;
            Vec3 up = d < 1e-3 ? new Vec3(0, 1, 0) : way.scale(1 / d);
            // 推在偏一点的地方，会转起来
            p.push(up.add(0, 0.3, 0).scale(p.what.mass * speed * (1 - d / radius)), p.center().add(0, -p.radius * 0.3, 0));
        }
    }

    private static void drop(@Nullable Piece p) {
        if (p == null) return;
        p.left = 0;
        if (p.index==0) return;
        LATER.add(() -> {
            if (p.index != 0) solver.remove(p.index);
            p.index = 0;
        });
    }

    private static void use(@Nullable ClientLevel next) {
        if (level == next) return;
        clear();
        level = next;
    }

    public static void clear() {
        settle();
        for (Piece p : PIECES) p.left = p.index = 0;
        PIECES.clear();
        ms=0;
        nearby.clear();
        distant.clear();
        admitted=0;
        DECKS.clear();
        LATER.clear();
        solver = null;
        terrain = null;
        wets = 0;
    }

    public static void blockChanged(Level where, BlockPos pos) {
        // 后台那一步不看记着哪几格变了，只有主线程的 apply 看
        if (terrain != null && where == level) terrain.blockChanged(pos);
    }

    /** 等后台那一步算完。 */
    private static boolean settle() {
        var j = job;
        job = null;
        if (j == null) return true;
        try {
            j.join();
            return true;
        } catch (RuntimeException e) {
            failures++;
            LogUtils.getLogger().error("Decorative physics failed", e);
            return false;
        }
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level != level) use(mc.level);
        if (mc.isPaused()) return;
        if (solver == null && nearby.isEmpty() && distant.isEmpty()) return;
        if (!settle()) {
            clear();
            return;
        }
        ticks++;
        admitted=0;
        if (solver!=null) read();
        admit();
        int ready=LATER.size();
        for (int i=0;i<ready;i++) LATER.get(i).run();
        if (ready==LATER.size()) LATER.clear();
        else LATER.subList(0,ready).clear();
        if (PIECES.isEmpty()) {
            clear();
            return;
        }
        prepare();
        if (solver.awakeCount() == 0) return;
        World s = solver;
        Deck[] decks = DECKS.stream().filter(d -> !d.still).toArray(Deck[]::new);
        float[][] speed = new float[decks.length][];
        for (int i = 0; i < decks.length; i++) speed[i] = decks[i].speed();
        job = CompletableFuture.runAsync(() -> {
            long t = System.nanoTime();
            Crew alone = new Crew();
            for (int n = 0; n < STEPS; n++) {
                for (int i = 0; i < decks.length; i++) decks[i].place((n + 1.0) / STEPS, speed[i]);
                for (int i = 0; i < wets; i++) {
                    int o = i * 6;
                    if (!s.asleep(wet[i])) s.force(wet[i], lift[o], lift[o + 1], lift[o + 2], lift[o + 3], lift[o + 4], lift[o + 5]);
                }
                s.step(DT, alone);
            }
            ms += ((System.nanoTime() - t) / 1e6 - ms) * 0.05;
        }, Workers.compute());
    }

    /** 上一刻算出来的位置；到时间的、掉出世界的去掉。 */
    private static void read() {
        double[] c = new double[3];
        float[] q = new float[4], v = new float[6];
        int floor = level.getMinBuildHeight() - 32;
        for (Iterator<Piece> it = PIECES.iterator(); it.hasNext(); ) {
            Piece p = it.next();
            p.last = p.now;
            if (p.held != null) p.now = p.held;
            else if (p.index != 0) {
                boolean was = p.asleep;
                p.asleep = solver.asleep(p.index);
                if (!was || !p.asleep) {
                    solver.position(p.index, c);
                    solver.rotation(p.index, q);
                    solver.velocity(p.index, v);
                    if (!Double.isFinite(c[0] + c[1] + c[2]) || !Float.isFinite(q[0] + q[1] + q[2] + q[3])) p.left = 0;
                    else {
                        var turn = new Colliders.Pose(Vec3.ZERO, q[0], q[1], q[2], q[3]);
                        p.now = new Colliders.Pose(new Vec3(c[0], c[1], c[2]).subtract(turn.rotate(p.middle)), q[0], q[1], q[2], q[3]);
                        p.velocity = new Vec3(v[0], v[1], v[2]);
                        if (c[1] < floor) p.left = 0;
                    }
                }
                if (p.asleep) p.velocity = Vec3.ZERO;
            }
            if (--p.left > 0) continue;
            it.remove();
            drop(p);
        }
    }

    /** 下一步要用的方块、船和水。 */
    private static void prepare() {
        AABB all = null;
        wets = 0;
        for (Piece p : PIECES) {
            if (p.index == 0 || p.asleep && ticks % 100 != 0) continue;
            Vec3 c = p.center();
            double r = p.radius + p.velocity.length() * 0.1 + 1;
            if (!p.what.through) {
                terrain.need(c.x - r, c.y - r, c.z - r, c.x + r, c.y + r, c.z + r);
                var box = AABB.ofSize(c, r * 2, r * 2, r * 2);
                all = all == null ? box : all.minmax(box);
            }
            if (!p.asleep) soak(p, c);
        }
        if (ticks % 100 == 0) terrain.sweep();
        terrain.apply();
        for (Iterator<Deck> it = DECKS.iterator(); it.hasNext(); ) {
            Deck d = it.next();
            if (ClientBodies.BODIES.get(d.body.id) == d.body && d.body.version == d.version && all != null && near(d.body, all)) continue;
            solver.remove(d.index);
            it.remove();
        }
        if (all == null) return;
        for (var e : ClientBodies.BODIES.values()) {
            if (!e.solid || !near(e, all)) continue;
            Deck d = null;
            for (Deck k : DECKS) if (k.body == e) d = k;
            if (d == null) {
                if (e.boxes().isEmpty()) continue;
                DECKS.add(d = new Deck(e));
            }
            d.from = d.to;
            d.to = e.now;
            boolean still = d.from.equals(d.to);
            if (still && !d.still) d.place(1, new float[6]);
            d.still = still;
        }
    }

    private static boolean near(ClientBodies.Entry e, AABB all) {
        Vec3 c = e.now.position();
        return all.inflate(e.radius).contains(c);
    }

    /** 浮力和水的阻力，按泡进去几成算。 */
    private static void soak(Piece p, Vec3 c) {
        BlockPos at = BlockPos.containing(c);
        var fluid = level.getFluidState(at);
        if (fluid.isEmpty()) {
            at = BlockPos.containing(c.x, c.y - p.radius, c.z);
            fluid = level.getFluidState(at);
            if (fluid.isEmpty()) return;
        }
        double top = at.getY() + fluid.getHeight(level, at);
        double in = Math.clamp((top - c.y + p.radius) / (2 * p.radius), 0, 1), m = p.what.mass, volume = 0;
        if (in <= 0) return;
        for (var b : p.what.shape.boxes()) volume += b.volume();
        if (wets == wet.length) {
            wet = java.util.Arrays.copyOf(wet, wets * 2);
            lift = java.util.Arrays.copyOf(lift, wets * 12);
        }
        double up = Math.min(volume * WATER * in, m * 4) * -solver.gravity * p.what.gravity, slow = m * 4 * in;
        float[] v = new float[6];
        solver.velocity(p.index, v);
        var flow = fluid.getFlow(level, at).scale(1.5);
        double[] f = {(flow.x - v[0]) * slow, up - v[1] * slow, (flow.z - v[2]) * slow, 0, 0, 0};
        double turn = slow * p.radius * p.radius * 0.3;
        for (int d = 0; d < 3; d++) f[3 + d] = -v[3 + d] * turn;
        wet[wets] = p.index;
        System.arraycopy(f, 0, lift, wets++ * 6, 6);
    }

    static boolean any() {
        return !PIECES.isEmpty();
    }

    /** 主画面和阴影都从这里画，见 {@link BodyScene}。 */
    static void draw(BodyScene.Frame f) {
        var mc = Minecraft.getInstance();
        if (PIECES.isEmpty() || mc.level != level || level == null) return;
        Vec3 cam = f.cam;
        float partial = f.partial;
        PoseStack stack = f.stack;
        var buffers = f.buffers;
        var copies = new GlbCopies();
        boolean limit = com.gaodynasty.gdynworld.internal.config.GdynClientConfig.debrisBudget();
        int middle = 0, far = 0;
        for (Piece p : PIECES) {
            if (!p.active()) continue;
            var pose = p.pose(partial);
            Vec3 c = pose.world(p.middle);
            double r = p.radius * 1.5;
            double distance = c.distanceToSqr(cam);
            if (distance > Decor.SIGHT * Decor.SIGHT || !f.sees(AABB.ofSize(c, r * 2, r * 2, r * 2))) continue;
            float size = p.what.shrink <= 0 ? 1 : Math.clamp((p.left - partial) / p.what.shrink, 0, 1);
            var d = p.what;
            if (limit && p.painter == null && d.block != null && p.radius < 1 && PIECES.size() > 96) {
                if (distance > 32*32) { if (far++ >= 24) continue; }
                else if (distance > 12*12 && middle++ >= 72) continue;
            }
            if (p.painter == null && d.model != null) {
                copies.add(d.model, pose.position(), pose.rotation());
                continue;
            }
            int light = WorldLight.at(level, c, p.radius);
            stack.pushPose();
            stack.translate(c.x - cam.x, c.y - cam.y, c.z - cam.z);
            stack.mulPose(new Quaternionf(pose.rotation()));
            if (size < 1) stack.scale(size, size, size);
            stack.translate(-p.middle.x, -p.middle.y, -p.middle.z);
            if (p.painter != null) paint(p, stack, buffers, light);
            else if (!d.item.isEmpty()) {
                stack.scale(0.7F, 0.7F, 0.7F);
                mc.getItemRenderer().renderStatic(d.item, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, stack, buffers, level, 0);
            } else if (d.block != null) for (var b : d.shape.boxes()) {
                var l = b.local();
                stack.pushPose();
                stack.translate(l.position().x, l.position().y, l.position().z);
                stack.mulPose(new Quaternionf(l.rotation()));
                if (Forms.form(b) != null) FormMesh.of(Forms.form(b)).draw(stack, buffers.getBuffer(Sheets.cutoutBlockSheet()), d.block, light);
                else {
                    stack.scale((float) b.size().x, (float) b.size().y, (float) b.size().z);
                    stack.translate(-0.5, -0.5, -0.5);
                    if (!limit || !DebrisQuads.draw(mc,d.block,stack,buffers,light))
                        mc.getBlockRenderer().renderSingleBlock(d.block, stack, buffers, light, OverlayTexture.NO_OVERLAY);
                }
                stack.popPose();
            }
            stack.popPose();
        }
        copies.draw(f.models());
    }

    private static void paint(Piece p, PoseStack stack, net.minecraft.client.renderer.MultiBufferSource buffers, int light) {
        stack.pushPose();
        try {
            p.painter.paint(stack, buffers, light);
        } catch (RuntimeException e) {
            LogUtils.getLogger().error("A decor painter failed", e);
            p.left = 0;
        }
        stack.popPose();
    }

    /** 被换掉的客户端脚本画的那些。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        for (Piece p : PIECES) if (p.painter != null && stale.test(p.painter.getClass().getNestHost())) p.left = 1;
    }
}
