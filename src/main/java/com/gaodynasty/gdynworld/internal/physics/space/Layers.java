package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * 错开几个 1/16 格的方块。错开得一样、离得不远的归同一层，层里还是普通格子，红石、箱子、漏斗照原版跑。
 * 一层就是一个钉住不动的物体（{@link Bodies.Builder#still}），存档、同步、站立、点击都用物体那一套。没错开的就是世界自己的方块。
 */
public final class Layers {
    public static final String TAG = "lordera:layer";
    /** 不挨着时离多近还算同一层；一层最远铺多开，再远就另开，挨着的除外。 */
    private static final int NEAR = 8, WIDE = 64;
    /** 地里上下左右最多这么多格。 */
    private static final int TALL = 180, FAR = 1000;
    private static final ScriptBase NOBODY = new ScriptBase() {};

    private Layers() {}

    /** 一格的角，单位是 1/16 格。 */
    public record Spot(long x, long y, long z) {
        public Vec3 corner() {
            return new Vec3(x / 16.0, y / 16.0, z / 16.0);
        }

        public Vec3 middle() {
            return corner().add(0.5, 0.5, 0.5);
        }

        /** 没有错开，就是世界的格子。 */
        public boolean plain() {
            return ((x | y | z) & 15) == 0;
        }

        public BlockPos block() {
            return new BlockPos((int) (x >> 4), (int) (y >> 4), (int) (z >> 4));
        }
    }

    /** 这一层里的第几格；错开得不一样是 null。 */
    public static @Nullable BlockPos cell(Vec3 origin, Spot at) {
        long x = at.x - Math.round(origin.x * 16), y = at.y - Math.round(origin.y * 16), z = at.z - Math.round(origin.z * 16);
        return ((x | y | z) & 15) == 0 && Math.abs(x) < FAR * 16 && Math.abs(y) < TALL * 16 && Math.abs(z) < FAR * 16 ? new BlockPos((int) (x >> 4), (int) (y >> 4), (int) (z >> 4)) : null;
    }

    public record Found(Building.Patch layer, BlockPos cell) {}

    /** 放在这里该归哪一层，没有合适的是 null。两端各算各的，用的是同一套。 */
    public static @Nullable Found find(Level level, Spot at) {
        Found best = null;
        int least = NEAR + 1;
        for (Building.Site s : FarZone.bodies(level)) {
            if (!s.still() || !s.shape().boxes().isEmpty()) continue;
            BlockPos c = cell(s.pose().position(), at);
            if (c == null) continue;
            for (Building.Patch p : s.pieces()) {
                int far = apart(p, c);
                if (far > 1 && Math.max(Math.abs(c.getX()), Math.max(Math.abs(c.getY()), Math.abs(c.getZ()))) > WIDE || far >= least) continue;
                least = far;
                best = new Found(p, c);
            }
        }
        return best;
    }

    /** 离这一层最近的方块几格，按三个方向里最大的算；挨着面是 1，斜着的多算一格。 */
    private static int apart(Building.Patch p, BlockPos c) {
        int out = Integer.MAX_VALUE;
        for (long k : p.filled()) {
            int x = Math.abs(BlockPos.getX(k) - c.getX()), y = Math.abs(BlockPos.getY(k) - c.getY()), z = Math.abs(BlockPos.getZ(k) - c.getZ());
            int d = Math.max(x, Math.max(y, z));
            if (d == 1 && x + y + z > 1) d = 2;
            if (d < out) out = d;
        }
        return out;
    }

    /** 开一层新的，第 (0,0,0) 格就在这里。这一刻里没放进东西会自己消失。 */
    static Piece open(ServerLevel level, Spot at) {
        var body = (BodyBase) Bodies.create(NOBODY, level).still().at(at.corner()).keep(TAG).spawn();
        return body.piece(new Pose(Vec3.ZERO), "");
    }

    public static Spot spot(Vec3 corner) {
        return new Spot(Math.round(corner.x * 16), Math.round(corner.y * 16), Math.round(corner.z * 16));
    }

    /** 脚本直接放，不管挡没挡着。 */
    public static @Nullable Piece set(ServerLevel level, Spot at, BlockState state) {
        if (at.plain()) {
            level.setBlockAndUpdate(at.block(), state);
            return null;
        }
        Slot s = slot(level, at);
        s.layer.set(s.cell, state);
        return s.layer;
    }

    /** 往这一格放时交给原版的落点：点的就是空着的这一格。 */
    public static BlockHitResult hit(Spot at, BlockPos to, Vec3 click, Direction face) {
        Vec3 in = click.subtract(at.corner());
        return new BlockHitResult(Vec3.atLowerCornerOf(to).add(Math.clamp(in.x, 0, 1), Math.clamp(in.y, 0, 1), Math.clamp(in.z, 0, 1)), face, to, false);
    }

    // ---- 玩家按着微调键放 ----

    /** 下一次右键放在这里。紧跟着就是原版的右键包。 */
    public record Fine(@Nullable Spot at, @Nullable FineTransform edit) implements CustomPacketPayload {
        public Fine(Spot at) { this(at,null); }
        public Fine(FineTransform edit) { this(null,edit); }
        public Fine {
            if ((at == null) == (edit == null)) throw new IllegalArgumentException("Expected exactly one target");
        }

        public static final Type<Fine> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "fine_place"));
        public static final StreamCodec<ByteBuf, Fine> CODEC = StreamCodec.of((buf,f) -> {
            buf.writeBoolean(f.edit != null);
            if (f.edit != null) f.edit.write(buf);
            else {
                ByteBufCodecs.VAR_LONG.encode(buf,f.at.x);
                ByteBufCodecs.VAR_LONG.encode(buf,f.at.y);
                ByteBufCodecs.VAR_LONG.encode(buf,f.at.z);
            }
        }, buf -> buf.readBoolean() ? new Fine(FineTransform.read(buf)) :
                new Fine(new Spot(ByteBufCodecs.VAR_LONG.decode(buf),ByteBufCodecs.VAR_LONG.decode(buf),
                        ByteBufCodecs.VAR_LONG.decode(buf))));

        @Override public Type<Fine> type() { return TYPE; }
        public static void handle(Fine f, IPayloadContext ctx) {
            ctx.enqueueWork(() -> remember((ServerPlayer)ctx.player(),f));
        }
        public InteractionResult place(ServerPlayer p, net.minecraft.world.item.ItemStack stack, BlockHitResult hit) {
            return edit == null ? InteractionResult.FAIL : edit.place(NOBODY,p,stack,hit);
        }
    }

    private record Wish(Fine fine, int tick, net.minecraft.resources.ResourceKey<Level> dimension) {}
    private static final Map<ServerPlayer, Wish> NEXT = new WeakHashMap<>();

    private static void remember(ServerPlayer p, Fine fine) {
        NEXT.put(p,new Wish(fine,p.tickCount,p.level().dimension()));
    }

    public static void wish(ServerPlayer p, Spot at) { remember(p,new Fine(at)); }

    public static @Nullable Fine takeFine(ServerPlayer p) {
        Wish w = NEXT.isEmpty() ? null : NEXT.remove(p);
        return w == null || p.tickCount - w.tick > 2 || w.dimension != p.level().dimension() ? null : w.fine;
    }

    /** 服务端：放到这里。{@code vanilla} 拿换算好的落点接着走原版。 */
    public static InteractionResult use(ServerPlayer p, Spot at, Vec3 click, Direction face, Function<BlockHitResult, InteractionResult> vanilla) {
        ServerLevel level = p.serverLevel();
        if (p.getEyePosition().distanceTo(at.middle()) > p.blockInteractionRange() + 2) return InteractionResult.FAIL;
        if (at.plain()) return level.getBlockState(at.block()).canBeReplaced() ? vanilla.apply(hit(at, at.block(), click, face)) : InteractionResult.FAIL;
        Slot slot = slot(level, at);
        Piece piece = slot.layer;
        BlockPos cell = slot.cell, to = piece.at(cell);
        BlockState was = piece.level().getBlockState(to);
        if (!was.canBeReplaced() && !HullBlock.is(was)) return InteractionResult.FAIL;
        piece.support(cell);
        InteractionResult r = Aboard.on(p, to, s -> vanilla.apply(hit(at, to, click, face)));
        if (piece.level().getBlockState(to) != was) p.connection.send(new ClientboundBlockUpdatePacket(piece.level(), to));
        return r;
    }

    // ---- 两层碰到一起 ----

    private record Added(Piece layer, long cell) {}

    private static final List<Added> ADDED = new ArrayList<>();

    /** 层里多了一格。 */
    static void added(Piece p, long cell) {
        ADDED.add(new Added(p, cell));
    }

    /** 每刻一次：错开得一样、现在挨上了的并成一层，中间的红石才接得上。 */
    public static void tick(ServerLevel level) {
        if (ADDED.isEmpty()) return;
        List<Added> mine = new ArrayList<>();
        ADDED.removeIf(a -> a.layer.closed() || a.layer.level().owner() == level && mine.add(a));
        if (mine.isEmpty()) return;
        for (Added a : mine) if (!a.layer.closed() && !a.layer.empty() && a.layer.body().active()) unite(level, new Slot(a.layer, BlockPos.of(a.cell)));
    }

    record Slot(Piece layer, BlockPos cell) {}

    /** 挨着这一格、错开得一样的几层并成一层，小的搬进大的。返回这一格现在归哪。 */
    static Slot unite(ServerLevel level, Slot at) {
        Vec3 real = at.layer.pose().world(Vec3.atCenterOf(at.cell));
        for (BodyBase b : List.copyOf(Backends.of(level).all(level))) {
            if (!b.still() || b == at.layer.body() || !b.shape().boxes().isEmpty() || b.pieces().isEmpty() || b.position().distanceTo(real) > b.radius() + 2.5) continue;
            Piece other = b.pieces().get(0);
            BlockPos c = cell(b.position(), spot(at.layer.pose().world(Vec3.atLowerCornerOf(at.cell))));
            if (c == null || other.empty()) continue;
            boolean near = false;
            for (Direction d : Direction.values()) near |= !other.get(c.relative(d)).isAir();
            if (!near) continue;
            BlockPos by = c.subtract(at.cell);
            if (at.layer.size() <= other.size()) {
                at.layer.pour(other, by);
                at = new Slot(other, c);
            } else other.pour(at.layer, BlockPos.ZERO.subtract(by));
        }
        return at;
    }

    /** 往这里放的那一格，没有合适的层就开一层。 */
    private static Slot slot(ServerLevel level, Spot at) {
        Found f = find(level, at);
        return f == null ? new Slot(open(level, at), BlockPos.ZERO) : unite(level, new Slot((Piece) f.layer, f.cell));
    }

    // ---- 靠着世界的方块 ----

    /** 这一格往 d 那边，世界的方块挨着它多大一片，0～1。 */
    static double touching(Level level, Vec3 corner, Direction d) {
        double area = 0, eps = 1 / 64.0;
        int k = d.getAxis().ordinal();
        double face = corner.get(d.getAxis()) + (d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0);
        var cell = new net.minecraft.world.phys.AABB(corner, corner.add(1, 1, 1));
        for (var shape : level.getBlockCollisions(null, cell.inflate(eps * 2))) for (var b : shape.toAabbs()) {
            double at = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? b.min(d.getAxis()) : b.max(d.getAxis());
            if (Math.abs(at - face) > eps) continue;
            double s = 1;
            for (Direction.Axis a : Direction.Axis.values()) if (a.ordinal() != k) s *= Math.max(0, Math.min(b.max(a), cell.max(a)) - Math.max(b.min(a), cell.min(a)));
            area += s;
        }
        return area;
    }
}
