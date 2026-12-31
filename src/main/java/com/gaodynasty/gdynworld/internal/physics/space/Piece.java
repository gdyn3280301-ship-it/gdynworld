package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.internal.physics.solver.Stress;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.ClipContext;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/** {@link BlockPiece} 的服务端实现：一直挂在隐藏世界里，物体冻住（区块没加载）时收回。 */
public final class Piece implements BlockPiece, Building.Patch {
    private static final AtomicInteger IDS = new AtomicInteger();
    /** 只改方块和告诉客户端，不碰邻居、不掉东西。 */
    static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    /** 网络包里的编号，只在这次运行里用。 */
    public final int net = IDS.incrementAndGet();
    long attachmentOrder; // Zero while detached. Preserve ties in space.pieces() order.
    private final BodyBase body;
    private final Pose local;
    private final SpaceBlocks blocks;
    private final SpaceLevel space;
    private java.util.UUID identity = java.util.UUID.randomUUID();
    @Override public java.util.UUID pieceId() { return identity; }

    public final PieceShape shape = new PieceShape();
    /** 里面围出来的房间。 */
    public final com.gaodynasty.gdynworld.internal.physics.air.PieceAir air = new com.gaodynasty.gdynworld.internal.physics.air.PieceAir(this);
    /** 从哪个零件上盖起来的，空串是物体本身。那个零件掉了，这上面没别的地方连着的方块跟它走。 */
    public final String on;
    /** 有方块的格子，和自动补的模型表面。 */
    private final LongLinkedOpenHashSet cells = new LongLinkedOpenHashSet();
    private final LongOpenHashSet hull = new LongOpenHashSet();
    /** 还没算进碰撞形状的、还没发给客户端的。 */
    private final LongLinkedOpenHashSet stale = new LongLinkedOpenHashSet(), unsent = new LongLinkedOpenHashSet();
    private final List<PieceSync.Event> events = new ArrayList<>(0);
    private @Nullable PieceLight light;
    private boolean closed;
    private Pose pose;
    private Pose posed;

    public Piece(BodyBase body, Pose local, String on) {
        this(body, local, on, new SpaceBlocks());
    }

    private Piece(BodyBase body, Pose local, String on, SpaceBlocks blocks) {
        shape.grid.owner = this;
        this.on = on;
        this.body = body;
        this.local = local;
        this.blocks = blocks;
        space = SpaceLevel.of(body.level());
        blocks.piece = this;
        try {
            space.attach(blocks);
        } catch (RuntimeException error) {
            if (blocks.here()) space.detach(blocks);
            blocks.piece = null;
            throw error;
        }
        for (var e : blocks.sections.long2ObjectEntrySet()) {
            if (e.getValue().hasOnlyAir()) continue;
            int x = SectionPos.x(e.getLongKey()) << 4, y = SectionPos.y(e.getLongKey()) << 4, z = SectionPos.z(e.getLongKey()) << 4;
            for (int i = 0; i < 4096; i++) {
                BlockState s = e.getValue().getBlockState(i & 15, i >> 8, i >> 4 & 15);
                if (s.isAir()) continue;
                long c = BlockPos.asLong(x + (i & 15), y + (i >> 8), z + (i >> 4 & 15));
                (HullBlock.is(s) ? hull : cells).add(c);
            }
        }
        stale.addAll(cells);
    }

    /** 从世界里拿起来的：第 (0,0,0) 格原来在哪。草地颜色、石头贴图转几下按那里算，拿起来、断开都不会变样。别处来的是 null。 */
    public @Nullable BlockPos skin;

    private long[] sampled;
    private int sampledVersion = -1;

    /** 随便一格有方块的。 */
    public @Nullable BlockPos sample(net.minecraft.util.RandomSource random) {
        if (sampledVersion != shape.version) {
            sampledVersion = shape.version;
            sampled = shape.strong.keySet().toLongArray();
        }
        return sampled.length == 0 ? null : BlockPos.of(sampled[random.nextInt(sampled.length)]);
    }

    /** 坏了的格子。 */
    public final com.gaodynasty.gdynworld.internal.physics.damage.Wear wear = new com.gaodynasty.gdynworld.internal.physics.damage.Wear(this::networkChanged);

    // Per-level server-thread queues. No retained player, world or BodySync reference.
    private java.util.BitSet network, airNetwork;
    private int networkSlot;
    public void trackChanges(int slot,java.util.BitSet changes,java.util.BitSet water) {
        networkSlot=slot;
        network=changes;
        airNetwork=water;
    }
    private void networkChanged() { if (network!=null) network.set(networkSlot); }
    public void airChanged() { if (airNetwork!=null) airNetwork.set(networkSlot); }

    /** 这一刻坏得不一样了的，没有是 null。{@code all}：刚看见的人要全部。 */
    public com.gaodynasty.gdynworld.internal.physics.damage.@Nullable WearPayload worn(boolean all) {
        long[] at = all ? wear.all() : wear.changed();
        return at == null || at.length == 0 ? null : com.gaodynasty.gdynworld.internal.physics.damage.WearPayload.of(wear, at, base());
    }

    public static Piece load(BodyBase body, Pose local, CompoundTag t) {
        var p = new Piece(body, local, t.getString("on"), SpaceBlocks.load(t, body.level().registryAccess().registryOrThrow(Registries.BIOME)));
        try {
            if (t.hasUUID("pieceId")) p.identity = t.getUUID("pieceId");
            if (t.contains("decorative")) {
                var types = new java.util.HashSet<Block>();
                for (Tag tag : t.getList("decorative", Tag.TAG_STRING)) {
                    var id = ResourceLocation.tryParse(tag.getAsString());
                    if (id != null) BuiltInRegistries.BLOCK.getOptional(id).ifPresent(types::add);
                }
                p.shape.decorative = java.util.Set.copyOf(types);
            }
            p.air.load(t);
            p.wear.load(t, "worn");
            if (t.contains("skin")) p.skin = BlockPos.of(t.getLong("skin"));
            int[] dents = t.getIntArray("dents");
            p.dents = new float[dents.length];
            for (int i = 0; i < dents.length; i++) p.dents[i] = Float.intBitsToFloat(dents[i]);
            return p;
        } catch (RuntimeException e) {
            p.close();
            throw e;
        }
    }

    public CompoundTag save() {
        CompoundTag t = blocks.save();
        t.putUUID("pieceId",identity);
        if (!on.isEmpty()) t.putString("on", on);
        if (!shape.decorative.isEmpty()) {
            ListTag types = new ListTag();
            for (Block block : shape.decorative) types.add(StringTag.valueOf(BuiltInRegistries.BLOCK.getKey(block).toString()));
            t.put("decorative", types);
        }
        air.save(t);
        wear.save(t, "worn");
        if (skin != null) t.putLong("skin", skin.asLong());
        if (dents.length > 0) {
            int[] raw = new int[dents.length];
            for (int i = 0; i < raw.length; i++) raw[i] = Float.floatToRawIntBits(dents[i]);
            t.putIntArray("dents", raw);
        }
        return t;
    }

    // ---- 接口 ----

    @Override public BodyBase body() { return body; }
    @Override public Pose local() { return local; }
    @Override public SpaceLevel level() { return space; }
    @Override public int size() { return cells.size(); }

    @Override public SpaceLevel space() { return space; }
    @Override public BlockPos base() { return space.base(blocks); }
    @Override public String on() { return on; }
    @Override public int owner() { return body.net; }
    @Override public Vec3 middle() { return body.position(); }
    @Override public double radius() { return body.radius; }
    @Override public com.gaodynasty.gdynworld.internal.portal.Fold fold() { return body.fold(); }
    @Override public boolean there() { return body.active() && body.simulated(); }

    @Override public Pose pose() {
        Pose now = body.pose();
        if (posed != now) {
            pose = BlockPiece.super.pose();
            posed = now;
        }
        return pose;
    }

    private void running() {
        if (closed) throw new IllegalStateException("These blocks are gone");
        wake();
    }

    /** 挂回隐藏世界。 */
    public void wake() {
        if (!closed && !blocks.here()) space.attach(blocks);
    }

    /** 停下，收回数据。 */
    public void sleep() {
        if (blocks.here()) space.detach(blocks);
    }

    @Override public BlockPos at(BlockPos cell) {
        running();
        return space.base(blocks).offset(cell);
    }

    @Override public BlockPos cell(BlockPos at) {
        running();
        return at.subtract(space.base(blocks));
    }

    @Override public BlockState get(BlockPos cell) {
        BlockState s = blocks.get(cell);
        return HullBlock.is(s) ? Blocks.AIR.defaultBlockState() : s;
    }

    @Override public void set(BlockPos cell, BlockState state) {
        support(cell);
        space.setBlockAndUpdate(at(cell), state);
    }

    @Override public void destroy(BlockPos cell, boolean drop) {
        if (!get(cell).isAir()) space.destroyBlock(at(cell), drop);
    }

    @Override public void each(BiConsumer<BlockPos, BlockState> action) {
        for (long c : cells.toLongArray()) {
            BlockPos p = BlockPos.of(c);
            BlockState s = get(p);
            if (!s.isAir()) action.accept(p, s);
        }
    }

    // ---- 换算 ----

    PieceLight light() {
        if (light == null) {
            if (cells.isEmpty()) return PieceLight.OPEN;
            var low = new BlockPos.MutableBlockPos(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
            var high = new BlockPos.MutableBlockPos(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE);
            for (long c : cells) {
                int x = BlockPos.getX(c), y = BlockPos.getY(c), z = BlockPos.getZ(c);
                low.set(Math.min(low.getX(), x), Math.min(low.getY(), y), Math.min(low.getZ(), z));
                high.set(Math.max(high.getX(), x), Math.max(high.getY(), y), Math.max(high.getZ(), z));
            }
            light = PieceLight.of(space, space.base(blocks), low, high);
        }
        return light;
    }

    public record Hit(BlockPos cell, Direction face, Vec3 point, Vec3 normal) {}

    /** 真实世界里的一段射线碰到的第一格，按碰撞形状。 */
    public @Nullable Hit clip(Vec3 from, Vec3 to) {
        if (!blocks.here()) return null;
        Vec3 way = to.subtract(from).normalize();
        var found = trace(from, way, to.distanceTo(from), (a, b) -> space.clip(new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty())));
        if (found == null) return null;
        var hit = found.hit();
        return new Hit(cell(hit.getBlockPos()), hit.getDirection(), from.add(way.scale(found.distance())), direction(hit.getDirection()));
    }

    // ---- 靠着模型 ----

    private boolean backed(BlockPos cell, Direction d) {
        if (body.still() && Layers.touching(space.owner(), pose().world(Vec3.atLowerCornerOf(cell)), d) >= 0.5) return true;
        return Building.backed(local, body.shape().boxes(), cell, d);
    }

    @Override public it.unimi.dsi.fastutil.longs.LongIterable filled() {
        return cells;
    }

    @Override public PieceShape solid() {
        return shape;
    }

    @Override public void support(BlockPos cell) {
        BlockPos at = at(cell);
        for (Direction d : Direction.values()) {
            BlockPos n = at.relative(d);
            if (!space.getBlockState(n).isAir() || !backed(cell, d)) continue;
            space.setBlock(n, HullBlock.state(), QUIET);
            hull.add(cell.relative(d).asLong());
        }
    }

    /** 模型零件变了，或者旁边的方块没了：多余的表面去掉，靠着它的火把会自己掉。 */
    private void tidy(boolean all) {
        if (hull.isEmpty()) return;
        for (long h : hull.toLongArray()) {
            BlockPos c = BlockPos.of(h);
            boolean used = false, held = false;
            for (Direction d : Direction.values()) {
                BlockPos n = c.relative(d);
                if (!cells.contains(n.asLong())) continue;
                used = true;
                if (all && backed(n, d.getOpposite())) held = true;
            }
            if (used && (held || !all)) continue;
            hull.remove(h);
            if (HullBlock.is(blocks.get(c))) space.setBlock(at(c), Blocks.AIR.defaultBlockState(), used ? Block.UPDATE_ALL : QUIET);
        }
    }

    /** 物体的盒子变了。 */
    public void rebacked() {
        if (blocks.here()) tidy(true);
    }

    // ---- 变了 ----

    /** 隐藏世界里这一格换了方块。 */
    void changed(BlockPos at) {
        long c = cell(at).asLong();
        BlockState now = space.getBlockState(at);
        if (now.isAir() || HullBlock.is(now)) cells.remove(c);
        else {
            if (cells.add(c) && body.still()) Layers.added(this, c);
            hull.remove(c);
        }
        stale.add(c);
        unsent.add(c);
        networkChanged();
        light = null;
        body.blocksChanged();
    }

    @Override public Vec3 velocityAt(Vec3 real) {
        return body.velocityAt(real);
    }

    /** 脚本改了某种方块滑不滑。 */
    public void reskin() {
        stale.addAll(cells);
        body.blocksChanged();
    }

    /** 方块没换，方块实体要重发（告示牌的字、唱片机）。 */
    void updated(BlockPos at) {
        unsent.add(cell(at).asLong());
        networkChanged();
    }

    void event(BlockPos at, Block block, int a, int b) {
        // 活塞推的过程已经当方块发了，再放一遍会推两次
        if (!(block instanceof PistonBaseBlock)) {
            events.add(new PieceSync.Event(cell(at).asLong(), block, a, b));
            networkChanged();
        }
    }

    /** 把变了的格子算进碰撞形状，返回要不要重建物体。求解器闲着的时候调。 */
    public boolean settle() {
        if (stale.isEmpty()) return false;
        running();   // 冻着的也得醒一下才看得到方块，算完由物体放回去睡
        for (long c : stale) if (shape.strong.containsKey(c)) gone.add(c);
        tidy(false);
        boolean any = shape.refresh(space, space.base(blocks), stale);
        stale.clear();
        gone.removeIf((long c) -> shape.strong.containsKey(c));
        return any;
    }

    private final it.unimi.dsi.fastutil.longs.LongArrayList gone = new it.unimi.dsi.fastutil.longs.LongArrayList(0);

    /** 刚才挖掉的那些让哪几块和其余的断开了。{@link #settle} 以后调。 */
    public List<it.unimi.dsi.fastutil.longs.LongList> cuts() {
        if (body.still()) gone.clear();   // 和地上的方块一样，悬着就悬着
        if (gone.isEmpty()) return List.of();
        List<it.unimi.dsi.fastutil.longs.LongList> out = new ArrayList<>(Cuts.find(shape.strong.keySet(), gone, local, body.shape().boxes(), hull));
        // 活塞推完方块还会再变一次，到时候接着算
        if (!out.removeIf(this::sliding)) gone.clear();
        return out;
    }

    /** 里面有活塞正推着的，还不是一块真方块，不能单独拿走。 */
    public boolean sliding(it.unimi.dsi.fastutil.longs.LongList part) {
        for (long c : part) if (blocks.get(BlockPos.of(c)).is(Blocks.MOVING_PISTON)) return true;
        return false;
    }

    /** 这一格贴着模型零件，靠它撑着。 */
    public boolean onModel(BlockPos cell, List<Colliders.Box> model) {
        return onModel(shape, local, cell, model);
    }

    public static boolean onModel(PieceShape shape, Pose local, BlockPos cell, List<Colliders.Box> model) {
        for (Direction d : Direction.values()) if (!shape.strong.containsKey(cell.relative(d).asLong()) && Building.backed(local, model, cell, d)) return true;
        return false;
    }

    /**
     * 这些格子断开了，变成单独的物体，带着当时的速度；箱子里的东西、机器里的进度跟着走。挂在上面的火把、红石也跟着，
     * 两边都挨着的留下，没东西靠了原版会让它掉。摆过去的时候自己没了（TNT 点着了）就返回 null。
     */
    public @Nullable BodyBase sever(it.unimi.dsi.fastutil.longs.LongList part, com.gaodynasty.gdynworld.api.physics.Bodies.Builder spec) {
        return sever(part,spec,false);
    }

    /** An explicit single-cell transfer must not take its neighbours or clear a failed spawn. */
    public @Nullable BodyBase release(BlockPos cell, com.gaodynasty.gdynworld.api.physics.Bodies.Builder spec) {
        if (closed() || !cells.contains(cell.asLong()) || !(shape.mass(cell) > 0)
                || get(cell).hasBlockEntity() || !shape.strong.containsKey(cell.asLong())) return null;
        return sever(it.unimi.dsi.fastutil.longs.LongLists.singleton(cell.asLong()),spec,true);
    }

    private @Nullable BodyBase sever(it.unimi.dsi.fastutil.longs.LongList part,
            com.gaodynasty.gdynworld.api.physics.Bodies.Builder spec, boolean single) {
        var going = new LongLinkedOpenHashSet(part);
        if (!single) for (long c : part) for (Direction d : Direction.values()) {
            BlockPos n = BlockPos.of(c).relative(d);
            long k = n.asLong();
            if (!cells.contains(k) || shape.strong.containsKey(k) || going.contains(k)) continue;
            boolean stays = false;
            for (Direction e : Direction.values()) {
                long m = n.relative(e).asLong();
                stays |= shape.strong.containsKey(m) && !going.contains(m);
            }
            if (!stays) going.add(k);
        }
        // 新的原点放在这一块中间
        double x = 0, y = 0, z = 0, mass = 0;
        Vec3 heavy = Vec3.ZERO;
        for (long c : part) {
            BlockPos p = BlockPos.of(c);
            double m = shape.mass(p);
            x += p.getX();
            y += p.getY();
            z += p.getZ();
            mass += m;
            heavy = heavy.add(Vec3.atCenterOf(p).scale(m));
        }
        BlockPos o = BlockPos.containing(x / part.size(), y / part.size(), z / part.size());
        Pose at = pose();
        spec.at(at.world(Vec3.atLowerCornerOf(o))).rotation(at.rotation()).velocity(body.velocityAt(at.world(heavy.scale(1 / mass))), body.spin());
        var states = new java.util.HashMap<BlockPos, BlockState>();
        for (long c : going) states.put(BlockPos.of(c).subtract(o), blocks.get(BlockPos.of(c)));
        BodyBase made;
        try {
            made = (BodyBase) spec.decorative(shape.decorative).blocks(new Pose(Vec3.ZERO), states).spawn();
        } catch (IllegalArgumentException e) {
            made = null;
        }
        if (made == null) return null;
        body.inheritMotion(made);
        Piece next = made.pieces().get(0);
        hand(next, going, o);
        if (skin != null) next.skin = skin.offset(o);
        next.dents = dents.clone();
        for (int i = 0; i < next.dents.length; i += 7) {
            int a = (int) next.dents[i];
            int[] off = {o.getX(), o.getY(), o.getZ()};
            for (int d = 0; d < 3; d++) next.dents[i + 1 + d] -= off[(a + d) % 3];
        }
        // 先清掉方块实体再拆，箱子里的东西才不会撒两份
        for (long c : going) {
            BlockPos from = at(BlockPos.of(c));
            space.removeBlockEntity(from);
            space.setBlock(from, Blocks.AIR.defaultBlockState(), QUIET | Block.UPDATE_MOVE_BY_PISTON);
        }
        // 留下的邻居按原版的规矩知道一声：栅栏收回去，没墙靠的火把掉下来
        for (long c : going) {
            BlockPos p = BlockPos.of(c);
            boolean edge = false;
            for (Direction d : Direction.values()) edge |= cells.contains(p.relative(d).asLong());
            if (!edge) continue;
            Blocks.AIR.defaultBlockState().updateNeighbourShapes(space, at(p), Block.UPDATE_ALL);
            space.blockUpdated(at(p), Blocks.AIR);
        }
        transfer(next,BlockPos.ZERO.subtract(o),going);
        return made;
    }

    private void transfer(Piece next,BlockPos offset,it.unimi.dsi.fastutil.longs.LongSet cells) {
        var signal=com.gaodynasty.gdynworld.api.physics.Bodies.PIECE_TRANSFER;
        if (!signal.listened() || cells.isEmpty()) return;
        signal.emit(new com.gaodynasty.gdynworld.api.physics.Bodies.PieceTransfer(this,next,offset,
                cell -> cells.contains(cell.asLong())));
    }

    /** 全部搬进另一片，这里的第 (0,0,0) 格放到那边的 {@code by}。搬空了物体自己会没。 */
    void pour(Piece to, BlockPos by) {
        var going = new LongLinkedOpenHashSet(cells);
        for (long c : going) space.setBlock(to.at(BlockPos.of(c).offset(by)), blocks.get(BlockPos.of(c)), QUIET);
        hand(to, going, BlockPos.ZERO.subtract(by));
        for (long c : going) {
            space.removeBlockEntity(at(BlockPos.of(c)));
            space.setBlock(at(BlockPos.of(c)), Blocks.AIR.defaultBlockState(), QUIET | Block.UPDATE_MOVE_BY_PISTON);
        }
        // 接缝两边按原版的规矩互相知道一声
        for (long c : going) {
            BlockPos p = BlockPos.of(c).offset(by);
            to.support(p);
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                if (to.get(n).isAir() || going.contains(n.subtract(by).asLong())) continue;
                to.get(n).updateNeighbourShapes(space, to.at(n), Block.UPDATE_ALL);
                to.get(p).updateNeighbourShapes(space, to.at(p), Block.UPDATE_ALL);
                space.blockUpdated(to.at(n), to.get(n).getBlock());
                space.blockUpdated(to.at(p), to.get(p).getBlock());
            }
        }
        transfer(to,by,going);
    }

    /** 方块里的东西跟过去。 */
    private void hand(Piece next, LongLinkedOpenHashSet going, BlockPos o) {
        for (long c : going) {
            BlockPos p = BlockPos.of(c), from = at(p), to = next.at(p.subtract(o));
            BlockEntity e = space.getBlockEntity(from), f = e == null ? null : space.getBlockEntity(to);
            if (f != null) {
                f.loadWithComponents(e.saveWithFullMetadata(space.registryAccess()), space.registryAccess());
                f.setChanged();
            }
            BlockState s = blocks.get(p);
            next.wear.set(p.subtract(o).asLong(), wear.get(c));
            com.gaodynasty.gdynworld.internal.physics.heat.HeatStore.moved(space, from, to);
            if (space.getBlockTicks().hasScheduledTick(from, s.getBlock())) space.scheduleTick(to, s.getBlock(), 2);   // 红石中继器正等着的那一下
        }
    }

    public boolean empty() {
        return cells.isEmpty();
    }

    /** 这一刻变了的，发过一次就清掉；没变是 null。 */
    private Stress.Bend bend = Stress.Bend.NONE;
    private boolean bent;

    /** 弯了回不来的地方，{@link Stress#dents}。 */
    public float[] dents = {};

    private @Nullable Bender bender;

    /** 受力弯成这样，发给客户端。看不出差别就不发。返回碰撞盒要不要跟着重摆。 */
    public boolean bend(Stress.Bend next, @Nullable Bender shape) {
        if (next.differs(bend)) {
            bend = next;
            bent = true;
            networkChanged();
        }
        if (!Bender.apart(bender, shape, 0.015F) && (shape == null) == (bender == null)) return false;
        bender = shape;
        return true;
    }

    @Override public @Nullable Bender bender() {
        return bender;
    }

    public @Nullable PieceSync.Bend bending() {
        if (!bent) return null;
        bent = false;
        return new PieceSync.Bend(net, bend);
    }

    /** 新看见的人也要。 */
    public @Nullable PieceSync.Bend bentAlready() {
        return bend.ids().length == 0 ? null : new PieceSync.Bend(net, bend);
    }

    public @Nullable PieceSync.Delta delta() {
        if (unsent.isEmpty() && events.isEmpty()) return null;
        var out = PieceSync.delta(this, unsent.toLongArray(), List.copyOf(events));
        unsent.clear();
        events.clear();
        return out;
    }

    public void sent() {
        unsent.clear();
        events.clear();
    }

    public PieceSync.Full full() {
        wake();
        List<PieceSync.Section> list = new ArrayList<>();
        for (var e : blocks.sections.long2ObjectEntrySet()) if (!e.getValue().hasOnlyAir()) list.add(new PieceSync.Section(e.getLongKey(), e.getValue().getStates().copy()));
        List<PieceSync.Data> data = new ArrayList<>(0);
        for (long c : cells) {
            BlockState s = blocks.get(BlockPos.of(c));
            if (s.hasBlockEntity()) PieceSync.data(space, at(BlockPos.of(c)), c, data);
        }
        return new PieceSync.Full(body.net, net, blocks.land, local, on, skin, shape.decorative, list, data);
    }

    // ---- 拆开 ----

    /** 物体没了：方块和里面的东西一起没。 */
    public void close() {
        if (closed) return;
        sleep();
        air.close();
        closed = true;
        blocks.piece = null;
    }

    public boolean closed() {
        return closed;
    }

    /**
     * 物体的一部分零件掉了：靠着那部分的方块跟到 {@code to} 上去，两边都靠着的留下。
     * {@code gone} 判断一个盒子是不是掉的那部分。
     */
    public void split(BodyBase to, java.util.function.Predicate<Colliders.Box> gone) {
        List<LongLinkedOpenHashSet> leaving = new ArrayList<>(0);
        var seen = new LongOpenHashSet();
        for (long start : cells.toLongArray()) {
            if (!seen.add(start)) continue;
            // 连在一起的一团
            var part = new LongLinkedOpenHashSet();
            part.add(start);
            var todo = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
            todo.enqueue(start);
            boolean stays = false, goes = false;
            while (!todo.isEmpty()) {
                BlockPos c = BlockPos.of(todo.dequeueLong());
                for (Direction d : Direction.values()) {
                    long n = c.relative(d).asLong();
                    if (cells.contains(n)) {
                        if (seen.add(n)) {
                            part.add(n);
                            todo.enqueue(n);
                        }
                        continue;
                    }
                    Vec3 p = local.world(Vec3.atCenterOf(c).add(Vec3.atLowerCornerOf(d.getNormal()).scale(0.56)));
                    for (var b : body.shape().boxes()) {
                        Vec3 q = b.local().local(p), h = b.size().scale(0.5);
                        if (Math.abs(q.x) > h.x + 0.02 || Math.abs(q.y) > h.y + 0.02 || Math.abs(q.z) > h.z + 0.02) continue;
                        if (gone.test(b)) goes = true;
                        else stays = true;
                    }
                }
            }
            if (goes && !stays) leaving.add(part);
        }
        if (leaving.isEmpty()) return;
        var next = new Piece(to, local, on);
        next.shape.decorative = shape.decorative;
        next.dents = dents;
        var going = new LongLinkedOpenHashSet();
        for (var part : leaving) for (long c : part) {
            going.add(c);
            BlockPos p = BlockPos.of(c);
            var state = blocks.get(p);
            if (!space.setBlock(next.at(p), state, QUIET) || next.blocks.get(p)!=state
                    || (space.getBlockEntity(at(p))!=null && space.getBlockEntity(next.at(p))==null)) {
                next.close();
                return;
            }
        }
        hand(next,going,BlockPos.ZERO);
        // 先清掉方块实体再拆，箱子里的东西才不会撒两份
        for (var part : leaving) for (long c : part) {
            space.removeBlockEntity(at(BlockPos.of(c)));
            space.setBlock(at(BlockPos.of(c)), Blocks.AIR.defaultBlockState(), QUIET | Block.UPDATE_MOVE_BY_PISTON);
        }
        to.adopt(next);
        for (long c : going) next.support(BlockPos.of(c));
        transfer(next,BlockPos.ZERO,going);
    }
}
