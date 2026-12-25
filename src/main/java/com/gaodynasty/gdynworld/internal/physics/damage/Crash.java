package com.gaodynasty.gdynworld.internal.physics.damage;

import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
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
        if (closing < SLOW) return;
        double mass = o == null || o.still() ? b.mass() : 1 / (1 / b.mass() + 1 / o.mass());
        double energy = mass * closing * closing / 2, pool = energy;
        if (o == null && PhysicsRule.DAMAGE.on()) scar(b.level(), point, normal, energy);
        boolean any = false;
        // 一刻能钻多深就碎多深
        for (int deep = 1; deep <= Math.min(6, 1 + closing * 0.05); deep++) {
            List<Pair> pairs = pairs(b.level(), b, o, point, normal, deep);
            if (pairs.isEmpty()) break;
            pool = spend(b.level(), pairs, pool);
            if (pool <= 0) return;
            any = true;
        }
        if (!any) return;
        // 冲量里可能混着别的碰撞，只还这一对的
        Vec3 back = normal.scale(-Math.min(impulse, mass * closing * 1.3) * Math.sqrt(Math.min(1, pool / energy)));
        b.pushAt(point, back);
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
            if (s.isAir() || !Double.isFinite(cost) || BuildingManager.get(level).at(p) != null) continue;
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
    private static double spend(ServerLevel level, List<Pair> pairs, double pool) {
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
                DamageStore.add(weak.level, weak.pos, 1, 1, level.random.nextDouble() < DROP);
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
                BlockState s = p.get(cell);
                if (s.isAir()) continue;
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
        if (s.getCollisionShape(level, p).isEmpty()) return null;
        double cost = DamageStore.cost(s);
        return DamageStore.fair(level, p) && Double.isFinite(cost) ? new Side(level, p, cost) : Side.FIRM;
    }

    private static @Nullable Side on(BodyBase o, Vec3 at) {
        for (Piece p : o.pieces()) {
            BlockPos c = p.cellAt(at);
            BlockState s = p.get(c);
            if (!s.isAir()) return new Side(p.level(), p.at(c).immutable(), DamageStore.cost(s));
        }
        for (var x : o.shape().boxes()) {
            Vec3 q = x.local().local(o.pose().local(at)), h = x.size().scale(0.5);
            if (Math.abs(q.x) < h.x + 0.5 && Math.abs(q.y) < h.y + 0.5 && Math.abs(q.z) < h.z + 0.5) return Side.FIRM;
        }
        return null;
    }
}
