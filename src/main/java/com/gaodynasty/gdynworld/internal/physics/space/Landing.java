package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.internal.portal.DoorHit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 射线打中船以后马上往落点旁边写方块的：不管它用的是命中的那一格，还是拿落点坐标自己取整，都写到船上。
 * 只记这个世界最近一条射线，换一个实体推进、过了这一刻就忘掉，所以平时写方块只多一次判空。
 */
public final class Landing {
    private static @Nullable ServerLevel level;
    private static BlockHitResult hit;
    private static int tick;

    private Landing() {}

    static void hit(Level in, BlockHitResult result) {
        if (!(in instanceof ServerLevel s)) return;
        if (result.getType() == HitResult.Type.MISS || !FarZone.far(result.getBlockPos())) {
            level = null;
            return;
        }
        level = s;
        hit = result;
        tick = s.getServer().getTickCount();
    }

    public static void forget() {
        level = null;
    }

    /** 该写到船上的哪一格；照原样写是 null。 */
    public static @Nullable BlockPos redirect(Level in, BlockPos at, boolean clear) {
        ServerLevel s = level;
        if (s == null || in != s) return null;
        if (s.getServer().getTickCount() != tick || !s.getServer().isSameThread()) {
            level = null;
            return null;
        }
        BlockPos cell = hit.getBlockPos();
        boolean model = PartCell.here(cell);
        if (FarZone.far(at)) return model && !clear && at.distManhattan(cell) == 1 ? onModel(s, cell) : null;
        Vec3 where = hit.getLocation(), c = Vec3.atCenterOf(at);   // 隔着门点中的，两个都是门那边的坐标
        if (Math.abs(where.x - c.x) > 1.5 || Math.abs(where.y - c.y) > 1.5 || Math.abs(where.z - c.z) > 1.5) return null;
        if (!s.getBlockState(at).canBeReplaced()) return null;   // 船边上真有一块，那就是要动它
        if (model) return clear ? null : onModel(s, cell);
        Ship ship = FarZone.ship(s, cell);
        if (ship == null) return null;
        if (clear) return cell;
        if (hit instanceof DoorHit d && d.fold != null) c = d.fold.back().rigid(c);
        BlockPos to = BlockPos.containing(ship.inside(c));
        // 落点正好在面上，取整会取到被点的那一格或者斜着的一格：都算点的那一面外边
        if (to.distManhattan(cell) != 1 || !ship.space().getBlockState(to).canBeReplaced()) to = cell.relative(hit.getDirection());
        return ship.space().getBlockState(to).canBeReplaced() ? to : null;
    }

    private static @Nullable BlockPos onModel(ServerLevel s, BlockPos cell) {
        if (!(FarZone.ship(s, cell) instanceof PartCells.Cell part) || !part.there()) return null;
        var spot = Building.spot(part.body, part.index, part.body.pose().local(hit instanceof DoorHit d ? d.own : hit.getLocation()));
        return spot == null ? null : spot.piece().base().offset(spot.cell());
    }
}
