package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.physics.backend.BodyRay;
import com.gaodynasty.gdynworld.internal.physics.space.Building;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.gaodynasty.gdynworld.internal.physics.space.PartBlock;
import com.gaodynasty.gdynworld.internal.physics.space.PartCell;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import com.gaodynasty.gdynworld.internal.physics.backend.BodySync;
import com.gaodynasty.gdynworld.internal.physics.movement.Platforms;
import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.joml.Quaterniond;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端看到的刚体：服务端每刻发姿态，这里晚两刻放，中间插值，丢帧、抖动都看不出来；自己开着的时候不晚放。
 * 本地玩家站在上面、被推开也按这里的位置算，和画面一致。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientBodies {
    private static final double DELAY = 2, SIGHT = 176;
    private static final int RING = 8;

    static final class Entry implements Building.Site {
        final int id;
        final Colliders.Shape shape;
        final BlockState block;
        final ScriptModel model;
        double radius;
        /** 形状变了几次。 */
        int version;
        /** 包住它的盒子，和六个方向最靠外的一点：-x +x -y +y -z +z。 */
        Vec3 low = Vec3.ZERO, high = Vec3.ZERO;
        final Vec3[] tips = new Vec3[6];
        final boolean solid, still;
        /** 单独一个、没连着别的，多重；连着的是 0。 */
        final float loose;
        /** 零件自己的外观，和每个盒子用第几个（从 1 数）。 */
        final List<com.gaodynasty.gdynworld.internal.physics.backend.PartLook> looks;
        final byte[] looked;
        final List<com.gaodynasty.gdynworld.internal.physics.backend.PartDig> digs;
        final byte[] digged;
        final int[] cells;
        final com.gaodynasty.gdynworld.internal.physics.backend.BuildRules rules;
        /** 模型外壳上的坑，和换算到各个模型自己坐标里的（0 是整体的，后面是零件的）。 */
        float[] dents;
        float[][] carved;

        /** 第几个模型要画的坑，最多 8 个。 */
        float[] carve(int which, ScriptModel m, Colliders.Pose at) {
            if (dents.length == 0) return null;
            if (carved == null) carved = new float[looks.size() + 1][];
            return carved[which] != null ? carved[which] : (carved[which] = DentView.of(dents, m, at));
        }

        // 收到的姿态：时间和位置、四元数
        final double[] time = new double[RING], pose = new double[RING * 7];
        int count, head;
        /** 这个刚体多少刻发一次。 */
        double gap = 1;
        Colliders.Pose last, now;
        private Vec3 previous, startSlope, endSlope;
        Platforms.Surface surface;
        boolean moving;
        /** 播到哪一刻；这一刻挪了、表面还没跟上。 */
        double at;
        boolean fresh;

        Entry(BodySync.Add a, int t) {
            id = a.id();
            shape = a.shape();
            block = a.block();
            model = a.model();
            solid = a.solid();
            still = a.still();
            loose = a.loose();
            looks = a.looks();
            looked = a.looked();
            digs = a.digs();
            digged = a.digged();
            cells = a.cells();
            rules = a.rules();
            dents = a.dents();
            sort();
            measure();
            last = now = a.pose();
            put(t, now.position().x, now.position().y, now.position().z, now.x(), now.y(), now.z(), now.w());
        }

        @Override public Colliders.Shape shape() { return shape; }
        @Override public Colliders.Pose pose() { return now; }
        @Override public double radius() { return radius; }
        @Override public boolean still() { return still; }
        @Override public String partName(int box) { return rules.part(box); }
        @Override public java.util.Set<String> closed() { return rules.closed(); }
        @Override public List<com.gaodynasty.gdynworld.internal.physics.backend.BuildArea> areas() { return rules.areas(); }
        @Override public List<ClientPieces.Piece> pieces() { return ClientPieces.of(id); }
        @Override public ClientPieces.Piece open(Colliders.Pose local, String on) { return ClientPieces.draft(id, local, on); }

        /** 零件加上身上的方块。 */
        List<Colliders.Box> boxes() {
            var out = new ArrayList<>(shape.boxes());
            for (var p : ClientPieces.of(id)) com.gaodynasty.gdynworld.internal.physics.space.Lattice.boxes(p.shape, p.local, p.bender(), out);
            return out;
        }

        /** 身上的方块变了。 */
        void measure() {
            version++;
            var all = boxes();
            double r = 0;
            for (var b : all) r = Math.max(r, b.local().position().length() + b.size().length() / 2);
            radius = r;
            double[] lo = {1e9, 1e9, 1e9}, hi = {-1e9, -1e9, -1e9};
            for (var b : all) {
                var local = b.local();
                Vec3 p = local.position(), size = b.size();
                Vec3 x = local.rotate(new Vec3(size.x * .5, 0, 0));
                Vec3 y = local.rotate(new Vec3(0, size.y * .5, 0));
                Vec3 z = local.rotate(new Vec3(0, 0, size.z * .5));
                double dx = Math.abs(x.x) + Math.abs(y.x) + Math.abs(z.x);
                double dy = Math.abs(x.y) + Math.abs(y.y) + Math.abs(z.y);
                double dz = Math.abs(x.z) + Math.abs(y.z) + Math.abs(z.z);
                if (p.x - dx < lo[0]) tips[0] = new Vec3(lo[0] = p.x - dx, p.y, p.z);
                if (p.x + dx > hi[0]) tips[1] = new Vec3(hi[0] = p.x + dx, p.y, p.z);
                if (p.y - dy < lo[1]) tips[2] = new Vec3(p.x, lo[1] = p.y - dy, p.z);
                if (p.y + dy > hi[1]) tips[3] = new Vec3(p.x, hi[1] = p.y + dy, p.z);
                if (p.z - dz < lo[2]) tips[4] = new Vec3(p.x, p.y, lo[2] = p.z - dz);
                if (p.z + dz > hi[2]) tips[5] = new Vec3(p.x, p.y, hi[2] = p.z + dz);
            }
            if (all.isEmpty()) java.util.Arrays.fill(tips, low = high = Vec3.ZERO);
            else {
                low = new Vec3(lo[0], lo[1], lo[2]);
                high = new Vec3(hi[0], hi[1], hi[2]);
            }
            if (surface != null) surface.reshape(all);
        }

        @Override public com.gaodynasty.gdynworld.internal.portal.Fold fold() {
            return ClientHalves.fold(this, ClientPieces.frame);
        }

        /** 正按这个姿态画（{@link ClientHalves}）。 */
        Colliders.@Nullable Pose as;
        /** 刚从哪扇传送门里出来。 */
        int back;

        Colliders.Pose shown(float partial) {
            if (as != null) return as;
            if (last == now) return now;
            var linear = last.interpolate(now, partial);
            if (startSlope == null || partial <= 0 || partial >= 1) return linear;
            double t = partial, u = 1-t;
            Vec3 pos = linear.position().add(startSlope.scale(t*u*u)).subtract(endSlope.scale(t*t*u));
            return new Colliders.Pose(pos,linear.x(),linear.y(),linear.z(),linear.w());
        }

        // Cubic Hermite expressed as a correction to linear interpolation.
        // Equal time steps: harmonic tangent at each knot, flat at a stop or reversal.
        private static double correction(double delta, double adjacent) {
            return delta*adjacent <= 0 ? -delta : delta*(adjacent-delta)/(adjacent+delta);
        }

        private void slopes() {
            startSlope = endSlope = null;
            if (previous == null || last == now || !com.gaodynasty.gdynworld.internal.config.GdynClientConfig.smoothBodyMotion()) return;
            Vec3 delta = now.position().subtract(last.position());
            if (delta.lengthSqr() < 1e-10) return;
            Vec3 before = last.position().subtract(previous);
            Vec3 after = delta;
            if (moving && count > 1 && at+1 <= newest() && ahead == Vec3.ZERO && twist == null)
                after = sample(at+1).position().subtract(now.position());
            startSlope = new Vec3(correction(delta.x,before.x),correction(delta.y,before.y),correction(delta.z,before.z));
            endSlope = new Vec3(correction(delta.x,after.x),correction(delta.y,after.y),correction(delta.z,after.z));
        }

        void keepMotion(Entry old, int t, Colliders.Pose latestPose) {
            System.arraycopy(old.time, 0, time, 0, RING);
            System.arraycopy(old.pose, 0, pose, 0, RING * 7);
            count = old.count;
            head = old.head;
            gap = old.gap;
            last = old.last;
            now = old.now;
            previous = old.previous;
            startSlope = old.startSlope;
            endSlope = old.endSlope;
            moving = true;
            at = old.at;
            off = old.off;
            twist = old.twist;
            guessed = old.guessed;
            played = old.played;
            base = old.base;
            heldInput = old.heldInput;
            driveInput = old.driveInput;
            steerInput = old.steerInput;
            add(t, new double[]{latestPose.position().x, latestPose.position().y, latestPose.position().z,
                    latestPose.x(), latestPose.y(), latestPose.z(), latestPose.w()}, 0);
        }

        void put(double t, double... p) {
            putFrom(t,p,0);
        }

        private void putFrom(double t,double[] p,int offset) {
            time[head] = t;
            System.arraycopy(p, offset, pose, head * 7, 7);
            head = (head + 1) % RING;
            count = Math.min(RING, count + 1);
        }

        void add(int t, double[] from, int o) {
            int prev = (head + RING - 1) % RING;
            double wait = t - time[prev];
            if (wait <= 0) return;
            // 过了门、被传送走：从头记，不滑过去
            if (new Vec3(pose[prev * 7], pose[prev * 7 + 1], pose[prev * 7 + 2]).distanceToSqr(from[o], from[o + 1], from[o + 2]) > 36 * Math.max(1, wait * wait)) {
                count = 0;
                wait = gap = 1;
                heldInput = touched = 0;
                guessed = false;
                settle();
                ahead = Vec3.ZERO;
                guess = null;
                lead = 0;
                last = now = new Colliders.Pose(new Vec3(from[o],from[o+1],from[o+2]),
                        from[o+3],from[o+4],from[o+5],from[o+6]);
                previous = bare = now.position();
                startSlope = endSlope = null;
            }
            // 停了一阵又动：从刚才那一刻起动，不把停着的时间也拉成慢动作
            if (wait > 5) {
                heldInput = 0;
                putFrom(t - Math.min(gap, 4),pose,prev*7);
                wait = gap;
            }
            gap = Math.max(1, Math.min(4, wait));
            putFrom(t,from,o);
            moving = true;
        }

        Colliders.Pose sample(double t) {
            int b = (head + RING - 1) % RING;
            if (t >= time[b]) {
                // 包晚到就照刚才的速度往前推，越推越慢，停在一格半刻的地方等，不往回收
                double late = t - time[b], over = Math.clamp(late - 1, 0, 1), k = Math.min(late, 1) + over - over * over / 2;
                if (k < 0.01 || count < 2 || !moving) return at(b);
                int a = (b + RING - 1) % RING;
                return at(a).interpolate(at(b), 1 + k / (time[b] - time[a]));
            }
            for (int k = 1; k < count; k++) {
                int a = (b + RING - 1) % RING;
                if (time[a] <= t) return at(a).interpolate(at(b), (t - time[a]) / (time[b] - time[a]));
                b = a;
            }
            return at(b);
        }

        private Colliders.Pose at(int i) {
            int o = i * 7;
            return new Colliders.Pose(new Vec3(pose[o], pose[o + 1], pose[o + 2]), pose[o + 3], pose[o + 4], pose[o + 5], pose[o + 6]);
        }

        /** 往前推着的时候包来了，和真位置差的这一点：慢慢还掉，不跳。 */
        private Vec3 off = Vec3.ZERO;
        private org.joml.Quaterniond twist;
        private boolean guessed;
        /** 上次画的是什么时候，和当时收到了哪。 */
        private double played, base;

        private double driveInput, steerInput;
        private int heldInput;

        // Only extrapolate an established motion while its input stays steady.
        // Correction uses the original sample history, never a predicted sample.
        private Colliders.Pose predict(double t, Colliders.Pose fallback) {
            double late = Math.min(2,t-newest());
            if (heldInput < 2 || count < 3 || late <= 0 || gap > 2 || twist != null) return fallback;
            int b = (head+RING-1)%RING, a = (b+RING-1)%RING, prev = (a+RING-1)%RING;
            double dt = time[b]-time[a], prior = time[a]-time[prev];
            if (dt <= 0 || prior <= 0 || prior > 2) return fallback;
            Vec3 end = at(b).position();
            Vec3 v = end.subtract(at(a).position()).scale(1/dt);
            Vec3 old = at(a).position().subtract(at(prev).position()).scale(1/prior);
            Vec3 accel = v.subtract(old).scale(2/(dt+prior));
            if (v.lengthSqr() < 0.0004 || v.dot(old) <= 0 || accel.lengthSqr() > 0.0225) return fallback;
            double u = Math.min(late, 1) + Math.max(0,late-1)*(1.5-0.5*late);
            Vec3 correction = accel.scale(0.5*u*(dt+u));
            if (correction.lengthSqr() > .01) correction = correction.normalize().scale(.1);
            Vec3 pos = fallback.position().add(correction);
            if (surface != null && !level.noCollision(surface.bounds().deflate(.05).expandTowards(pos.subtract(now.position())))) return fallback;
            return new Colliders.Pose(pos, fallback.x(), fallback.y(), fallback.z(), fallback.w());
        }

        void controls(LocalPlayer p) {
            double forward = p == null ? 0 : p.input.forwardImpulse;
            double steer = p == null ? 0 : p.input.leftImpulse;
            if (forward == 0 && steer == 0 || forward != driveInput || steer != steerInput || !moving) heldInput = 0;
            else heldInput = Math.min(3, heldInput+1);
            driveInput = forward;
            steerInput = steer;
        }

        void play(double t) {
            var real = predict(t, sample(t));
            if (guessed && newest() > base) {   // 拿新到的重算上一刻该在哪，和当时画的比
                var should = sample(played);
                off = now.position().subtract(should.position());
                twist = now.rotation().mul(should.rotation().conjugate(), new org.joml.Quaterniond());
                if (off.lengthSqr() > 16) settle();
            }
            guessed = t > newest() + 1e-6;
            base = newest();
            played = t;
            if (guessed && t > newest() + 3) {   // 睡着了不再发：差得很小，直接归位；差得多就是断线，停着等
                if (real.position().distanceToSqr(at((head + RING - 1) % RING).position()) < 0.01) real = at((head + RING - 1) % RING);
            }
            if (twist != null) {
                off = off.scale(0.75);
                twist.slerp(new org.joml.Quaterniond(), 0.25);
                if (off.lengthSqr() < 1e-6 && Math.abs(twist.w) > 1 - 1e-7) settle();
                else {
                    var q = twist.mul(real.rotation(), new org.joml.Quaterniond()).normalize();
                    real = new Colliders.Pose(real.position().add(off), q.x, q.y, q.z, q.w);
                }
            }
            now = real;
        }

        // ---- 自己正在推它 ----

        /** 比别的物体早放多少刻：正碰着的不等那两刻。 */
        double lead;
        private int touched;
        /** 本机先推出去的：每刻走多少，已经走了多少，从收到哪个包开始的。 */
        private @Nullable Vec3 guess;
        private Vec3 ahead = Vec3.ZERO, from = Vec3.ZERO, bare = Vec3.ZERO;
        private double since;
        private int age;

        /** 本机玩家以每刻 {@code speed} 顶着它往 {@code way} 走。 */
        void shove(Vec3 way, double speed, double mass) {
            touched = 6;
            if (loose <= 0) return;
            if (guess == null) {
                if (ahead != Vec3.ZERO || !resting()) return;   // 已经在动了，听服务端的
                double v = speed * mass / (mass + loose) - DRAG;
                // 前面有东西挡着就不猜
                if (v < 0.01 || surface == null || !level.noCollision(surface.bounds().deflate(0.06).move(way.scale(v * 4)))) return;
                guess = way.scale(v);
                from = now.position();
                since = newest();
                age = 0;
            } else guess = way.scale(Math.min(0.2, guess.length() + Math.max(0, mass * 0.06 / loose - DRAG)));
        }

        /** 这一刻该放哪。 */
        void show(double wait) {
            lead = touched > 0 ? resting() ? wait : Math.min(wait, lead + 0.5) : Math.max(0, lead - 0.1);
            if (touched > 0) touched--;
            // 稀疏发的要多等几刻才有下一个
            at = clock + lead - Math.max(0, gap - 1);
            if (ahead != Vec3.ZERO) now = new Colliders.Pose(bare, now.x(), now.y(), now.z(), now.w());
            if (moving) play(at);
            if (DriveReplay.pending()>0) {
                var predicted=DriveReplay.replay(id,now);
                if (predicted!=now && (surface==null || level.noCollision(surface.bounds().deflate(.05)
                        .expandTowards(predicted.position().subtract(last.position()))))) {
                    now=predicted;
                    guessed=false;
                }
            }
            bare = now.position();
            if (guess != null) {
                ahead = from.add(ahead).add(guess).subtract(bare);
                if (touched < 5) guess = guess.length() < DRAG * 1.5 ? Vec3.ZERO : guess.scale(1 - DRAG / guess.length());
                from = bare;
                // 服务端推动的结果到了，或者等了半秒根本没推动：剩下的差慢慢还
                if (++age > 10 || newest() > since && moving && sample(at).position().distanceToSqr(sample(since).position()) > 1e-3) guess = null;
            } else ahead = ahead.lengthSqr() < 1e-5 || ahead.lengthSqr() > 4 ? Vec3.ZERO : ahead.scale(0.88);
            if (ahead != Vec3.ZERO) now = new Colliders.Pose(bare.add(ahead), now.x(), now.y(), now.z(), now.w());
        }

        private boolean resting() {
            return last.position().distanceToSqr(now.position()) < 1e-6;
        }

        boolean quiet() {
            return !moving && guess == null && ahead == Vec3.ZERO && lead == 0 && touched == 0;
        }

        // ---- 停稳了合起来画 ----

        private int calm;
        private RestMeshes.@Nullable Bit rest;

        /** 有什么变了：马上回到自己画，身上的方块也是。 */
        void stir() {
            calm = 0;
            RestMeshes.remove(rest);
            rest = null;
            for (var p : pieces()) p.stir();
        }

        private void rest() {
            if (!RestMeshes.on()) {
                if (rest != null) stir();
                return;
            }
            if (rest != null || !cubes || ++calm != 20 || fold() != null) return;
            var at = now;
            rest = RestMeshes.add(at.position(), new RestMeshes.Source() {
                private int light;

                @Override public void put(Vec3 origin, RestMeshes.Sink to) {
                    light = WorldLight.at(level, at.position(), radius);
                    var stack = new PoseStack();
                    Vec3 p = at.position().subtract(origin);
                    stack.translate(p.x, p.y, p.z);
                    stack.mulPose(new Quaternionf(at.rotation()));
                    cubes(Entry.this, stack, to, light);
                }

                @Override public boolean relit() {
                    return WorldLight.at(level, at.position(), radius) != light;
                }
            });
        }

        /** 外观里有整块的普通方块，全都不透明。 */
        private boolean cubes;

        private void sort() {
            cubes = block != null;
            boolean plain = block == null || plain(block);
            for (var l : looks) if (l.block() != null) {
                cubes = true;
                plain &= plain(l.block());
            }
            cubes &= plain;
        }

        private static boolean plain(BlockState s) {
            return s.getRenderShape() == net.minecraft.world.level.block.RenderShape.MODEL && net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(s) != net.minecraft.client.renderer.RenderType.translucent();
        }

        private void settle() {
            off = Vec3.ZERO;
            twist = null;
        }

        void through(com.gaodynasty.gdynworld.internal.portal.Way way) {
            stir();
            for (int i = 0; i < count; i++) {
                int k = (head + RING - 1 - i) % RING;
                var p = way.rigid(at(k));
                System.arraycopy(new double[]{p.position().x, p.position().y, p.position().z, p.x(), p.y(), p.z(), p.w()}, 0, pose, k * 7, 7);
            }
            heldInput = 0;
            previous = startSlope = endSlope = null;
            last = way.rigid(last);
            now = way.rigid(now);
            bare = way.rigid(bare);
            from = way.rigid(from);
            if (ahead != Vec3.ZERO) ahead = way.rotate(ahead);
            if (guess != null) guess = way.rotate(guess);
            off = way.rotate(off);
            if (twist != null) twist = new Quaterniond(way.turn).mul(twist).mul(new Quaterniond(way.turn).conjugate());
        }

        /** 放完了，画面也还清了。 */
        boolean done() {
            return twist == null && at >= newest() + 4;
        }

        double newest() {
            return time[(head + RING - 1) % RING];
        }
    }

    /** 普通地面每刻磨掉多少速度（格/刻）。 */
    private static final double DRAG = 0.6 * 32 / 400;

    /** 本机玩家顶着刚体走：服务端的结果要过几刻才到，先自己推出去。 */
    public static void shoved(net.minecraft.world.entity.player.Player p, Vec3 way, Vec3 speed) {
        way = new Vec3(way.x, 0, way.z).normalize();
        for (double h : new double[]{0.6, 0.35, 0.1, 0.9}) {
            var hit = ray(p.position().add(0, p.getBbHeight() * h, 0), way, p.getBbWidth() / 2 + 0.7);
            if (hit == null) continue;
            BODIES.get(hit.syncId()).shove(way, speed.dot(way), com.gaodynasty.gdynworld.api.physics.Physics.mass(p));
            return;
        }
    }

    static final Int2ObjectOpenHashMap<Entry> BODIES = new Int2ObjectOpenHashMap<>();
    private static ClientLevel level;
    private static double clock, latest;
    private static boolean ticked;

    /** 一个模型零件的盒子在客户端这边占的那一格。 */
    static final class Part extends PartCell {
        final Entry e;
        final int index;

        Part(Entry e, int index) {
            super(ClientPieces.space, e.cells[index]);
            this.e = e;
            this.index = index;
        }

        @Override protected Colliders.Pose body() { return ClientPieces.frame < 0 ? e.now : e.shown(ClientPieces.frame); }
        @Override public Colliders.Box box() { return e.shape.boxes().get(index); }
        @Override public com.gaodynasty.gdynworld.internal.physics.backend.@Nullable PartDig dig() { return e.digged[index] == 0 ? null : e.digs.get(e.digged[index] - 1); }
        @Override public boolean feels() { return e.rules.feels(); }
        @Override protected @Nullable BlockState look() { return e.looked[index] == 0 ? e.block : e.looks.get(e.looked[index] - 1).block(); }
        @Override public net.minecraft.world.level.Level space() { return ClientPieces.space; }
        @Override public int owner() { return e.id; }
        @Override public boolean there() { return BODIES.get(e.id) == e; }

        /** 和它一起挖掉的盒子。 */
        private boolean same(int i) {
            return e.digged[i] == e.digged[index];
        }

        private void enter(PoseStack stack, Vec3 cam, float partial) {
            var p = e.shown(partial);
            stack.pushPose();
            stack.translate(p.position().x - cam.x, p.position().y - cam.y, p.position().z - cam.z);
            stack.mulPose(new Quaternionf(p.rotation()));
        }

        /** 原版裂纹：方块外观贴在盒子上，模型贴在模型表面。 */
        void crack(PoseStack stack, Vec3 cam, int stage) {
            var mc = Minecraft.getInstance();
            float partial = mc.getTimer().getGameTimeDeltaPartialTick(true);
            var look = e.looked[index] == 0 ? null : e.looks.get(e.looked[index] - 1);
            ScriptModel m = look == null ? e.model : look.model();
            BlockState block = look == null ? e.block : look.block();
            if (m != null) {
                var p = e.shown(partial);
                var draw = new WorldDraw(stack, mc.renderBuffers().bufferSource(), cam, partial, WorldDraw.Stage.ENTITIES);
                draw.damageStage(stage + 1);
                if (look == null) draw.glb(m, p.position(), p.rotation());
                else draw.glb(m, p.world(look.at().position()), p.rotation().mul(look.at().rotation()));
                draw.flush();
                return;
            }
            if (block == null) block = made();
            var buffers = mc.renderBuffers().crumblingBufferSource();
            enter(stack, cam, partial);
            for (int i = 0; i < e.shape.boxes().size(); i++) {
                if (!same(i)) continue;
                var b = e.shape.boxes().get(i);
                var l = b.local();
                stack.pushPose();
                stack.translate(l.position().x, l.position().y, l.position().z);
                stack.mulPose(new Quaternionf(l.rotation()));
                // 裂纹的疏密按真实大小算，不跟着盒子拉伸
                var to = new com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator(buffers.getBuffer(net.minecraft.client.resources.model.ModelBakery.DESTROY_TYPES.get(stage)), stack.last().copy(), 1);
                if (com.gaodynasty.gdynworld.internal.physics.Forms.form(b) != null) {
                    FormMesh.of(com.gaodynasty.gdynworld.internal.physics.Forms.form(b)).draw(stack, to, block, 0xF000F0);
                    stack.popPose();
                    continue;
                }
                stack.scale((float) b.size().x, (float) b.size().y, (float) b.size().z);
                stack.translate(-0.5, -0.5, -0.5);
                mc.getBlockRenderer().renderBreakingTexture(block, base(), space(), stack, to, net.neoforged.neoforge.client.model.data.ModelData.EMPTY);
                stack.popPose();
            }
            stack.popPose();
            buffers.endBatch();
        }
    }

    private static final Int2ObjectOpenHashMap<Part> PARTS = new Int2ObjectOpenHashMap<>();

    static @Nullable Part part(int cell) {
        return cell < 0 ? null : PARTS.get(cell);
    }

    /** 手里的东西这一下是不是往模型上放。 */
    public static boolean takes(PartCell cell, LocalPlayer p, net.minecraft.world.InteractionHand hand) {
        return cell instanceof Part part && part.e.rules.on() && !p.getItemInHand(hand).isEmpty();
    }

    /** 原版客户端先放一遍的那一下：点在模型上换算成点在贴着它的那一格上，和服务端同一套算法。 */
    public static net.minecraft.world.InteractionResult use(PartCell cell, net.minecraft.world.phys.BlockHitResult hit,
                                                            java.util.function.Function<net.minecraft.world.phys.BlockHitResult, net.minecraft.world.InteractionResult> vanilla) {
        if (!(cell instanceof Part p)) return net.minecraft.world.InteractionResult.PASS;
        var spot = Building.spot(p.e, p.index, p.body().local(p.real(hit.getLocation())));
        if (spot == null) return net.minecraft.world.InteractionResult.PASS;
        var r = ClientAboard.on(spot.hit().getBlockPos(), s -> vanilla.apply(spot.hit()));
        ClientPieces.drafted(r.consumesAction());
        return r;
    }

    /** 射线碰到的最近一个零件，{@link com.gaodynasty.gdynworld.internal.physics.space.FarZone} 用。 */
    static @Nullable Part aim(Vec3 from, Vec3 way, FarZone.Reach reach, int except) {
        Part out = null;
        for (Entry e : BODIES.values()) {
            if (!e.solid || e.id == except || e.cells.length == 0) continue;
            var pose = ClientPieces.frame < 0 ? e.now : e.shown(ClientPieces.frame);
            int h = FarZone.hit(e.shape.boxes(), pose, e.radius, e.fold(), from, way, reach);
            if (h >= 0) out = PARTS.get(e.cells[h]);
        }
        return out;
    }

    /** 零件的选中框：坐标系挪到盒子上、一格拉成盒子大小，{@code vanilla} 就是原版画框那一下。不是零件返回 false。 */
    public static boolean outline(PoseStack stack, BlockPos at, Vec3 cam, Runnable vanilla) {
        Part p = ClientPieces.space == null || !FarZone.far(at) ? null : part(PartCell.index(ClientPieces.space, at));
        if (p == null) return false;
        if (p.dig() == null) return true;
        p.enter(stack, cam, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true));
        for (int i = 0; i < p.e.shape.boxes().size(); i++) {
            if (!p.same(i)) continue;
            var b = p.e.shape.boxes().get(i);
            stack.pushPose();
            stack.translate(b.local().position().x, b.local().position().y, b.local().position().z);
            stack.mulPose(new Quaternionf(b.local().rotation()));
            stack.scale((float) b.size().x, (float) b.size().y, (float) b.size().z);
            stack.translate(-0.5, -0.5, -0.5);
            vanilla.run();
            stack.popPose();
        }
        stack.popPose();
        return true;
    }

    private static final int QUIET = Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    /** 占好每个盒子的那一格，原版才读得到。 */
    private static void place(Entry e) {
        for (int i = 0; i < e.cells.length; i++) {
            PARTS.put(e.cells[i], new Part(e, i));
            ClientPieces.space.setBlock(PartCell.at(ClientPieces.space, e.cells[i]), PartBlock.state(), QUIET);
        }
    }

    private static void unplace(Entry e) {
        for (int i : e.cells) {
            Part p = PARTS.get(i);
            if (p == null || p.e != e) continue;
            PARTS.remove(i);
            ClientPieces.space.setBlock(PartCell.at(ClientPieces.space, i), Blocks.AIR.defaultBlockState(), QUIET);
        }
    }

    private ClientBodies() {}

    /** {@link com.gaodynasty.gdynworld.api.script.client.ClientPhysics} 用。 */
    public static Colliders.@Nullable Pose shown(int id, float partial) {
        Entry e = BODIES.get(id);
        return e == null ? null : e.shown(partial);
    }

    /** 这一点在不在这个刚体里面，或者离它不到 {@code grow} 格。 */
    /** 包住它的盒子，自己的坐标。 */
    static net.minecraft.world.phys.@Nullable AABB bounds(int id) {
        var e = BODIES.get(id);
        return e == null ? null : new net.minecraft.world.phys.AABB(e.low, e.high);
    }

    public static boolean near(int id, Vec3 at, double grow) {
        Entry e = BODIES.get(id);
        if (e == null) return false;
        Vec3 p = e.now.local(at);
        return p.x > e.low.x - grow && p.y > e.low.y - grow && p.z > e.low.z - grow && p.x < e.high.x + grow && p.y < e.high.y + grow && p.z < e.high.z + grow;
    }

    /** 这一刻画面上的全部刚体。 */
    public static void each(java.util.function.BiConsumer<Integer, Colliders.Pose> to) {
        for (Entry e : BODIES.values()) to.accept(e.id, e.now);
    }

    public static com.gaodynasty.gdynworld.api.script.client.ClientPhysics.@Nullable Hit ray(Vec3 from, Vec3 way, double reach) {
        com.gaodynasty.gdynworld.api.script.client.ClientPhysics.Hit best = null;
        for (Entry e : BODIES.values()) {
            if (!e.solid) continue;
            var most = new FarZone.Reach();
            most.length = reach;
            if (FarZone.hit(e.boxes(), e.now, e.radius, e.fold(), from, way, most) < 0) continue;
            reach = most.length;
            best = new com.gaodynasty.gdynworld.api.script.client.ClientPhysics.Hit(e.id, from.add(way.scale(reach)), most.fold == null ? most.normal : most.fold.way().rotate(most.normal), reach);
        }
        return best;
    }

    private static void use(ClientLevel next) {
        if (level == next) return;
        for (Entry e : BODIES.values()) if (e.surface != null) e.surface.close();
        BODIES.clear();
        PARTS.clear();
        ClientPieces.use(next);
        level = next;
        latest = clock = 0;
        silent = steps = latencyMs = 0;
        heard = jitter = advance = 0;
        stepped = ticked = false;
        carried = Vec3.ZERO;
        BodyDebug.clear();
        DriveReplay.clear();
    }

    public static void receive(BodySync.Payload p) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().location().equals(p.dimension())) return;
        use(mc.level);
        if (p.time() < latest - 100) latest = clock = 0;   // 换了服务器
        latest = Math.max(latest, p.time());
        for (int id : p.gone()) {
            DriveReplay.forget(id);
            drop(BODIES.remove(id));
        }
        for (var a : p.adds()) {
            var e = new Entry(a, p.time());
            var old = BODIES.put(a.id(), e);
            if (old != null) {   // 只换了外观/掉零件：完整保留运动与插值历史，不冻结时间
                e.keepMotion(old, p.time(), a.pose());
            }
            drop(old);
            place(e);
        }
        for (var d : p.dents()) {
            Entry e = BODIES.get(d.id());
            if (e == null) continue;
            e.dents = d.dents();
            e.carved = null;
        }
        for (int i = 0; i < p.ids().length; i++) {
            Entry e = BODIES.get(p.ids()[i]);
            if (e != null) e.add(p.time(), p.poses(), i * 7);
        }
    }

    /** 重心刚穿过传送门：记着的旧位置都换到那边的坐标，接着放，不断开。 */
    public static void crossed(int id, com.gaodynasty.gdynworld.internal.portal.Way way) {
        Entry e = BODIES.get(id);
        if (e == null) return;
        e.through(way);
        e.back = way.out.id();
        if (e.surface != null) e.surface.close();
        e.surface = null;
    }

    private static void drop(Entry e) {
        if (e != null) e.stir();
        if (e != null) unplace(e);
        if (e != null && e.surface != null) e.surface.close();
    }

    // 本地玩家走路之前：xo/yo/zo 已经记好，被带着走的位移和自己走的在同一刻里插值
    @SubscribeEvent
    static void beforeTravel(EntityTickEvent.Pre event) {
        if (event.getEntity() instanceof LocalPlayer p && p == Minecraft.getInstance().player) {
            Vec3 at = p.position();
            tick(p);
            // 这一刻里原版拿 xo 算腿走几步、身体朝哪转：被带着走的那段不算
            carried = p.position().subtract(at);
            p.xo += carried.x;
            p.yo += carried.y;
            p.zo += carried.z;
        }
    }

    private static Vec3 carried = Vec3.ZERO;

    @SubscribeEvent
    static void afterTravel(EntityTickEvent.Post event) {
        if (carried == Vec3.ZERO || !(event.getEntity() instanceof LocalPlayer p) || p != Minecraft.getInstance().player) return;
        p.xo -= carried.x;
        p.yo -= carried.y;
        p.zo -= carried.z;
        carried = Vec3.ZERO;
    }

    @SubscribeEvent
    static void afterTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level != level) use(mc.level);
        if (!ticked && mc.player != null && !mc.isPaused()) tick(mc.player);   // 骑着东西时玩家不走上面那个事件
        DriveReplay.capture(mc);
        ticked = stepped = false;
        com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity.follow(id -> {
            var e = BODIES.get(id);
            return e == null ? null : e.now;
        });
        ClientPieces.tick();
    }

    private static void tick(LocalPlayer player) {
        ticked = true;
        if (BODIES.isEmpty() || player.level() != level) return;
        step();
        var box = player.getBoundingBox();
        for (Entry e : BODIES.values()) {
            if (e.solid && e.surface == null) e.surface = Platforms.surface(level, e.id, e.boxes(), e.now);
            if (!e.fresh) continue;
            e.fresh = false;
            if (e.surface == null) continue;
            var c = e.now.position();
            double r = e.radius + 1.5;
            boolean near = box.maxX > c.x - r && box.minX < c.x + r && box.maxY > c.y - r && box.minY < c.y + r && box.maxZ > c.z - r && box.minZ < c.z + r;
            // 按服务器的时间算速度：播放时钟快一点慢一点不算甲板在加速。包没跟上就当踩稳
            var a = near && e.at < e.newest() + 0.5 ? e.sample(e.at - 1) : null;
            var b = a == null ? null : e.sample(e.at);
            e.surface.move(e.now, near, a == null ? null : at -> {
                Vec3 l = e.now.local(at);
                return b.world(l).subtract(a.world(l));
            });
        }
        if (!player.isPassenger()) com.gaodynasty.gdynworld.internal.physics.movement.Movement.free(player);
    }

    private static boolean stepped;
    /** 最近两秒每刻最新那个包比本机刻数快多少：最小的那次就是最晚的一次。 */
    private static final double[] ARRIVED = new double[40];
    private static final double[] SORTED = new double[ARRIVED.length];
    private static int steps, silent;
    private static double heard, jitter, advance;
    private static int latencyMs;

    public record Timeline(int bodies,int extrapolating,double delayTicks,double jitterTicks,
                           int driverRttMs,double advanceTicks,int pendingInputs,double largestCorrectionBlocks) {}

    public static Timeline timeline() {
        int predicted = 0;
        double correction = 0;
        for (var e : BODIES.values()) {
            if (e.guessed && e.moving) predicted++;
            correction = Math.max(correction,e.off.lengthSqr());
        }
        return new Timeline(BODIES.size(),predicted,latest-clock,jitter,latencyMs,advance,DriveReplay.pending(),Math.sqrt(correction));
    }

    /** 每刻一次，在第一个用到位置的生物之前：所有刚体放到这一刻的画面位置。 */
    static void step() {
        if (stepped || BODIES.isEmpty()) return;
        stepped = true;
        // 播放时间跟着服务器走：差得多就跳，差一点就慢慢追
        clock += 1;
        // 开着车只攒刚好够的：看最近两秒里包最晚晚到多少，网络稳就几乎不攒。东西都用同一个时间，不会错开
        var me = Minecraft.getInstance().player;
        steps++;
        silent = latest == heard ? silent + 1 : 0;
        heard = latest;
        if (steps == 1) java.util.Arrays.fill(ARRIVED, latest - steps);
        ARRIVED[steps % ARRIVED.length] = silent < 3 ? latest - steps : ARRIVED[(steps + ARRIVED.length - 1) % ARRIVED.length];
        // 都睡着了服务端就不发了，不是包晚到：刚才那两下不算
        if (silent == 3) for (int i = 0; i < 3; i++) ARRIVED[Math.floorMod(steps - i, ARRIVED.length)] = ARRIVED[Math.floorMod(steps - 3, ARRIVED.length)];
        // 最晚的三次不算：偶尔卡一下由往前推和慢慢还来盖住，不值得一直多等。晚一刻以内往前推得很准，也不用等
        System.arraycopy(ARRIVED, 0, SORTED, 0, SORTED.length);
        java.util.Arrays.sort(SORTED);
        double wait = DELAY, least = Math.clamp(SORTED[SORTED.length / 2] - SORTED[3] - 1, 0, DELAY);
        // 自己开载具时至少留 1 刻（50ms）平滑缓冲：消灭单机/低延迟下包晚到 2ms 就“猜→回拽”的 20Hz 抽搐，并让 Hermite 右斜率生效
        int predictedBody = Integer.MIN_VALUE;
        if (me != null && me.getVehicle() instanceof com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity seat) {
            if (com.gaodynasty.gdynworld.internal.config.GdynClientConfig.predictRide()) predictedBody = seat.net();
            wait = com.gaodynasty.gdynworld.internal.config.GdynClientConfig.smoothBodyMotion() ? Math.max(1.0, least) : least;
        }
        jitter = least;
        double requested = 0;
        latencyMs = 0;
        Entry driving = BODIES.get(predictedBody);
        if (driving != null && driving.heldInput >= 2 && driving.gap <= 2 && me != null
                && !Minecraft.getInstance().hasSingleplayerServer()) {
            var info = me.connection.getPlayerInfo(me.getUUID());
            if (info != null) latencyMs = Math.max(0,info.getLatency());
            // Half an RTT in ticks, bounded by the jitter buffer. All parts share the same clock.
            requested = Math.min(.75, Math.min(wait-least,latencyMs/100.0));
        }
        advance = Math.clamp(advance + Math.clamp(requested-advance,-.20,.10),0,Math.max(0,wait-least));
        wait -= advance;
        double off = latest - wait - clock;
        // 没有包来就照自己的钟走，不停下来等，不然再动起来要追好几刻
        if (silent < 5) clock += Math.abs(off) > 6 ? off : Math.max(-0.15, Math.min(0.15, off * 0.1));
        for (Entry e : BODIES.values()) {
            boolean riding = predictedBody == e.id;
            if (riding || e.heldInput != 0 || e.driveInput != 0 || e.steerInput != 0) e.controls(riding ? me : null);
            e.previous = e.last.position();
            e.startSlope = e.endSlope = null;
            e.last = e.now;
            if (e.quiet()) {
                e.rest();
                continue;
            }
            e.stir();
            e.show(wait - least);
            if (e.last.position().distanceToSqr(e.now.position()) > 36) e.last = e.now;
            else e.slopes();
            e.fresh = true;
            if (e.done()) e.moving = false;
        }
    }

    /** 主画面和阴影都从这里画，见 {@link BodyScene}。 */
    static void draw(BodyScene.Frame f) {
        var cuts = ClientHalves.all(f.partial);
        paint(f, cuts.isEmpty() ? BODIES.values() : BODIES.values().stream().filter(e -> !cuts.containsKey(e)).toList());
        // 隔着门的：阴影里不用切，多出来的一截在墙里；主画面由 BodyScene 切着画
        if (f.shadow) cuts.forEach((e, views) -> {
            for (var v : views) as(e, v, () -> paint(f, List.of(e)));
        });
    }

    static void as(Entry e, ClientHalves.View v, Runnable draw) {
        e.as = v.pose();
        try {
            draw.run();
        } finally {
            e.as = null;
        }
    }

    static void paint(BodyScene.Frame f, java.util.Collection<Entry> bodies) {
        var mc = Minecraft.getInstance();
        if (BODIES.isEmpty() || mc.level != level || level == null) return;
        Vec3 cam = f.cam;
        float partial = f.partial;
        PoseStack pose = f.stack;
        var buffers = f.buffers;
        List<Entry> models = null;
        for (Entry e : bodies) {
            if (e.block == null && e.model == null && e.looks.isEmpty()) continue;
            var at = e.shown(partial);
            Vec3 p = at.position();
            if (p.distanceToSqr(cam) > SIGHT * SIGHT || e.as == null && e.surface != null && (!f.sees(e.surface.bounds().inflate(0.5))
                    || !f.shadow && com.gaodynasty.gdynworld.internal.client.fx.terrain.Unseen.hides(~e.id, e.surface.bounds(), cam))) continue;
            boolean any = e.model != null, cubes = e.block != null;
            for (var l : e.looks) {
                any |= l.model() != null;
                cubes |= l.block() != null;
            }
            if (any) (models == null ? models = new ArrayList<>() : models).add(e);
            if (!cubes || f.merged && e.as == null && e.rest != null && e.rest.in) continue;
            var q = at.rotation();
            int light = WorldLight.at(level, p, e.radius);
            pose.pushPose();
            pose.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
            pose.mulPose(new Quaternionf(q));
            cubes(e, pose, buffers, light);
            pose.popPose();
        }
        if (models != null) {
            var draw = f.models();
            var copies = new GlbCopies();
            for (Entry e : models) {
                var at = e.shown(partial);
                Quaterniond q = new Quaterniond(at.rotation());
                Vec3 p = at.position();
                if (e.model != null) glb(draw, copies, e.model, e.carve(0, e.model, null), p, q);
                int n = 0;
                for (var l : e.looks) if (++n > 0 && l.model() != null) {
                    glb(draw, copies, l.model(), e.carve(n, l.model(), l.at()), p.add(new Colliders.Pose(Vec3.ZERO, q).rotate(l.at().position())), new Quaterniond(q).mul(l.at().rotation()));
                }
            }
            copies.draw(draw);
        }
    }

    /** 整块当外观的那些，坐标系已经在物体上。 */
    private static void cubes(Entry e, PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers, int light) {
        var blocks = Minecraft.getInstance().getBlockRenderer();
        for (int i = 0; i < e.shape.boxes().size(); i++) {
            var b = e.shape.boxes().get(i);
            BlockState state = e.looked[i] == 0 ? e.block : e.looks.get(e.looked[i] - 1).block();
            if (state == null) continue;
            var l = b.local();
            pose.pushPose();
            pose.translate(l.position().x, l.position().y, l.position().z);
            pose.mulPose(new Quaternionf((float) l.x(), (float) l.y(), (float) l.z(), (float) l.w()));
            if (com.gaodynasty.gdynworld.internal.physics.Forms.form(b) != null) {
                FormMesh.of(com.gaodynasty.gdynworld.internal.physics.Forms.form(b)).draw(pose, buffers.getBuffer(net.minecraft.client.renderer.Sheets.cutoutBlockSheet()), state, light);
                pose.popPose();
                continue;
            }
            pose.scale((float) b.size().x, (float) b.size().y, (float) b.size().z);
            pose.translate(-0.5, -0.5, -0.5);
            blocks.renderSingleBlock(state, pose, buffers, light, OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
    }

    /** 没凹的攒起来一批画，凹了的各画各的。 */
    private static void glb(WorldDraw draw, GlbCopies copies, ScriptModel model, float @Nullable [] dents, Vec3 at, Quaterniond q) {
        if (dents == null || dents.length < 8) copies.add(model, at, q);
        else draw.dents(dents).glb(model, at, q);
    }
}
