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
            looks = a.looks();
            looked = a.looked();
            digs = a.digs();
            digged = a.digged();
            cells = a.cells();
            rules = a.rules();
            dents = a.dents();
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
                Vec3 p = b.local().position(), h = b.size().scale(0.5), x = b.local().rotate(new Vec3(h.x, 0, 0)), y = b.local().rotate(new Vec3(0, h.y, 0)), z = b.local().rotate(new Vec3(0, 0, h.z));
                double[] at = {p.x, p.y, p.z}, w = {Math.abs(x.x) + Math.abs(y.x) + Math.abs(z.x), Math.abs(x.y) + Math.abs(y.y) + Math.abs(z.y), Math.abs(x.z) + Math.abs(y.z) + Math.abs(z.z)};
                for (int k = 0; k < 3; k++) {
                    double[] t = at.clone();
                    if (at[k] - w[k] < lo[k]) {
                        t[k] = lo[k] = at[k] - w[k];
                        tips[k * 2] = new Vec3(t[0], t[1], t[2]);
                    }
                    if (at[k] + w[k] > hi[k]) {
                        t[k] = hi[k] = at[k] + w[k];
                        tips[k * 2 + 1] = new Vec3(t[0], t[1], t[2]);
                    }
                }
            }
            if (all.isEmpty()) java.util.Arrays.fill(tips, low = high = Vec3.ZERO);
            else {
                low = new Vec3(lo[0], lo[1], lo[2]);
                high = new Vec3(hi[0], hi[1], hi[2]);
            }
            if (surface != null) surface.reshape(all);
        }

        Colliders.Pose shown(float partial) {
            return last == now ? now : last.interpolate(now, partial);
        }

        void put(double t, double... p) {
            time[head] = t;
            System.arraycopy(p, 0, pose, head * 7, 7);
            head = (head + 1) % RING;
            count = Math.min(RING, count + 1);
        }

        void add(int t, double[] from, int o) {
            int prev = (head + RING - 1) % RING;
            double wait = t - time[prev];
            if (wait <= 0) return;
            // 停了一阵又动：从刚才那一刻起动，不把停着的时间也拉成慢动作
            if (wait > 5) {
                double[] p = new double[7];
                System.arraycopy(pose, prev * 7, p, 0, 7);
                put(t - Math.min(gap, 4), p);
                wait = gap;
            }
            gap = Math.max(1, Math.min(4, wait));
            double[] p = new double[7];
            System.arraycopy(from, o, p, 0, 7);
            put(t, p);
            moving = true;
        }

        Colliders.Pose sample(double t) {
            int b = (head + RING - 1) % RING;
            if (t >= time[b]) {
                // 包晚到一点就照刚才的速度往前推，再不来就收回到最后收到的地方
                double late = t - time[b], k = late <= 1 ? late : 2 - late;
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

        double newest() {
            return time[(head + RING - 1) % RING];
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
                if (b.form() != null) {
                    FormMesh.of(b.form()).draw(stack, to, block, 0xF000F0);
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
            if (!FarZone.passes(pose.position(), e.radius, from, way, reach.length)) continue;
            var h = BodyRay.hit(e.shape.boxes(), pose, from, way, reach.length);
            if (h == null) continue;
            reach.length = h.distance();
            reach.normal = h.normal();
            out = PARTS.get(e.cells[h.box()]);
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
            if (!e.solid || !FarZone.passes(e.now.position(), e.radius, from, way, reach)) continue;
            var h = BodyRay.hit(e.boxes(), e.now, from, way, reach);
            if (h == null) continue;
            reach = h.distance();
            best = new com.gaodynasty.gdynworld.api.script.client.ClientPhysics.Hit(e.id, h.point(), h.normal(), h.distance());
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
    }

    public static void receive(BodySync.Payload p) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().location().equals(p.dimension())) return;
        use(mc.level);
        if (p.time() < latest - 100) latest = clock = 0;   // 换了服务器
        latest = Math.max(latest, p.time());
        for (int id : p.gone()) drop(BODIES.remove(id));
        for (var a : p.adds()) {
            var e = new Entry(a, p.time());
            var old = BODIES.put(a.id(), e);
            if (old != null) {   // 只换了外观：位置接着放
                e.last = old.last;
                e.now = old.now;
                e.moving = true;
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

    private static void drop(Entry e) {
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

    /** 每刻一次，在第一个用到位置的生物之前：所有刚体放到这一刻的画面位置。 */
    static void step() {
        if (stepped || BODIES.isEmpty()) return;
        stepped = true;
        // 播放时间跟着服务器走：差得多就跳，差一点就慢慢追
        clock += 1;
        // 开着车就不攒那两刻了，按下去马上看得到车动；东西都用同一个时间，不会错开
        var me = Minecraft.getInstance().player;
        double off = latest - (me != null && me.getVehicle() instanceof com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity ? 0 : DELAY) - clock;
        clock += Math.abs(off) > 6 ? off : Math.max(-0.15, Math.min(0.15, off * 0.1));
        for (Entry e : BODIES.values()) {
            e.last = e.now;
            if (!e.moving) continue;
            // 稀疏发的要多等几刻才有下一个
            e.at = clock - Math.max(0, e.gap - 1);
            e.now = e.sample(e.at);
            e.fresh = true;
            if (e.at >= e.newest() + 2) e.moving = false;
        }
    }

    /** 主画面和阴影都从这里画，见 {@link BodyScene}。 */
    static void draw(BodyScene.Frame f) {
        var mc = Minecraft.getInstance();
        if (BODIES.isEmpty() || mc.level != level || level == null) return;
        Vec3 cam = f.cam;
        float partial = f.partial;
        PoseStack pose = f.stack;
        var buffers = f.buffers;
        var blocks = mc.getBlockRenderer();
        List<Entry> models = null;
        for (Entry e : BODIES.values()) {
            if (e.block == null && e.model == null && e.looks.isEmpty()) continue;
            Vec3 p = e.last == e.now ? e.now.position() : e.last.position().lerp(e.now.position(), partial);
            if (p.distanceToSqr(cam) > SIGHT * SIGHT || e.surface != null && !f.sees(e.surface.bounds().inflate(0.5))) continue;
            boolean any = e.model != null, cubes = e.block != null;
            for (var l : e.looks) {
                any |= l.model() != null;
                cubes |= l.block() != null;
            }
            if (any) (models == null ? models = new ArrayList<>() : models).add(e);
            if (!cubes) continue;
            var q = e.last == e.now ? e.now.rotation() : e.last.rotation().slerp(e.now.rotation(), partial);
            int light = WorldLight.at(level, p, e.radius);
            pose.pushPose();
            pose.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
            pose.mulPose(new Quaternionf(q));
            for (int i = 0; i < e.shape.boxes().size(); i++) {
                var b = e.shape.boxes().get(i);
                BlockState state = e.looked[i] == 0 ? e.block : e.looks.get(e.looked[i] - 1).block();
                if (state == null) continue;
                var l = b.local();
                pose.pushPose();
                pose.translate(l.position().x, l.position().y, l.position().z);
                pose.mulPose(new Quaternionf((float) l.x(), (float) l.y(), (float) l.z(), (float) l.w()));
                if (b.form() != null) {
                    FormMesh.of(b.form()).draw(pose, buffers.getBuffer(net.minecraft.client.renderer.Sheets.cutoutBlockSheet()), state, light);
                    pose.popPose();
                    continue;
                }
                pose.scale((float) b.size().x, (float) b.size().y, (float) b.size().z);
                pose.translate(-0.5, -0.5, -0.5);
                blocks.renderSingleBlock(state, pose, buffers, light, OverlayTexture.NO_OVERLAY);
                pose.popPose();
            }
            pose.popPose();
        }
        if (models != null) {
            var draw = f.models();
            var copies = new GlbCopies();
            for (Entry e : models) {
                Quaterniond q = e.last == e.now ? e.now.rotation() : e.last.rotation().slerp(e.now.rotation(), partial);
                Vec3 p = e.last.position().lerp(e.now.position(), partial);
                if (e.model != null) glb(draw, copies, e.model, e.carve(0, e.model, null), p, q);
                int n = 0;
                for (var l : e.looks) if (++n > 0 && l.model() != null) {
                    glb(draw, copies, l.model(), e.carve(n, l.model(), l.at()), p.add(new Colliders.Pose(Vec3.ZERO, q).rotate(l.at().position())), new Quaterniond(q).mul(l.at().rotation()));
                }
            }
            copies.draw(draw);
        }
    }

    /** 没凹的攒起来一批画，凹了的各画各的。 */
    private static void glb(WorldDraw draw, GlbCopies copies, ScriptModel model, float @Nullable [] dents, Vec3 at, Quaterniond q) {
        if (dents == null || dents.length < 8) copies.add(model, at, q);
        else draw.dents(dents).glb(model, at, q);
    }
}
