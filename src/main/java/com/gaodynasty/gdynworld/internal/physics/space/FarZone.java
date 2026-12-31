package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.internal.physics.SablePoints;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyRay;
import com.gaodynasty.gdynworld.internal.portal.DoorHit;
import com.gaodynasty.gdynworld.internal.portal.Fold;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 真世界和船上方块之间的换算，两端共用，全部原版入口（{@code mixin} 里那些）都转到这里。
 *
 * <p>船上的方块在隐藏世界里有自己的坐标，在一千六百万格以外，一看就认得出来。真世界被问到那里的坐标，就把隐藏世界的东西给它；
 * 真世界里的射线打到船，给的是<b>真世界的落点、船上的方块坐标</b>。原版和模组拿着它读方块、挖、放、量距离都照常，不用逐个适配。
 * 没有船时各处只比一次大小或者看一眼空列表。
 */
public final class FarZone {
    /** 客户端那份隐藏世界，由客户端登记，专用服务器上是 null。 */
    public interface Client {
        /** 玩家所在的真世界。 */
        @Nullable Level level();

        @Nullable LevelChunk chunk(int x, int z);

        List<? extends Ship> ships();

        @Nullable Ship ship(BlockPos cell);

        /** 看得见的物体。 */
        java.util.Collection<? extends Building.Site> bodies();

        /** 射线碰到的最近一个模型零件，{@code reach} 换成新的距离；{@code except} 是自己坐着的物体。 */
        @Nullable PartCell part(Vec3 from, Vec3 way, Reach reach, int except);
    }

    /** 射线现在最远看到哪，和碰到的那一面。 */
    public static final class Reach {
        public double length;
        public Vec3 normal;
        /** 碰到的是从传送门里露出来的那截，{@link #normal} 是物体自己那边的方向。 */
        public @Nullable Fold fold;
    }

    public static volatile @Nullable Client client;

    private FarZone() {}

    public static boolean far(int chunkX, int chunkZ) {
        return chunkX >= SpaceChunks.FAR && chunkZ >= SpaceChunks.FAR;
    }

    public static boolean far(BlockPos at) {
        return far(at.getX() >> 4, at.getZ() >> 4);
    }

    public static boolean far(double x, double z) {
        return x >= (double) SpaceChunks.FAR * 16 && z >= (double) SpaceChunks.FAR * 16;
    }

    /** 那里没有船就是 null，照原版走。 */
    public static @Nullable LevelChunk chunk(ServerLevel level, int x, int z) {
        SpaceLevel s = SpaceLevel.existing(level);
        return s == null ? null : s.chunkAt(x, z);
    }

    /** 真世界里的船；隐藏世界自己、别的线程上都是空的。 */
    public static List<? extends Ship> ships(Level level) {
        if (level.isClientSide) return client == null || level != client.level() ? List.of() : client.ships();
        if (!(level instanceof ServerLevel s) || level instanceof SpaceLevel) return List.of();
        SpaceLevel space = SpaceLevel.existing(s);
        return space == null || !s.getServer().isSameThread() ? List.of() : space.pieces();
    }

    /** Server candidate order must match the space, not the body creation order. */
    public static List<? extends Ship> nearby(Level level, AABB area) {
        return nearby(level,ships(level),area);
    }

    private static List<? extends Ship> nearby(Level level,List<? extends Ship> all,AABB area) {
        if (all.size()<16 || !(level instanceof ServerLevel server)) return all;
        var backend=Backends.of(server);
        var bodies=backend.candidates(server,area);
        if (bodies.size()==backend.all(server).size()) return all;
        java.util.ArrayList<Piece> result=null;
        for (var body:bodies) for (var piece:body.pieces()) {
            if (piece.attachmentOrder==0) continue;
            if (result==null) result=new java.util.ArrayList<>(4);
            result.add(piece);
        }
        if (result==null) return List.of();
        if (result.size()>1) result.sort(java.util.Comparator.comparingLong(p->p.attachmentOrder));
        return result;
    }

    /** 真世界里挡得住东西的物体。 */
    public static java.util.Collection<? extends Building.Site> bodies(Level level) {
        if (level.isClientSide) return client == null || level != client.level() ? List.of() : client.bodies();
        return level instanceof ServerLevel s && !(level instanceof SpaceLevel) && s.getServer().isSameThread() ? Backends.of(s).all(s) : List.of();
    }

    /** 这个坐标属于哪艘船，没有是 null。 */
    public static @Nullable Ship ship(Level level, BlockPos cell) {
        if (!far(cell)) return null;
        if (level.isClientSide) return client == null ? null : client.ship(cell);
        SpaceLevel s = level instanceof SpaceLevel own ? own : SpaceLevel.existing((ServerLevel) level);
        return s == null ? null : s.ship(cell);
    }

    /** 这个方块真正在哪；不是船上的方块返回 null。 */
    public static @Nullable Vec3 real(Level level, BlockPos at) {
        Ship s = ship(level, at);
        return s == null ? null : s.shown(Vec3.atCenterOf(at));
    }

    /** 隐藏世界里的一点，{@code cell} 说明是哪一片。 */
    static @Nullable Vec3 real(Level level, BlockPos cell, Vec3 at) {
        Ship s = ship(level, cell);
        return s == null ? null : s.real(at);
    }

    /** 隐藏世界里的一点在真世界的哪里；不在船上返回 null。 */
    public static @Nullable Vec3 real(Level level, double x, double y, double z) {
        if (!far(x, z)) return null;
        Ship s = ship(level, BlockPos.containing(x, y, z));
        return s == null ? null : s.shown(new Vec3(x, y, z));
    }

    /** 这个坐标真正属于的世界；那里没有船是 null。 */
    public static @Nullable Level space(Level level, BlockPos cell) {
        Ship s = ship(level, cell);
        return s == null ? null : s.space();
    }

    /** 船上的方向在真世界里最接近东南西北哪一个。 */
    public static Direction heading(Level level, BlockPos cell, Direction d) {
        Ship s = ship(level, cell);
        if (s == null) return d;
        Vec3 v = s.turned(Vec3.atCenterOf(cell), Vec3.atLowerCornerOf(d.getNormal()));
        return Direction.getNearest(v.x, 0, v.z);
    }

    /** 点在船上方块的命中，落点换成船的坐标：原版放方块要量「点在这一格的哪里」。 */
    public static BlockHitResult inside(Ship s, BlockHitResult hit) {
        Vec3 at = hit instanceof DoorHit d ? d.own : hit.getLocation();
        return far(at.x, at.z) ? hit : new BlockHitResult(s.inside(at), hit.getDirection(), hit.getBlockPos(), hit.isInside());
    }

    /** 原版射线算完以后再看船：更近就换成船上的那一格。 */
    public static BlockHitResult clip(Level level, ClipContext ray, BlockHitResult vanilla) {
        BlockHitResult hit = search(level, ray, vanilla);
        if (level instanceof SpaceLevel) return hit;
        hit = com.gaodynasty.gdynworld.internal.portal.Reach.clip(level, ray, hit);
        Landing.hit(level, hit);
        return hit;
    }

    private static BlockHitResult search(Level level, ClipContext ray, BlockHitResult vanilla) {
        boolean real = level.isClientSide ? client != null && level == client.level() : level instanceof ServerLevel s && !(level instanceof SpaceLevel) && s.getServer().isSameThread();
        if (!real) return vanilla;
        Vec3 from = ray.getFrom(), way = ray.getTo().subtract(from);
        double length = way.length();
        if (!(length > 1e-7 && length < 1e6)) return vanilla;
        way = way.scale(1 / length);
        double best = vanilla.getType() == HitResult.Type.MISS ? length : Math.min(length, SablePoints.world(level, vanilla.getLocation()).distanceTo(from));
        // 坐在上面的人看不见自己的车身，镜头也不会被船顶住
        int own = ray.collisionContext instanceof net.minecraft.world.phys.shapes.EntityCollisionContext c && c.getEntity() != null
                && c.getEntity().getVehicle() instanceof com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity seat ? seat.net() : -1;
        boolean camera = ray.block == ClipContext.Block.VISUAL;
        var ships = ships(level);
        if (ships.size()>=16 && level instanceof ServerLevel)
            ships = nearby(level,ships,new AABB(from,from.add(way.scale(best))).inflate(.5));
        for (int i = 0; i < ships.size(); i++) {
            Ship s = ships.get(i);
            if (!s.there() || camera && s.owner() == own) continue;
            Fold f = s.fold();
            for (int half = 0; half < (f == null ? 1 : 2); half++) {   // 骑在传送门上的：门这边露着的一截、门那边露着的一截各看一次
                Vec3 a = half == 0 ? from : f.back().rigid(from), d = half == 0 ? way : f.back().rotate(way);
                double[] span = f == null ? null : f.span(a, d, best, half == 0);
                if (f != null && span == null || !passes(s.middle(), s.radius(), a, d, best)) continue;
                double start = span == null ? 0 : span[0], end = span == null ? best : span[1];
                var found = s.trace(start == 0 ? a : a.add(d.scale(start)), d, end - start, (x, y) -> s.space().clip(new ClipContext(x, y, ray.block, ray.fluid, ray.collisionContext)));
                if (found == null || start + found.distance() > best) continue;
                best = start + found.distance();
                var h = found.hit();
                Vec3 at = from.add(way.scale(best));
                vanilla = half == 0 ? new BlockHitResult(at, h.getDirection(), h.getBlockPos(), h.isInside()) : DoorHit.folded(from, at, h.getDirection(), h.getBlockPos(), h.isInside(), f);
            }
        }
        if (ray.block == ClipContext.Block.FALLDAMAGE_RESETTING) return vanilla;
        var reach = new Reach();
        reach.length = best;
        PartCell part = level.isClientSide ? client.part(from, way, reach, own) : part((ServerLevel) level, from, way, reach, own);
        if (part == null) return vanilla;
        Vec3 at = from.add(way.scale(reach.length));
        return reach.fold == null ? new BlockHitResult(at, part.face(reach.normal), part.base(), false) : DoorHit.folded(from, at, part.face(reach.normal), part.base(), false, reach.fold);
    }

    private static @Nullable PartCell part(ServerLevel level, Vec3 from, Vec3 way, Reach reach, int except) {
        BodyBase found = null;
        int box = 0;
        var backend=Backends.of(level);
        java.util.Collection<? extends BodyBase> candidates=backend.all(level);
        if (candidates.size()>=16)
            candidates=backend.candidates(level,new AABB(from,from.add(way.scale(reach.length))).inflate(.5));
        for (BodyBase b : candidates) {
            if (b.net == except || !b.active() || !b.simulated() || b.shape().boxes().isEmpty()) continue;
            int hit = hit(b.shape().boxes(), b.pose(), b.radius, b.fold(), from, way, reach);
            if (hit < 0) continue;
            found = b;
            box = hit;
        }
        return found == null ? null : found.cell(box);
    }

    /** 射线碰到这个物体的第几个盒子，比 {@code reach} 近才算，并把它改近；没碰到是 -1。两端都用。 */
    public static int hit(List<com.gaodynasty.gdynworld.api.physics.Colliders.Box> boxes, com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose, double radius, @Nullable Fold f, Vec3 from, Vec3 way, Reach reach) {
        int box = -1;
        for (int half = 0; half < (f == null ? 1 : 2); half++) {
            Vec3 a = half == 0 ? from : f.back().rigid(from), d = half == 0 ? way : f.back().rotate(way);
            double[] span = f == null ? null : f.span(a, d, reach.length, half == 0);
            if (f != null && span == null || !passes(pose.position(), radius, a, d, reach.length)) continue;
            double start = span == null ? 0 : span[0];
            var h = BodyRay.hit(boxes, pose, start == 0 ? a : a.add(d.scale(start)), d, span == null ? reach.length : span[1] - start);
            if (h == null) continue;
            box = h.box();
            reach.length = start + h.distance();
            reach.normal = h.normal();
            reach.fold = half == 0 ? null : f;
        }
        return box;
    }

    /** 射线碰不碰得到这个球。 */
    public static boolean passes(Vec3 middle, double radius, Vec3 from, Vec3 way, double length) {
        Vec3 c = middle.subtract(from);
        double along = Math.clamp(c.dot(way), 0, length), r = radius + 0.5;
        return c.subtract(way.scale(along)).lengthSqr() <= r * r;
    }

    private static boolean near(Ship s, Vec3 at, double more) {
        double r = s.radius() + more;
        return s.there() && s.middle().distanceToSqr(at) < r * r;
    }

    /** 站在船上时脚下是哪一格，原版据此放脚步声、算打滑和踩上去的效果。没站在船上时沿用原版位置。 */
    public static BlockPos supportCell(Entity e, float down, BlockPos vanilla) {
        if (!e.onGround() || bodies(e.level()).isEmpty() || !e.level().getBlockState(vanilla).isAir())
            return vanilla;
        BlockPos deck = below(e, down);
        return deck != null ? deck : vanilla;
    }

    public static @Nullable BlockPos below(Entity e, double down) {
        var ships = ships(e.level());
        if (ships.size()>=16 && e.level() instanceof ServerLevel)
            ships = nearby(e.level(),ships,e.getBoundingBox().inflate(1));
        for (int i = 0; i < ships.size(); i++) {
            Ship s = ships.get(i);
            if (!near(s, s.seen(e.position()), 1)) continue;
            // 船歪着时脚中心离甲板有一点缝；栅栏比一格高
            for (double more = 0.02; more < 0.7; more += 0.29) {
                BlockPos at = BlockPos.containing(s.inside(s.seen(e.position().subtract(0, down + more, 0))));
                BlockState b = s.space().getBlockState(at);
                if (!b.isAir() && !HullBlock.is(b)) return at;
            }
        }
        var reach = new Reach();
        reach.length = down + 0.55;
        Vec3 from = e.position().add(0, 0.1, 0), way = new Vec3(0, -1, 0);
        PartCell part = e.level().isClientSide ? client == null ? null : client.part(from, way, reach, -1) : e.level() instanceof ServerLevel s ? part(s, from, way, reach, -1) : null;
        return part == null ? null : part.base();
    }

    /** 身体碰着的船上方块：压力板、绊线、仙人掌、蜘蛛网。 */
    public static void touch(Entity e) {
        var ships = ships(e.level());
        if (ships.size()>=16 && e.level() instanceof ServerLevel)
            ships = nearby(e.level(),ships,e.getBoundingBox().inflate(e.getBoundingBox().getSize()+1));
        for (int i = 0; i < ships.size(); i++) {
            Ship s = ships.get(i);
            AABB b = e.getBoundingBox();
            if (!near(s, s.seen(b.getCenter()), b.getSize() + 1)) continue;
            b = AABB.ofSize(s.inside(s.seen(b.getCenter())), b.getXsize(), b.getYsize(), b.getZsize()).deflate(1e-5);
            for (BlockPos at : BlockPos.betweenClosed(BlockPos.containing(b.minX, b.minY, b.minZ), BlockPos.containing(b.maxX, b.maxY, b.maxZ))) {
                if (e.isRemoved()) return;
                BlockState state = s.space().getBlockState(at);
                if (!state.isAir() && !(state.getBlock() instanceof Portal)) state.entityInside(s.space(), at.immutable(), e);
            }
        }
    }
}
