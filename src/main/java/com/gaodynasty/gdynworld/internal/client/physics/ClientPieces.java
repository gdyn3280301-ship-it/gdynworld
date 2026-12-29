package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainMaterials;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses;
import com.gaodynasty.gdynworld.internal.physics.space.Bender;
import com.gaodynasty.gdynworld.internal.physics.space.Building;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.gaodynasty.gdynworld.internal.physics.space.HullBlock;
import com.gaodynasty.gdynworld.internal.physics.space.PartCell;
import com.gaodynasty.gdynworld.internal.physics.space.PieceLight;
import com.gaodynasty.gdynworld.internal.physics.space.PieceShape;
import com.gaodynasty.gdynworld.internal.physics.space.PieceSync;
import com.gaodynasty.gdynworld.internal.physics.space.Ship;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 客户端看到的方块片：收包、推进方块实体、画。位置跟着 {@link ClientBodies} 里的物体。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientPieces {
    private static final double SIGHT = 176, NEAR = 64;
    /** 每帧最多花这么久重画变了的段。 */
    private static final long BUDGET = 4_000_000;
    private static int materials, atlas;
    private static final net.minecraft.world.phys.AABB SECTION = new net.minecraft.world.phys.AABB(0, 0, 0, 16, 16, 16);

    static final class Piece implements Building.Patch {
        final int id, body, land;
        final Colliders.Pose local;
        final String on;
        final BlockPos base;
        /** 从世界里拿起来的：第 (0,0,0) 格原来在哪。 */
        final @Nullable BlockPos skin;
        /** 还在原地没动，照原来的样子画。离开过就不再算。 */
        boolean home;
        private int age;
        final PieceShape shape = new PieceShape();
        final ClientAir air = new ClientAir(this);
        final LongOpenHashSet cells = new LongOpenHashSet();
        /** 每 16 格一段的画面，键是那一段第一格的坐标。 */
        final Long2ObjectOpenHashMap<PieceMesh> sections = new Long2ObjectOpenHashMap<>();
        /** 受力弯成什么样，没弯是 null。服务端每三刻才说一次，中间从 {@code from} 慢慢过渡到 {@code to}，走到 {@code along}。 */
        private @Nullable Bender from, to;
        private float along = 1;
        private boolean easing;
        /** 服务端最后说的，和当时开没开着「压弯画面」。 */
        private com.gaodynasty.gdynworld.internal.physics.solver.Stress.Bend told = com.gaodynasty.gdynworld.internal.physics.solver.Stress.Bend.NONE;
        private boolean shows = true;
        /** 这一刻站立和点击用的，画面每帧更细。 */
        private @Nullable Bender feel;
        private long start, drawn;
        private com.gaodynasty.gdynworld.internal.physics.solver.@Nullable Stress bones;
        private int[] frameCells;
        private int frameVersion = -1;
        PieceLight light = PieceLight.OPEN;
        boolean relight;
        /** 会发光的方块，挨着的合成一盏，见 {@link ShipLights}。 */
        java.util.List<ShipLights.Lamp> lamps = java.util.List.of();
        /** 换了方块、还没算进碰撞形状的。 */
        final LongOpenHashSet stale = new LongOpenHashSet();
        /** 钉着不动的：方块交给 {@link StillMeshes} 画。 */
        final boolean still;
        private final Vec3 corner;

        Piece(PieceSync.Full p, BlockPos base) {
            id = p.piece();
            body = p.body();
            land = p.land();
            local = p.local();
            on = p.on();
            skin = p.skin();
            shape.decorative = p.decorative();
            this.base = base;
            var e = entry();
            still = e != null && e.still;
            corner = still ? on(e.now).position() : null;
        }

        /** 收到的最新位置还在不在原地。画面比它晚两刻，所以真的动起来之前就知道了。 */
        private boolean athome() {
            var e = entry();
            if (skin == null || still || e == null) return false;
            var at = on(e.sample(e.newest()));
            return at.position().distanceToSqr(Vec3.atLowerCornerOf(skin)) < 0.0036 && Math.abs(at.rotation().w) > 0.99999;
        }

        private void shade(long cell, boolean on) {
            BlockPos c = BlockPos.of(cell), at = base.offset(c);
            if (!on || space.getBlockState(at).isSolidRender(space, at)) Shades.set(skin.offset(c), on);
        }

        void arrive() {
            if (!(home = athome())) return;
            for (long c : cells) shade(c, true);
        }

        /** 停稳了几刻，和是不是已经交给 {@link RestMeshes} 了。 */
        private int calm;
        private boolean rests;

        /** 有什么变了：马上回到自己画。 */
        void stir() {
            calm = 0;
            if (!rests) return;
            rests = false;
            for (PieceMesh m : sections.values()) {
                RestMeshes.remove(m.rest);
                m.rest = null;
            }
        }

        /** 每刻看一次，停稳一秒就合起来画。大船自己画就不多，不合。 */
        private void rest(@Nullable ClientBodies.Entry e) {
            boolean ok = e != null && e.quiet() && !easing && !relight && cells.size() <= 512 && RestMeshes.on()
                    && shows == com.gaodynasty.gdynworld.internal.config.GdynClientConfig.bending() && e.fold() == null;
            if (ok) for (PieceMesh m : sections.values()) ok &= m.settled();
            if (!ok) stir();
            else if (!rests && ++calm >= 20) {
                rests = true;
                var pose = on(e.now);
                for (var s : sections.long2ObjectEntrySet()) {
                    PieceMesh m = s.getValue();
                    if (!m.solid()) continue;
                    Vec3 corner = Vec3.atLowerCornerOf(BlockPos.of(s.getLongKey())), at = pose.world(corner);
                    m.rest = RestMeshes.add(pose.world(corner.add(m.middle())), new RestMeshes.Source() {
                        @Override public void put(Vec3 origin, RestMeshes.Sink to) {
                            m.put(at.subtract(origin), pose.rotation(), to);
                        }

                        @Override public boolean relit() {
                            return m.relook(space.real, pose, corner);
                        }
                    });
                }
            }
        }

        void leave() {
            stir();
            home = false;
            for (long c : cells) shade(c, false);
            for (PieceMesh m : sections.values()) { m.invalidate(); m.leaving = true; }
        }

        /** 不透明的全在合起来的那份里了。 */
        private boolean gathered() {
            for (PieceMesh m : sections.values()) if (m.rest != null && !m.rest.in) return false;
            return true;
        }

        private boolean clear() {
            for (PieceMesh m : sections.values()) if (m.has(RenderType.translucent()) || m.has(RenderType.tripwire())) return true;
            return false;
        }

        /** 有箱子、告示牌这类要单独画的。 */
        private boolean busy() {
            for (PieceMesh m : sections.values()) if (!m.entities.isEmpty()) return true;
            return false;
        }

        @Nullable Skin look() {
            return skin == null ? null : new Skin(this, space, home);
        }

        /** 第 (0,0,0) 格的角在哪，只有钉着的才有。 */
        Vec3 corner() {
            return corner;
        }

        @Nullable ClientBodies.Entry entry() {
            return ClientBodies.BODIES.get(body);
        }

        private Colliders.Pose on(Colliders.Pose b) {
            return new Colliders.Pose(b.world(local.position()), b.rotation().mul(local.rotation()));
        }

        @Override public Colliders.Pose pose() {
            var e = entry();
            return e == null ? local : on(frame < 0 ? e.now : e.shown(frame));
        }

        @Override public Colliders.Pose local() {
            return local;
        }

        @Override public String on() {
            return on;
        }

        @Override public it.unimi.dsi.fastutil.longs.LongIterable filled() {
            return cells;
        }

        @Override public PieceShape solid() {
            return shape;
        }

        @Override public void support(BlockPos cell) {
            var e = entry();
            if (e == null) return;
            for (var d : net.minecraft.core.Direction.values()) {
                BlockPos n = base.offset(cell).relative(d);
                if (space.getBlockState(n).isAir() && Building.backed(local, e.shape.boxes(), cell, d)) space.setBlock(n, HullBlock.state(), FLAGS);
            }
        }

        @Override public net.minecraft.world.level.Level space() {
            return space;
        }

        @Override public BlockPos base() {
            return base;
        }

        @Override public int owner() {
            return body;
        }

        @Override public Vec3 middle() {
            var e = entry();
            return e == null ? Vec3.ZERO : e.now.position();
        }

        @Override public com.gaodynasty.gdynworld.internal.portal.Fold fold() {
            var e = entry();
            return e == null ? null : e.fold();
        }

        @Override public double radius() {
            var e = entry();
            return e == null ? 0 : e.radius + e.now.position().distanceTo(e.last.position());
        }

        @Override public boolean there() {
            return entry() != null;
        }

        Colliders.Pose shown(float partial) {
            var e = entry();
            return e == null ? null : on(e.shown(partial));
        }

        /** 隐藏世界里这一格换了，不管是服务端发的还是本机先放的。 */
        void put(BlockPos cell, BlockState state) {
            long c = cell.asLong();
            if (state.isAir() || HullBlock.is(state)) {
                if (cells.remove(c)) {
                    if (still) StillMeshes.remove(this, c);
                    else if (home) shade(c, false);
                }
            } else if (cells.add(c)) {
                if (still) StillMeshes.add(this, c);
                else if (home) shade(c, true);
            }
            stale.add(c);
        }

        void settle() {
            if (stale.isEmpty()) return;
            relight = true;
            boolean any = shape.refresh(space, base, stale);
            stale.clear();
            var e = entry();
            if (any && e != null) e.measure();
        }

        /** 骨架在两端各造一份，网络上只发截面弯了多少。 */
        void bend(com.gaodynasty.gdynworld.internal.physics.solver.Stress.Bend b) {
            told = b;
            shows = com.gaodynasty.gdynworld.internal.config.GdynClientConfig.bending();
            var e = entry();
            Bender next = null;
            if (shows && b.ids().length > 0 && e != null && b.cells() < 20000 && b.cells() == shape.strong.size()) {
                if (bones == null || frameVersion != shape.version) {
                    var boxes = e.shape.boxes();
                    frameVersion = shape.version;
                    frameCells = shape.strongCells();
                    bones = shape.frame(frameCells, c -> !boxes.isEmpty() && com.gaodynasty.gdynworld.internal.physics.space.Piece.onModel(shape, local, c, boxes));
                }
                next = Bender.of(frameCells, bones.field(b), b.most());
            }
            toward(next);
        }

        private void toward(@Nullable Bender next) {
            stir();
            from = now();
            to = next;
            along = 0;
            start = System.nanoTime();
            easing = from != null || to != null;
        }

        /** 现在画成的样子。 */
        private @Nullable Bender now() {
            return along >= 1 || from == null && to == null ? to : Bender.mix(from, to, along);
        }

        /** 每帧往目标挪一点。大船重传顶点贵，隔几帧来一次。 */
        void ease() {
            if (shows != com.gaodynasty.gdynworld.internal.config.GdynClientConfig.bending()) bend(told);
            if (!easing) return;
            long now = System.nanoTime();
            float t = Math.min(1, (now - start) / EASE);
            if (t < 1 && now - drawn < (cells.size() > 3000 ? 50_000_000L : 8_000_000L)) return;
            drawn = now;
            along = t;
            easing = t < 1;
            if (!easing) from = to;
            show();
        }

        @Override public @Nullable Bender bender() {
            return feel;
        }

        /** 每刻把站立和点击用的跟上画面。返回碰撞盒要不要重摆。 */
        boolean feel() {
            if (!easing && feel == to) return false;
            Bender next = easing ? now() : to;
            if (easing && !Bender.apart(feel, next, 0.015F)) return false;
            feel = next;
            return true;
        }

        private void show() {
            for (var s : sections.long2ObjectEntrySet()) s.getValue().bend(from, to, along, BlockPos.of(s.getLongKey()));
        }

        /** 刚从弯着的东西上断下来：先照原来的弯画，再慢慢直，不然会猛地弹一下。 */
        void inherit() {
            var me = pose();
            int[] at = shape.strongCells();
            for (Piece p : PIECES.values()) {
                Bender was = p == this ? null : p.now();
                if (was == null) continue;
                var old = p.pose();
                if (Math.abs(old.rotation().dot(me.rotation())) < 0.999) continue;
                Vec3 o = old.local(me.position());
                BlockPos near = BlockPos.containing(o.x + 0.5, o.y + 0.5, o.z + 0.5);
                if (o.distanceTo(Vec3.atLowerCornerOf(near)) > 0.4) continue;
                was = was.carry(at, near);
                if (was == null) continue;
                to = was;
                toward(null);
                show();
                return;
            }
        }

        /** 这一格画的时候要挪多少。 */
        Vec3 sag(Vec3 cell) {
            Vec3 c = cell.add(0.5, 0.5, 0.5);
            if (from != null) cell = cell.add(from.at(c).scale(1 - along));
            return to == null ? cell : cell.add(to.at(c).scale(along));
        }

        private LongOpenHashSet batch;
        private void beginBatch() {
            if (!still && com.gaodynasty.gdynworld.internal.config.GdynClientConfig.asyncPieceMesh())
                batch = new LongOpenHashSet();
        }
        private void finishBatch() {
            if (batch == null) return;
            var dirtySections = batch;
            batch = null;
            var it = dirtySections.iterator();
            while (it.hasNext()) {
                PieceMesh m = sections.get(it.nextLong());
                if (m != null) m.invalidate();
            }
        }

        void changed(BlockPos cell) {
            if (still) {
                for (int x=-1;x<=1;x++) for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++)
                    dirty(cell.offset(x,y,z),x==0 && y==0 && z==0);
                return;
            }
            // 动态网格按整段重建。邻居在同一段时无需重复标记，边角最多触及 8 段。
            int x=cell.getX(), y=cell.getY(), z=cell.getZ();
            int cx=x>>4, cy=y>>4, cz=z>>4;
            for (int a=(x-1)>>4;a<=((x+1)>>4);a++)
                for (int b=(y-1)>>4;b<=((y+1)>>4);b++)
                    for (int c=(z-1)>>4;c<=((z+1)>>4);c++) {
                        boolean own=a==cx && b==cy && c==cz;
                        dirty(own ? cell : new BlockPos(a<<4,b<<4,c<<4),own);
                    }
        }

        private void dirty(BlockPos cell, boolean create) {
            stir();
            if (still) {
                StillMeshes.touch(this, cell.asLong());
                return;
            }
            long k = BlockPos.asLong(cell.getX() & ~15, cell.getY() & ~15, cell.getZ() & ~15);
            PieceMesh m = sections.get(k);
            if (m == null && create) {
                sections.put(k, m = new PieceMesh(base.offset(BlockPos.of(k))));
                m.bend(from, to, along, BlockPos.of(k));
            }
            if (m != null) {
                if (batch != null) batch.add(k);
                else m.invalidate();
            }
        }

        void close() {
            stir();
            air.close();
            if (home) for (long c : cells) shade(c, false);
            for (PieceMesh m : sections.values()) m.close();
            if (still) for (long c : cells) StillMeshes.remove(this, c);
        }

        private void light() {
            relight = false;
            lamps = ShipLights.find(this);
            PieceLight next = PieceLight.OPEN;
            if (!cells.isEmpty()) {
                int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
                for (long c : cells) {
                    int x = BlockPos.getX(c), y = BlockPos.getY(c), z = BlockPos.getZ(c);
                    b[0] = Math.min(b[0], x); b[1] = Math.min(b[1], y); b[2] = Math.min(b[2], z);
                    b[3] = Math.max(b[3], x); b[4] = Math.max(b[4], y); b[5] = Math.max(b[5], z);
                }
                next = PieceLight.of(space, base, new BlockPos(b[0], b[1], b[2]), new BlockPos(b[3], b[4], b[5]));
            }
            next.differs(light, c -> dirty(c, false));
            light = next;
        }
    }

    private static final Int2ObjectOpenHashMap<Piece> PIECES = new Int2ObjectOpenHashMap<>(), LANDS = new Int2ObjectOpenHashMap<>();
    /** 物体 → 它身上的几片。 */
    private static final Int2ObjectOpenHashMap<List<Piece>> ON = new Int2ObjectOpenHashMap<>();
    private static final List<Piece> SHIPS = new ArrayList<>();
    /** 会动的，一片一片分开画。钉着的在 {@link StillMeshes}。 */
    private static final List<Piece> MOVING = new ArrayList<>();
    static @Nullable ClientSpace space;
    /** 正在算准星：按这一帧的位置，不是这一刻的；平时是 -1。 */
    public static float frame = -1;
    /** 画不出来的方块实体种类，报一次错就跳过。 */
    private static final Set<Object> BROKEN = new HashSet<>();

    /** 弯曲过渡多久（纳秒），比服务端三刻一次稍长，网络抖一下也接得上。 */
    private static final float EASE = 200_000_000F;

    private ClientPieces() {}

    static {
        FarZone.client = new FarZone.Client() {
            @Override public @Nullable LevelChunk chunk(int x, int z) {
                var at = new BlockPos(x << 4, 0, z << 4);
                return space == null || in(PieceSync.land(at)) == null && !PartCell.here(at) ? null : space.getChunk(x, z);
            }

            @Override public @Nullable net.minecraft.world.level.Level level() {
                return space == null ? null : space.real;
            }

            @Override public List<? extends Ship> ships() {
                return SHIPS;
            }

            @Override public java.util.Collection<? extends Building.Site> bodies() {
                return ClientBodies.BODIES.values();
            }

            @Override public @Nullable Ship ship(BlockPos cell) {
                Ship p = in(PieceSync.land(cell));
                return p != null || space == null ? p : ClientBodies.part(PartCell.index(space, cell));
            }

            @Override public com.gaodynasty.gdynworld.internal.physics.space.PartCell part(Vec3 from, Vec3 way, FarZone.Reach reach, int except) {
                return ClientBodies.aim(from, way, reach, except);
            }
        };
    }

    private static PieceMesh.Stream fragments;

    static void use(@Nullable ClientLevel level) {
        if (fragments != null) {
            fragments.close();
            fragments = null;
        }
        for (Piece p : PIECES.values()) p.close();
        PIECES.clear();
        LANDS.clear();
        ON.clear();
        StillMeshes.clear();
        RestMeshes.clear();
        PieceCompute.reset();
        incoming.clear();
        PieceArena.reset();
        Shades.clear();
        SHIPS.clear();
        MOVING.clear();
        draft = null;
        space = level == null ? null : new ClientSpace(level);
    }

    static List<Piece> of(int body) {
        return ON.getOrDefault(body, List.of());
    }

    /** 模型上放第一块时服务端还没开出那一片，先开一片草稿让原版放进去；真的到了就换掉。 */
    private static @Nullable Piece draft;
    private static int draftLeft;

    static Piece draft(int body, Colliders.Pose local, String on) {
        undraft();
        draft = new Piece(new PieceSync.Full(body, -1, PartCell.DRAFT, local, on, null, java.util.Set.of(), List.of(), List.of()), PieceSync.base(space, PartCell.DRAFT));
        draftLeft = 40;
        PIECES.put(draft.id, draft);
        ON.computeIfAbsent(body, k -> new ArrayList<>(1)).add(draft);
        LANDS.put(draft.land, draft);
        SHIPS.add(draft);
        MOVING.add(draft);
        return draft;
    }

    /** 放完了：没放成就不留。 */
    static void drafted(boolean placed) {
        if (draft != null && !placed && draft.cells.isEmpty()) undraft();
    }

    private static void undraft() {
        Piece p = draft;
        draft = null;
        if (p != null) drop(PIECES.remove(p.id));
    }

    /** 世界里这一点是不是在某艘船的方块里，是哪种；没有是 null。 */
    public static @Nullable BlockState at(Vec3 world) {
        if (space == null) return null;
        for (var e : ON.entrySet()) {
            if (!ClientBodies.near(e.getKey(), world, 1)) continue;
            for (Piece p : e.getValue()) {
                BlockPos c = BlockPos.containing(p.pose().local(world));
                if (p.cells.contains(c.asLong())) return space.getBlockState(p.base.offset(c));
            }
        }
        return null;
    }

    static @Nullable Piece in(int land) {
        return LANDS.get(land);
    }

    static @Nullable Piece get(int id) {
        return PIECES.get(id);
    }

    // ---- 收包 ----

    private static void drop(@Nullable Piece p) {
        if (p == null) return;
        p.close();
        SHIPS.remove(p);
        MOVING.remove(p);
        var on = ON.get(p.body);
        if (on != null && on.remove(p) && on.isEmpty()) ON.remove(p.body);
        if (LANDS.get(p.land) == p) {   // 同一块地已经换了新的一片就别动它的方块
            LANDS.remove(p.land);
            space.forget(p.land);
        }
        var e = p.entry();
        if (e != null) e.measure();
    }

    private static final class Inbox {
        final java.util.ArrayDeque<PieceSync.Page> pages = new java.util.ArrayDeque<>();
        final java.util.ArrayDeque<Runnable> after = new java.util.ArrayDeque<>();
        boolean complete;
        int id;
        final PieceSync.Section[] templates = new PieceSync.Section[32];
    }
    private static final java.util.LinkedHashMap<Integer,Inbox> incoming = new java.util.LinkedHashMap<>();

    public static void receive(PieceSync.Page page) {
        var f = page.part();
        if (space == null || !ClientBodies.BODIES.containsKey(f.body())) return;
        if (page.first()) incoming.put(f.piece(),new Inbox());
        Inbox box=incoming.get(f.piece());
        if (box==null) return;
        box.pages.add(page);
        if (box.pages.size()>24) applyPage(box);
    }

    private static void applyPage(Inbox box) {
        if (box.complete) {
            box.after.remove().run();
            if (box.after.isEmpty()) incoming.remove(box.id,box);
            return;
        }
        var page=box.pages.remove();
        var f=page.part();
        if (page.slot()>=0) {
            if (!f.sections().isEmpty()) box.templates[page.slot()]=f.sections().getFirst();
            else {
                var template=box.templates[page.slot()];
                if (template==null) throw new IllegalStateException("Missing piece template");
                f=new PieceSync.Full(f.body(),f.piece(),f.land(),f.local(),f.on(),f.skin(),f.decorative(),
                        List.of(new PieceSync.Section(page.at(),template.states())),f.data());
            }
        }
        apply(f,page.first(),page.last());
        if (page.last()) {
            box.id=f.piece();
            box.complete=true;
            if (box.after.isEmpty()) incoming.remove(box.id,box);
        }
    }

    private static void advancePages() {
        if (incoming.isEmpty()) return;
        long until=System.nanoTime()+1_500_000L;
        for (int i=0; i<4; ++i) {
            Inbox ready=null;
            for (Inbox box:incoming.values()) if (box.complete || !box.pages.isEmpty()) { ready=box; break; }
            if (ready==null) break;
            applyPage(ready);
            if (System.nanoTime()>=until) break;
        }
    }

    public static void receive(PieceSync.Full f) {
        incoming.remove(f.piece());
        apply(f,true,true);
    }

    private static void apply(PieceSync.Full f, boolean first, boolean last) {
        if (space == null || !ClientBodies.BODIES.containsKey(f.body())) return;
        Piece p;
        if (first) {
            if (draft != null && draft.body == f.body()) undraft();
            drop(PIECES.remove(f.piece()));
            space.forget(f.land());
            p = new Piece(f, PieceSync.base(space, f.land()));
            PIECES.put(p.id, p);
            ON.computeIfAbsent(p.body, k -> new ArrayList<>(1)).add(p);
            LANDS.put(p.land, p);
            SHIPS.add(p);
            if (!p.still) MOVING.add(p);
        } else {
            p=PIECES.get(f.piece());
            if (p==null || p.land!=f.land() || p.body!=f.body() || LANDS.get(p.land)!=p) return;
        }
        p.beginBatch();
        try {
            for (var s : f.sections()) {
                BlockPos o = SectionPos.of(s.at()).origin();
                boolean populated = false;
                for (int i = 0; i < 4096; i++) {
                    BlockState state = s.states().get(i & 15, i >> 8, i >> 4 & 15);
                    if (state.isAir()) continue;
                    BlockPos cell = o.offset(i & 15, i >> 8, i >> 4 & 15);
                    BlockPos at = p.base.offset(cell);
                    // 只在全量包刚新建的隐藏空间走快路径。区块仍维护高度与光照。
                    if (p.batch != null && !state.hasBlockEntity() && state.getFluidState().isEmpty()
                            && state.getBlock().getClass().getName().startsWith("net.minecraft.world.level.block.")
                            && !space.isOutsideBuildHeight(at)) {
                        if (space.getChunkAt(at).setBlockState(at, state, false) != null) {
                            p.put(cell,state);
                            populated = true;
                        }
                    } else space.setBlock(at, state, FLAGS);
                }
                if (populated) p.dirty(o, true);
            }
        } finally { p.finishBatch(); }
        for (var d : f.data()) data(p, d);
        p.settle();
        if (last) { p.arrive(); p.inherit(); }
    }

    public static void receive(PieceSync.Delta d) {
        Inbox box=incoming.get(d.piece());
        if (box!=null) { box.after.add(() -> apply(d)); return; }
        apply(d);
    }

    private static void apply(PieceSync.Delta d) {
        Piece p = PIECES.get(d.piece());
        if (p == null) return;
        if (d.cells().length > 1) p.beginBatch();
        try {
            for (int i = 0; i < d.cells().length; i++)
                space.real.setServerVerifiedBlockState(p.base.offset(BlockPos.of(d.cells()[i])), Block.stateById(d.states()[i]), FLAGS);
        } finally { p.finishBatch(); }
        for (var x : d.data()) data(p, x);
        for (var e : d.events()) {
            BlockPos at = p.base.offset(BlockPos.of(e.cell()));
            space.getBlockState(at).triggerEvent(space, at, e.a(), e.b());
        }
        p.settle();
    }

    public static void receive(PieceSync.Bend b) {
        Inbox box=incoming.get(b.piece());
        if (box!=null) { box.after.add(() -> apply(b)); return; }
        apply(b);
    }

    private static void apply(PieceSync.Bend b) {
        Piece p = PIECES.get(b.piece());
        if (p != null) p.bend(b.bend());
    }

    public static void receive(PieceSync.Air a) {
        Inbox box=incoming.get(a.piece());
        if (box!=null) { box.after.add(() -> apply(a)); return; }
        apply(a);
    }

    private static void apply(PieceSync.Air a) {
        Piece p = PIECES.get(a.piece());
        if (p != null) p.air.receive(a);
    }

    public static void receive(PieceSync.Gone g) {
        for (int id : g.pieces()) { incoming.remove(id); drop(PIECES.remove(id)); }
    }

    /** 不更新邻居：服务端算好的样子都会发过来。 */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private static void data(Piece p, PieceSync.Data d) {
        BlockPos at = p.base.offset(BlockPos.of(d.cell()));
        BlockEntity e = space.getBlockEntity(at);
        if (e == null && space.getBlockState(at).is(net.minecraft.world.level.block.Blocks.MOVING_PISTON)) {
            space.setBlockEntity(e = new PistonMovingBlockEntity(at, space.getBlockState(at)));   // 原版靠方块事件自己造
        }
        CompoundTag t = d.tag();
        if (e != null && t != null) e.handleUpdateTag(t, space.registryAccess());
        p.changed(BlockPos.of(d.cell()));
    }

    // ---- 原版直接给了船上坐标的 ----

    public static void move(net.minecraft.client.resources.sounds.AbstractSoundInstance s) {
        if (space == null) return;
        Ship on = FarZone.ship(space.real, BlockPos.containing(s.x, s.y, s.z));
        if (on == null) {
            Vec3 at = com.gaodynasty.gdynworld.internal.client.portal.ClientReach.heard(new Vec3(s.x, s.y, s.z));   // 自己隔着门敲的那一下，从门里传过来
            if (at == null) return;
            s.x = at.x;
            s.y = at.y;
            s.z = at.z;
            return;
        }
        Vec3 at = on.shown(new Vec3(s.x, s.y, s.z));
        com.gaodynasty.gdynworld.internal.client.sound.Acoustics.from(on.owner());
        s.x = at.x;
        s.y = at.y;
        s.z = at.z;
    }

    public static void move(net.minecraft.client.particle.Particle p) {
        if (space == null || !FarZone.far(p.x, p.z)) return;
        Ship s = FarZone.ship(space.real, BlockPos.containing(p.x, p.y, p.z));
        if (s == null) return;
        Vec3 in = new Vec3(p.x, p.y, p.z), at = s.shown(in), v = s.turned(in, new Vec3(p.xd, p.yd, p.zd));
        p.setPos(at.x, at.y, at.z);
        p.xo = at.x;
        p.yo = at.y;
        p.zo = at.z;
        p.xd = v.x;
        p.yd = v.y;
        p.zd = v.z;
    }

    /** 船上这一格是哪个物体的。 */
    static @Nullable ClientBodies.Entry owner(BlockPos at) {
        Ship s = space == null || !FarZone.far(at) ? null : FarZone.ship(space.real, at);
        return s == null ? null : ClientBodies.BODIES.get(s.owner());
    }

    /** 选中框、裂纹这类贴着船画的：骑在传送门上就两边各画一次。 */
    public static void each(BlockPos at, Vec3 cam, Runnable draw, Runnable flush) {
        ClientHalves.each(owner(at), cam, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true), draw, flush);
    }

    /** 画船上的一格之前：坐标系挪过去，原点在那一格的角上。不是船上的返回 false，什么都不动。 */
    public static boolean enter(PoseStack stack, BlockPos at, Vec3 cam) {
        Piece p = space == null || !FarZone.far(at) ? null : in(PieceSync.land(at));
        var pose = p == null ? null : p.shown(Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true));
        if (pose == null) return false;
        push(stack, pose, p.sag(Vec3.atLowerCornerOf(at.subtract(p.base))), cam);
        return true;
    }

    /** 挖到一半的裂纹，自己的和别人的。 */
    @SubscribeEvent
    static void beginFrame(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre event) {
        advancePages();
        RestMeshes.beginFrame();
    }

    private static void cracks(PoseStack stack, Vec3 cam) {
        var mc = Minecraft.getInstance();
        var buffers = mc.renderBuffers().crumblingBufferSource();
        if (space == null || mc.levelRenderer.destructionProgress.isEmpty()) return;
        boolean any = false;
        long deadline = System.nanoTime() + 750_000L;
        int drawn = 0, scanned = 0;
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(true);
        for (var e : mc.levelRenderer.destructionProgress.long2ObjectEntrySet()) {
            if (drawn >= 32 || ((drawn > 0 || (++scanned & 31) == 0) && System.nanoTime() >= deadline)) break;
            if (e.getValue().isEmpty()) continue;
            long key = e.getLongKey();
            if (!FarZone.far(BlockPos.getX(key) >> 4, BlockPos.getZ(key) >> 4)) continue;
            BlockPos at = BlockPos.of(key);
            if (ClientBodies.part(PartCell.index(space, at)) instanceof ClientBodies.Part p) {
                drawn++;
                any = true;
                int much = e.getValue().last().getProgress();
                ClientHalves.each(ClientBodies.BODIES.get(p.owner()), cam, partial, () -> p.crack(stack, cam, much), buffers::endBatch);
                continue;
            }
            Piece on = in(PieceSync.land(at));
            if (on == null) continue;
            var pose = on.shown(partial);
            if (pose == null || pose.world(Vec3.atCenterOf(at.subtract(on.base))).distanceToSqr(cam) > 48*48) continue;
            drawn++;
            BlockState state = space.getBlockState(at);
            ClientHalves.each(on.entry(), cam, partial, () -> {
            if (!enter(stack, at, cam)) return;
            var to = new com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator(buffers.getBuffer(net.minecraft.client.resources.model.ModelBakery.DESTROY_TYPES.get(e.getValue().last().getProgress())), stack.last(), 1);
            mc.getBlockRenderer().renderBreakingTexture(state, at, space, stack, to, space.getModelData(at));
            stack.popPose();
            }, buffers::endBatch);
            any = true;
        }
        if (any) buffers.endBatch();
    }

    // ---- 每刻 ----

    static void tick() {
        advancePages();
        var mc = Minecraft.getInstance();
        if (space == null || PIECES.isEmpty() || mc.isPaused() || mc.player == null || !space.tickRateManager().runsNormally()) return;
        if (draft != null && --draftLeft <= 0) undraft();
        space.tick();
        for (Piece p : PIECES.values()) {
            p.settle();
            if (p.still) {
                if (p.relight) p.light();
            } else p.air.tick();
            p.age++;
            if (p.home && !p.athome()) p.leave();
            var e = p.entry();
            if (!p.still) p.rest(e);
            if (p.feel() && e != null) e.measure();
            if (e != null && e.now.position().distanceTo(mc.player.position()) < e.radius + 32) space.animate(p);
        }
    }

    // ---- 画 ----

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        boolean solid = event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES, clear = event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS;
        boolean early = event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY;
        if (early) Shades.flush();   // 接下来原版就要挑区段去编译
        if (!solid && !clear && !early || PIECES.isEmpty()) return;
        var mc = Minecraft.getInstance();
        if (space == null || mc.level != space.real) return;
        Vec3 cam = event.getCamera().getPosition();
        if (early) {
            // 刚从地图上拿起来的当场画好：地图上那格这一帧就要没了，晚一帧就会闪一下
            for (Piece p : MOVING) if (p.home && p.age <= 2) {
                if (p.relight) p.light();
                var eye = p.pose().local(cam);
                for (var s : p.sections.long2ObjectEntrySet()) if (s.getValue().dirty) s.getValue().build(space, eye.subtract(Vec3.atLowerCornerOf(BlockPos.of(s.getLongKey()))), p.look());
            }
            return;
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        int stitched = com.gaodynasty.gdynworld.internal.client.fx.TerrainAtlas.generation();
        if (materials != TerrainMaterials.version() || atlas != stitched) {   // 光影给方块编的号变了，或者贴图重排了
            materials = TerrainMaterials.version();
            atlas = stitched;
            for (Piece p : PIECES.values()) {
                p.stir();
                for (PieceMesh m : p.sections.values()) m.invalidate();
            }
            for (var s : StillMeshes.ALL.values()) s.mesh.dirty = true;
        }
        long until = System.nanoTime() + BUDGET;
        var cuts = ClientHalves.all(partial);
        cuts.keySet().forEach(ClientBodies.Entry::stir);
        if (solid) { PieceMesh.frameBudget(); RestMeshes.refresh(until); }
        paint(event, solid, partial, until, cuts.isEmpty() ? MOVING : MOVING.stream().filter(p -> !cuts.containsKey(p.entry())).toList(), true, true);
        // 隔着传送门的：两处各画一次，在门面切开
        cuts.forEach((e, views) -> {
            var own = MOVING.stream().filter(p -> p.entry() == e).toList();
            if (!own.isEmpty()) for (var v : views) {
                v.clip(cam, event.getModelViewMatrix(), event.getProjectionMatrix());
                try {
                    ClientBodies.as(e, v, () -> paint(event, solid, partial, until, own, false, v == views.getFirst()));
                } finally {
                    com.gaodynasty.gdynworld.internal.client.fx.Clip.off();
                }
            }
        });
        if (solid) cracks(event.getPoseStack(), cam);
    }

    private static void paint(RenderLevelStageEvent event, boolean solid, float partial, long until, java.util.Collection<Piece> pieces, boolean stills, boolean light) {
        var mc = Minecraft.getInstance();
        Vec3 cam = event.getCamera().getPosition();
        boolean clear = !solid;
        var view = new Matrix4f(event.getModelViewMatrix());
        record Seen(PieceMesh mesh, Matrix4f at, double distance) {}
        List<Seen> seen = new ArrayList<>();
        PoseStack stack = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        if (stills) for (var s : StillMeshes.ALL.values()) {
            Vec3 middle = s.origin.add(s.mesh.middle());
            if (middle.distanceTo(cam) > SIGHT + 14) continue;
            double wide = 2 * s.mesh.radius() + 0.1;
            // 从没画过的不知道有多大，先画了再说
            if (!s.mesh.dirty && !event.getFrustum().isVisible(net.minecraft.world.phys.AABB.ofSize(middle, wide, wide, wide))) continue;
            if (solid && s.mesh.dirty && System.nanoTime() < until) s.build(space, cam);
            Vec3 at = s.origin.subtract(cam);
            seen.add(new Seen(s.mesh, new Matrix4f().translate((float) at.x, (float) at.y, (float) at.z), s.origin.add(s.mesh.middle()).distanceTo(cam)));
        }
        var rested = stills && solid ? RestMeshes.seen(event.getFrustum(), cam, SIGHT + 14) : List.<RestMeshes.Cell>of();
        for (Piece p : pieces) {
            if (p.rests && solid && p.gathered()) continue;
            if (clear && !p.clear()) continue;
            var e = p.entry();
            if (e == null || e.now.position().distanceTo(cam) > SIGHT + e.radius || e.as == null && e.surface != null && !event.getFrustum().isVisible(e.surface.bounds().inflate(1))) continue;
            if (e.as == null && e.surface != null && com.gaodynasty.gdynworld.internal.client.fx.terrain.Unseen.hides(~e.id, e.surface.bounds(), cam)) continue;
            var pose = p.shown(partial);
            if (solid && p.relight) p.light();
            if (solid) p.ease();
            var eye = pose.local(cam);
            for (var s : p.sections.long2ObjectEntrySet()) {
                PieceMesh m = s.getValue();
                if (solid && m.rest != null && m.rest.in) continue;
                Vec3 origin = Vec3.atLowerCornerOf(BlockPos.of(s.getLongKey()));
                if (solid && m.dirty && System.nanoTime() < until) m.rebuild(space, p, BlockPos.of(s.getLongKey()), eye.subtract(origin), pose, origin);
                if (solid && m.fading()) m.fade(System.nanoTime());
                Vec3 middle = pose.world(origin.add(m.middle())), at = pose.world(origin).subtract(cam);
                double wide = 2 * m.radius() + 2;   // 多一格：压弯了会超出去一点
                if (!event.getFrustum().isVisible(net.minecraft.world.phys.AABB.ofSize(middle, wide, wide, wide))) continue;
                if (solid && light) m.light(space.real, pose, origin);
                seen.add(new Seen(m, new Matrix4f().translate((float) at.x, (float) at.y, (float) at.z).rotate(new Quaternionf(pose.rotation())), middle.distanceTo(cam)));
            }
        }
        if (solid) {
            var to = ObjectPasses.beginScene("pieces", buffers);
            try {
                for (Piece p : pieces) {
                    if (!p.busy()) continue;
                    var pose = p.shown(partial);
                    if (pose != null) for (PieceMesh m : p.sections.values()) for (BlockPos at : m.entities)
                        entity(p, at, pose, cam, partial, stack, to, () -> p.home ? LevelRenderer.getLightColor(space.real, at.subtract(p.base).offset(p.skin)) : m.world((float) (at.getX() & 15) + 0.5F, (float) (at.getY() & 15) + 0.5F, (float) (at.getZ() & 15) + 0.5F));
                }
                if (stills) for (var s : StillMeshes.ALL.values()) if (s.origin.distanceTo(cam) < NEAR + 28) for (var x : s.entities) {
                    var pose = x.piece().pose();
                    entity(x.piece(), x.at(), pose, cam, partial, stack, to, () -> StillMeshes.light(space.real, pose.world(Vec3.atCenterOf(x.at().subtract(x.piece().base)))));
                }
            } finally {
                if (to != buffers) ObjectPasses.end();
            }
        }
        if (solid) buffers.endBatch();
        if (solid) for (Piece p : pieces) {
            var pose = p.shown(partial);
            if (pose != null) p.air.render(pose, cam, stack, buffers);
        }
        if (clear) seen.sort((a, b) -> Double.compare(b.distance, a.distance));
        for (RenderType type : RenderType.chunkBufferLayers()) {
            if (PieceMesh.clear(type) != clear || seen.stream().noneMatch(s -> s.mesh.has(type)) && !RestMeshes.has(rested, type)) continue;
            PieceMesh.begin(type);
            var shader = TerrainPasses.chooseBody(type);
            if (shader == null) RestMeshes.blocks(rested, type, null, view, event.getProjectionMatrix(), cam);   // 先画：下面会改雾
            if (shader == null) for (Seen s : seen) s.mesh.draw(type, new Matrix4f(view).mul(s.at), event.getProjectionMatrix(), (float) s.distance);
            else {
                shader.safeGetUniform("ChunkOffset").set(0F, 0F, 0F);
                TerrainPasses.beginDraw();
                try {
                    RestMeshes.blocks(rested, type, shader, view, event.getProjectionMatrix(), cam);
                    if (seen.size() > 1 && com.gaodynasty.gdynworld.internal.config.GdynClientConfig.pieceBatch()
                            && seen.stream().allMatch(s -> s.mesh.batchable(type))) {
                        var body = shader.getUniform("BodyMat");
                        shader.setDefaultUniforms(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,
                                view, event.getProjectionMatrix(), net.minecraft.client.Minecraft.getInstance().getWindow());
                        try {
                            shader.apply();
                            boolean merge = solid && seen.size() >= 12 && type == RenderType.solid();
                            int submitted = 0;
                            if (merge && seen.size() >= 24 && PieceArena.begin(shader)) {
                                for (Seen s : seen) if (s.mesh.indirect(type,s.at,true)) ++submitted;
                                if (submitted < 12 || !PieceArena.flush()) submitted = 0;
                            }
                            if (merge && fragments == null) fragments = new PieceMesh.Stream();
                            for (Seen s : seen) if (s.mesh.has(type)) {
                                if (submitted > 0 && s.mesh.indirect(type,s.at,false)) {
                                    --submitted;
                                    continue;
                                }
                                if (merge && fragments.append(s.mesh,type,s.at)) continue;
                                body.set(s.at);
                                body.upload();
                                s.mesh.draw(type);
                            }
                            if (merge) fragments.flush(shader);
                        } finally {
                            PieceArena.discard();
                            if (fragments != null) fragments.discard();
                            shader.clear();
                        }
                    } else for (Seen s : seen) s.mesh.draw(type, shader, view, event.getProjectionMatrix(), s.at);
                } finally {
                    shader.getUniform("BodyMat").set(new Matrix4f());
                    TerrainPasses.endDraw();
                }
            }
            PieceMesh.end(type);
        }
    }

    /** 世界的这一段要重画了。 */
    public static void world(int x, int y, int z) {
        StillMeshes.world(x, y, z);
        RestMeshes.world(x, y, z);
        for (Piece p : MOVING) if (p.home && p.age > 3) for (var s : p.sections.long2ObjectEntrySet()) {
            BlockPos o = BlockPos.of(s.getLongKey()).offset(p.skin);
            if (o.getX() - 1 >> 4 <= x && o.getX() + 16 >> 4 >= x && o.getY() - 1 >> 4 <= y && o.getY() + 16 >> 4 >= y && o.getZ() - 1 >> 4 <= z && o.getZ() + 16 >> 4 >= z) {
                s.getValue().invalidate();
                p.stir();
            }
        }
    }

    public static boolean any() {
        return !PIECES.isEmpty();
    }

    /** 画进阴影和额外视图。{@code each} 收到这一段的姿态（相对 {@code eye}），设好 uniform 返回 true 才画。 */
    public static void shadow(Vec3 eye, double reach, RestMeshes.Shadow each) {
        var mc = Minecraft.getInstance();
        if (PIECES.isEmpty() || space == null || mc.level != space.real) return;
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(true);
        boolean any = RestMeshes.shadow(eye, reach, each);
        for (var s : StillMeshes.ALL.values()) {
            if (s.origin.add(s.mesh.middle()).distanceTo(eye) > reach + s.mesh.radius()) continue;
            Vec3 at = s.origin.subtract(eye);
            if (!each.test(new Matrix4f().translate((float) at.x, (float) at.y, (float) at.z), SECTION)) continue;
            s.mesh.draw(RenderType.solid());
            s.mesh.draw(RenderType.cutoutMipped());
            s.mesh.draw(RenderType.cutout());
            any = true;
        }
        for (Piece p : MOVING) {
            if (p.rests && p.gathered()) continue;
            var pose = p.shown(partial);
            if (pose == null) continue;
            for (var s : p.sections.long2ObjectEntrySet()) {
                PieceMesh m = s.getValue();
                if (m.rest != null && m.rest.in) continue;
                Vec3 origin = Vec3.atLowerCornerOf(BlockPos.of(s.getLongKey()));
                if (pose.world(origin.add(m.middle())).distanceTo(eye) > reach + m.radius()) continue;
                Vec3 at = pose.world(origin).subtract(eye);
                if (!each.test(new Matrix4f().translate((float) at.x, (float) at.y, (float) at.z).rotate(new Quaternionf(pose.rotation())), SECTION)) continue;
                m.draw(RenderType.solid());
                m.draw(RenderType.cutoutMipped());
                m.draw(RenderType.cutout());
                any = true;
            }
        }
        if (any) com.mojang.blaze3d.vertex.VertexBuffer.unbind();
    }

    static void push(PoseStack stack, Colliders.Pose pose, Vec3 cell, Vec3 cam) {
        Vec3 at = pose.world(cell).subtract(cam);
        stack.pushPose();
        stack.translate(at.x, at.y, at.z);
        stack.mulPose(new Quaternionf(pose.rotation()));
    }

    /** 箱子、告示牌、活塞推着的方块。 */
    private static void entity(Piece p, BlockPos at, Colliders.Pose pose, Vec3 cam, float partial, PoseStack stack, MultiBufferSource buffers, java.util.function.IntSupplier world) {
        BlockEntity e = space.getBlockEntity(at);
        if (e == null || BROKEN.contains(e.getType())) return;
        BlockEntityRenderer<BlockEntity> r = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(e);
        Vec3 cell = Vec3.atLowerCornerOf(at.subtract(p.base)), middle = pose.world(cell.add(0.5, 0.5, 0.5));
        if (r == null || middle.distanceTo(cam) > NEAR) return;
        int own = LevelRenderer.getLightColor(space, at);
        push(stack, pose, p.sag(cell), cam);
        try {
            r.render(e, partial, stack, buffers, PieceMesh.mix(own, world.getAsInt()), OverlayTexture.NO_OVERLAY);
        } catch (RuntimeException x) {
            BROKEN.add(e.getType());
            LogUtils.getLogger().error("Cannot draw {} on a body", e.getType(), x);
        }
        stack.popPose();
    }
}
