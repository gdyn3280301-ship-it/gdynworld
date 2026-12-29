package com.gaodynasty.gdynworld.internal.physics.damage;

import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.script.ServerLoad;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.backend.Materials;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 撞击打坏方块。撞没了的动能摊给迎面贴着的每一对格子，软的那个先碎；整面都碎了、能量还有剩，就把剩下的速度还回去，
 * 下一步接着撞后面那层。所以撞穿几层、谁碎谁不碎都是算出来的。
 */
public final class Crash {
    /** 一次最多看这么远、这么多对。 */
    private static final double REACH = 3.5;
    private static final int MOST = 64;
    /** 碎一格要的能量里，低于这么多连痕迹都没有。 */
    private static final double FAINT = 0.06;
    private static final double DROP = 0.3;

    private enum Detail { NEAR, MID, FAR }

    private static Detail detail(ServerLevel level, Vec3 at) {
        if (ServerLoad.atLeast(ServerLoad.Level.OVERLOADED)) return Detail.FAR;
        var player = level.getNearestPlayer(at.x, at.y, at.z, 96, false);
        if (player == null) return Detail.FAR;
        return player.distanceToSqr(at) < 32 * 32 && !ServerLoad.atLeast(ServerLoad.Level.BUSY)
                ? Detail.NEAR : Detail.MID;
    }

    /** 一侧的一格，{@code level} 是 null：模型或者打不坏的。 */
    private record Side(@Nullable ServerLevel level, BlockPos pos, double cost) {
        static final Side FIRM = new Side(null, BlockPos.ZERO, Double.POSITIVE_INFINITY);

        double left() {
            return level == null ? cost : cost * (1 - DamageStore.get(level, pos));
        }

        boolean gone() {
            return level != null && level.getBlockState(pos).isAir();
        }
    }

    private record Pair(Side a, Side b, double far) {
        double need() {
            return Math.min(a.left(), b.left());
        }
    }

    private Crash() {}

    /** @param normal 从对面指向 {@code b} @param impulse 这一刻一共多大冲量 @param closing 撞上前接触点靠近得多快，格/秒 */
    public static void hit(BodyBase b, @Nullable BodyBase o, Vec3 point, Vec3 normal, double impulse, double closing) {
        if (closing < SLOW || impulse <= 0) return;
        double mass = o == null || o.still() ? b.mass() : 1 / (1 / b.mass() + 1 / o.mass());
        double energy = mass * closing * closing / 2, pool = energy;
        Detail detail = detail(b.level(), point);
        if (o == null && PhysicsRule.DAMAGE.on()) scar(b.level(), point, normal, energy);
        boolean any = false;
        // 限制到这一刻扫过的距离。逐层扣能，不能跨过没撞穿的格子。
        // 观察距离与负载只能改变表现。偏半格时只取中心会漏掉接触边缘，残墙会再次挡住刚体。
        final int limit = 12;
        double travel = 1 + closing * 0.05;
        for (int deep = 1; deep <= limit && deep <= travel; deep++) {
            List<Pair> pairs = pairs(b.level(), b, o, point, normal, deep);
            if (pairs.isEmpty()) break;
            double before = pool;
            pool = spend(b.level(), pairs, pool, detail);
            if (pool <= 0) return;
            travel = deep + (travel - deep) * Math.sqrt(pool / before);
            any = true;
        }
        if (!any) return;
        // 冲量里可能混着别的碰撞，只还这一对的
        double remaining = closing * Math.sqrt(Math.min(1, pool / energy));
        // 求解前的 closing 是接触点相对速度。返还只使用这次碰撞实际消耗的冲量，
        // 不用求解后的角速度把偏心接触处的转动当成整车已经恢复的行进速度。
        double current = o == null ? -b.velocity().dot(normal)
                : o.velocityAt(point).subtract(b.velocityAt(point)).dot(normal);
        if (current >= remaining) return;
        Vec3 back = normal.scale(-Math.min(impulse, mass * (remaining - current)));
        // Terrain penetration restores translation only. An offset refund would add
        // angular energy a second time after the solver already integrated the hit.
        if (o == null) b.push(back);
        else b.pushAt(point, back);
        if (o != null && !o.still()) o.pushAt(point, back.scale(-1));
    }

    /** 撞到地图：地面留裂纹，中间深，往外变浅。这里最深也不会碎，砸没了归「撞坏地图」。 */
    private static void scar(ServerLevel level, Vec3 point, Vec3 normal, double energy) {
        double wide = Math.clamp(0.9 + Math.cbrt(energy) * 0.11, 1, 3.2), sum = 0;
        Vec3 in = point.subtract(normal.scale(0.5));
        record Spot(BlockPos pos, double cost, double part) {}
        List<Spot> spots = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(in.subtract(wide, wide, wide)), BlockPos.containing(in.add(wide, wide, wide)))) {
            double far = Vec3.atCenterOf(p).distanceTo(in);
            if (far >= wide || !level.isLoaded(p)) continue;
            BlockState s = level.getBlockState(p);
            double cost = DamageStore.cost(s);
            if (s.isAir() || Materials.penetrable(s,false) || !Double.isFinite(cost) || BuildingManager.get(level).at(p) != null) continue;
            boolean open = false;
            for (Direction d : Direction.values()) open |= !level.getBlockState(p.relative(d)).isSolidRender(level, p.relative(d));
            if (!open) continue;   // 埋着的看不见
            double part = 1 - far / wide;
            sum += part;
            spots.add(new Spot(p.immutable(), cost, part));
        }
        for (Spot s : spots) {
            double much = energy / 2 * s.part / sum / s.cost;
            if (much > 0.04) DamageStore.add(level, s.pos, Math.min(much, 0.75 * Math.sqrt(s.part) + 0.1), 0.9, false);
        }
    }

    /** 比这慢的磕碰不管。 */
    private static final double SLOW = 2;

    /** 返回还剩多少能量，挡住了是 0。 */
    private static double spend(ServerLevel level, List<Pair> pairs, double pool, Detail detail) {
        pool -= FAINT * pairs.stream().mapToDouble(p -> Math.min(p.a.cost, p.b.cost)).filter(Double::isFinite).sum();
        if (pool <= 0) return 0;
        int left = pairs.size();
        boolean open = true;
        pairs.sort(Comparator.comparingDouble(Pair::need));   // 软的先碎，剩下的能量归硬的
        for (Pair p : pairs) {
            double share = pool / left--;
            if (p.a.gone() || p.b.gone()) continue;   // 前面那对里碎过了
            double need = p.need();
            if (share >= need) {
                Side weak = p.a.left() < p.b.left() || p.a.left() == p.b.left() && level.random.nextBoolean() ? p.a : p.b;
                if (weak.level == null) return 0;
                DamageStore.add(weak.level, weak.pos, 1, 1, detail != Detail.FAR && level.random.nextDouble() < DROP, detail != Detail.NEAR);
                // 一处写入被拦截时保留阻挡，但仍结算其余接触点。
                if (!weak.gone() && weak.level.getBlockState(weak.pos).getFluidState().isEmpty()) open = false;
                pool -= need;
                continue;
            }
            open = false;
            for (Side s : new Side[]{p.a, p.b}) if (s.level != null) DamageStore.add(s.level, s.pos, share / 2 / s.cost, 1, false);
            pool -= share;
        }
        return open ? pool : 0;
    }

    private static List<Pair> pairs(ServerLevel level, BodyBase b, @Nullable BodyBase o, Vec3 point, Vec3 normal, int deep) {
        List<Pair> out = new ArrayList<>();
        // 从有方块的那一侧出发，两边都有就从 b
        boolean own = front(level, b, o, point, normal, deep, false, out);
        if (!own && o != null) front(level, o, b, point, normal.scale(-1), deep, true, out);
        if (out.isEmpty() && !own) {   // 模型撞地图
            Side s = o == null ? world(level, point.subtract(normal.scale(deep - 0.7))) : null;
            if (s != null) out.add(new Pair(Side.FIRM, s, 0));
        }
        if (out.size() > MOST) {
            out.sort(Comparator.comparingDouble(Pair::far));
            out.subList(MOST, out.size()).clear();
        }
        return out;
    }

    /** b 上迎着对面的格子，每个配上对面那一格。返回附近有没有 b 的方块。 */
    private static boolean front(ServerLevel level, BodyBase b, @Nullable BodyBase o, Vec3 point, Vec3 normal, int deep, boolean flip, List<Pair> out) {
        boolean any = false;
        Vec3 u = (Math.abs(normal.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).cross(normal).normalize(), v = normal.cross(u);
        for (Piece p : b.pieces()) {
            Vec3 c = p.pose().local(point);
            for (BlockPos cell : BlockPos.betweenClosed(BlockPos.containing(c.subtract(REACH, REACH, REACH)), BlockPos.containing(c.add(REACH, REACH, REACH)))) {
                // 局部格心距离在刚体变换下不变，先裁掉包围立方体的八角。
                double dx = cell.getX() + 0.5 - c.x, dy = cell.getY() + 0.5 - c.y, dz = cell.getZ() + 0.5 - c.z;
                if (dx*dx + dy*dy + dz*dz > REACH*REACH + 1e-7) continue;
                BlockState s = p.get(cell);
                if (s.isAir() || Materials.penetrable(s,true)) continue;
                Vec3 w = p.world(cell);
                double far = w.distanceTo(point);
                if (far > REACH) continue;
                any |= far < 0.6 + deep;
                Side mine = null;
                BlockPos last = null;
                // 两边的格子多半没对齐，四个角各看一条线
                for (int k = 0; k < 4; k++) {
                    Vec3 corner = w.add(u.scale(k < 2 ? 0.4 : -0.4)).add(v.scale(k % 2 == 0 ? 0.4 : -0.4));
                    Side other = null;
                    // 前面碎掉几层就往前多看几格，自己的方块挡着就不算迎面
                    for (int d = 1; d <= deep && other == null; d++) {
                        Vec3 ahead = corner.subtract(normal.scale(d));
                        if (!p.get(p.cellAt(ahead)).isAir()) break;
                        other = o == null ? world(level, ahead) : on(o, ahead);
                    }
                    if (other == null || other.pos.equals(last)) continue;
                    last = other.pos;
                    if (mine == null) mine = new Side(p.level(), p.at(cell).immutable(), DamageStore.cost(s));
                    out.add(flip ? new Pair(other, mine, far) : new Pair(mine, other, far));
                }
            }
        }
        return any;
    }

    private static @Nullable Side world(ServerLevel level, Vec3 at) {
        BlockPos p = BlockPos.containing(at);
        BlockState s = level.getBlockState(p);
        if (Materials.penetrable(s,false) || s.getCollisionShape(level, p).isEmpty()) return null;
        double cost = DamageStore.cost(s);
        return DamageStore.fair(level, p) && Double.isFinite(cost) ? new Side(level, p, cost) : Side.FIRM;
    }

    private static @Nullable Side on(BodyBase o, Vec3 at) {
        for (Piece p : o.pieces()) {
            BlockPos c = p.cellAt(at);
            BlockState s = p.get(c);
            if (!s.isAir() && !Materials.penetrable(s,true)) return new Side(p.level(), p.at(c).immutable(), DamageStore.cost(s));
        }
        for (var x : o.shape().boxes()) {
            Vec3 q = x.local().local(o.pose().local(at)), h = x.size().scale(0.5);
            if (Math.abs(q.x) < h.x + 0.5 && Math.abs(q.y) < h.y + 0.5 && Math.abs(q.z) < h.z + 0.5) return Side.FIRM;
        }
        return null;
    }
}
