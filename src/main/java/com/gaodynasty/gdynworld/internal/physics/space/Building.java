package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.internal.physics.backend.BuildArea;
import com.gaodynasty.gdynworld.internal.physics.backend.BuildRules;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/**
 * 点在模型零件的面上，换算成点在贴着这个面的那一格上，两端用同一套。之后全是原版的右键：
 * 客户端先放一遍（挥手、放置声、扣一个），服务端再放一遍。
 */
public final class Building {
    private Building() {}

    /** 一片方块，两端各有一种。 */
    public interface Patch extends Ship {
        Pose local();

        PieceShape solid();

        /** 从哪个零件上盖起来的。 */
        String on();

        /** 有方块的格子。 */
        it.unimi.dsi.fastutil.longs.LongIterable filled();

        /** 往这一格放东西之前调：紧挨着的模型零件先变成靠得住的格子。 */
        void support(BlockPos cell);
    }

    /** 能往上放东西的物体，两端各有一种。 */
    public interface Site {
        /** 模型零件，不含方块。 */
        Colliders.Shape shape();

        Pose pose();

        /** 有一半在传送门那边是怎么过去的，没有是 null。 */
        default @Nullable com.gaodynasty.gdynworld.internal.portal.Fold fold() {
            return null;
        }

        /** 钉着不动的。 */
        default boolean still() {
            return false;
        }

        double radius();

        String partName(int box);

        Collection<String> closed();

        List<BuildArea> areas();

        List<? extends Patch> pieces();

        /** 开一片新的。 */
        Patch open(Pose local, String on);
    }

    public record Spot(Patch piece, BlockPos cell, BlockHitResult hit) {}

    /** 点在零件的这里，方块该放进哪一片的哪一格；不让放是 null。{@code local} 是物体坐标。 */
    public static @Nullable Spot spot(Site body, int box, Vec3 local) {
        var b = body.shape().boxes().get(box);
        Vec3 q = b.local().local(local), h = b.size().scale(0.5);
        double[] gap = {h.x - Math.abs(q.x), h.y - Math.abs(q.y), h.z - Math.abs(q.z)}, v = {q.x, q.y, q.z};
        int axis = gap[0] <= gap[1] && gap[0] <= gap[2] ? 0 : gap[1] <= gap[2] ? 1 : 2, sign = v[axis] < 0 ? -1 : 1;
        String part = body.partName(box);
        if (body.closed().contains(part)) return null;
        Vec3 out = b.local().rotate(new Vec3(axis == 0 ? sign : 0, axis == 1 ? sign : 0, axis == 2 ? sign : 0)), start = local.add(out.scale(gap[axis]));
        var face = Lattice.on(b, axis, sign);
        // 划过区域的零件只认区域
        boolean marked = false, inside = false;
        for (var a : body.areas()) {
            if (!a.part().equals(part) || inside) continue;
            marked = true;
            Vec3 s = a.at().local(start);
            if (Math.abs(s.y) > 0.4 || Math.abs(s.x) > a.width() / 2 || Math.abs(s.z) > a.depth() / 2) continue;
            inside = true;
            start = a.at().world(new Vec3(s.x, 0, s.z));
            out = a.at().rotate(new Vec3(0, 1, 0));
            axis = 1;
            face = Lattice.on(a);
        }
        if (marked && !inside) return null;
        Patch piece = null;
        for (Patch s : body.pieces()) if (s.on().equals(part) && Lattice.fits(s.local(), face, axis)) piece = s;
        if (piece == null) piece = body.open(face, part);
        Vec3 in = piece.local().local(piece.local().position().add(out));   // 片自己的方向
        Direction d = Direction.getNearest(in.x, in.y, in.z);
        // 点在面上，往外挪一点就是要放的那一格
        Vec3 on = piece.local().local(start);
        BlockPos cell = BlockPos.containing(on.add(in.scale(0.05)));
        piece.support(cell);
        BlockPos base = piece.base(), at = base.offset(cell);
        // 面底下有靠得住的格子，就是点在它的这一面上；划出来的区域可能悬空，那就直接点空的这一格，原版会放进去
        BlockPos back = at.relative(d.getOpposite());
        return new Spot(piece, cell, new BlockHitResult(on.add(Vec3.atLowerCornerOf(base)), d, HullBlock.is(piece.space().getBlockState(back)) ? back : at, false));
    }

    /** 这一格往 d 那边紧挨着的是不是物体的模型零件。 */
    public static boolean backed(Pose piece, List<Colliders.Box> boxes, BlockPos cell, Direction d) {
        Vec3 p = piece.world(Vec3.atCenterOf(cell).add(Vec3.atLowerCornerOf(d.getNormal()).scale(0.56)));
        for (var b : boxes) {
            Vec3 q = b.local().local(p), h = b.size().scale(0.5);
            // 比零件宽的那一圈也算靠得住，不然窄门板上什么都挂不了；厚度方向要真的碰到
            double slack = 0.02, x = Math.abs(q.x) - h.x, y = Math.abs(q.y) - h.y, z = Math.abs(q.z) - h.z;
            if (x <= slack && y <= slack && z <= slack) return true;
        }
        return false;
    }

    /** 服务端：原版右键点到了模型零件。{@code vanilla} 拿换算好的落点接着走原版。 */
    public static InteractionResult use(ServerPlayer p, PartCells.Cell part, BlockHitResult hit, Function<BlockHitResult, InteractionResult> vanilla) {
        BodyBase b = part.body;
        if (!part.there() || !b.rules().on()) return InteractionResult.PASS;
        Vec3 at = hit.getLocation();
        if (FarZone.far(at.x, at.z)) at = part.real(at);
        Spot spot = spot(b, part.index, b.pose().local(at));
        if (spot == null) return InteractionResult.PASS;
        BlockPos to = spot.piece.base().offset(spot.cell);
        BlockState was = spot.piece.space().getBlockState(to);
        InteractionResult r = Aboard.on(p, to, s -> vanilla.apply(spot.hit));
        // 方块变化随刚体的包走，比原版的「预测确认」晚一点；先单独告诉他，画面才不闪
        if (spot.piece.space().getBlockState(to) != was) p.connection.send(new ClientboundBlockUpdatePacket(spot.piece.space(), to));
        return r;
    }
}
