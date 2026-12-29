package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.internal.portal.Fold;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.internal.physics.space.Building;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** 放东西之前看有没有地方，不让方块和模型互相插进去。只在放的那一下查附近的，平时没有开销。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Room {
    /** 贴着、差一点点都不算插进去：物体压在地上本来就会陷进去一点。 */
    public static final double SLACK = 0.08;
    /** 都钉在格子上的一点都不让插进去：错开 1/16 格也是真的错开了。 */
    private static final double TIGHT = 0.02;

    private static final Pose ORIGIN = new Pose(Vec3.ZERO);

    private Room() {}

    /** 两个歪着的盒子插进去超过 {@link #SLACK} 没有（分离轴）。 */
    public static boolean overlap(Pose a, Vec3 sa, Pose b, Vec3 sb) {
        return overlap(a, sa, b, sb, SLACK);
    }

    private static boolean overlap(Pose a, Vec3 sa, Pose b, Vec3 sb, double slack) {
        Vec3 d = b.position().subtract(a.position());
        double ra = sa.length() / 2, rb = sb.length() / 2;
        if (d.lengthSqr() > (ra + rb) * (ra + rb)) return false;
        Vec3[] u = axes(a), v = axes(b);
        double[] h = {sa.x / 2, sa.y / 2, sa.z / 2}, k = {sb.x / 2, sb.y / 2, sb.z / 2};
        for (int i = 0; i < 3; i++) if (apart(u[i], d, u, h, v, k, slack) || apart(v[i], d, u, h, v, k, slack)) return false;
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
            Vec3 n = u[i].cross(v[j]);
            double l = n.lengthSqr();
            if (l > 1e-6 && apart(n.scale(1 / Math.sqrt(l)), d, u, h, v, k, slack)) return false;
        }
        return true;
    }

    private static Vec3[] axes(Pose p) {
        return new Vec3[] {p.rotate(new Vec3(1, 0, 0)), p.rotate(new Vec3(0, 1, 0)), p.rotate(new Vec3(0, 0, 1))};
    }

    private static boolean apart(Vec3 n, Vec3 d, Vec3[] u, double[] h, Vec3[] v, double[] k, double slack) {
        double r = 0;
        for (int i = 0; i < 3; i++) r += h[i] * Math.abs(n.dot(u[i])) + k[i] * Math.abs(n.dot(v[i]));
        return Math.abs(n.dot(d)) > r - slack;
    }

    private static boolean overlap(Pose a, Colliders.Box x, Pose b, Colliders.Box y) {
        Pose p = a.then(x.local()), q = b.then(y.local());
        return overlap(p, x.size(), q, y.size()) && (com.gaodynasty.gdynworld.internal.physics.Forms.form(x) == null && com.gaodynasty.gdynworld.internal.physics.Forms.form(y) == null || Probe.depth(a, x, b, y) > SLACK);
    }

    private static boolean hits(Pose at, Colliders.Box box, Pose body, List<Colliders.Box> boxes) {
        for (var b : boxes) if (overlap(at, box, body, b)) return true;
        return false;
    }

    private static boolean hits(Pose at, Vec3 size, Pose body, List<Colliders.Box> boxes, double slack) {
        Pose local = new Pose(body.local(at.position()), body.rotation().conjugate().mul(at.rotation()));   // 只换算一次，盒子不用动
        Colliders.Box me = new Colliders.Box(ORIGIN, size);
        for (var b : boxes) if (overlap(local, size, b.local(), b.size(), slack) && (com.gaodynasty.gdynworld.internal.physics.Forms.form(b) == null || Probe.depth(local, me, ORIGIN, b) > (slack < TIGHT ? slack : SLACK))) return true;
        return false;
    }

    /** 世界里的这个盒子有没有插进别的刚体。{@code own} 是正往哪一片上放：那一片自己的格子原版管。{@code still} 是它自己不会动。 */
    private static boolean inBodies(Level level, Pose at, Vec3 size, @Nullable Building.Patch own, boolean still) {
        for (Building.Site b : FarZone.bodies(level)) {
            if (!there(b)) continue;
            Fold f = b.fold();
            if (inBody(b, f == null ? at : f.near(at, false), size, own, still) || f != null && inBody(b, f.near(at, true), size, own, still)) return true;
        }
        return false;
    }

    private static boolean inBody(Building.Site b, @Nullable Pose at, Vec3 size, @Nullable Building.Patch own, boolean still) {
        return inBody(b, at, size, own, still, false);
    }

    private static boolean inBody(Building.Site b, @Nullable Pose at, Vec3 size, @Nullable Building.Patch own,
                                  boolean still, boolean fine) {
        double r = b.radius() + size.length() / 2;
        if (at == null || b.pose().position().distanceToSqr(at.position()) > r * r) return false;
        double slack = fine ? 1e-5 : still && b.still() ? TIGHT : SLACK;
        if (hits(at, size, b.pose(), b.shape().boxes(), slack)) return true;
        for (Building.Patch p : b.pieces()) {
            if (p == own) continue;
            var boxes = new ArrayList<Colliders.Box>();
            p.solid().boxes(x -> boxes.add(new Colliders.Box(new Pose(x.getCenter()), new Vec3(x.getXsize(), x.getYsize(), x.getZsize()))));
            if (hits(at, size, p.pose(), boxes, slack)) return true;
        }
        return false;
    }

    private static boolean there(Building.Site b) {
        return !(b instanceof BodyBase x) || x.active();
    }

    private static boolean inWorld(Level level, Pose at, Vec3 size, boolean still) {
        double r = size.length() / 2;
        for (VoxelShape s : level.getBlockCollisions(null, AABB.ofSize(at.position(), 2 * r, 2 * r, 2 * r)))
            for (AABB b : s.toAabbs()) if (overlap(at, size, new Pose(b.getCenter()), new Vec3(b.getXsize(), b.getYsize(), b.getZsize()), still ? TIGHT : SLACK)) return true;
        return false;
    }

    /** Full-cell transfer. Exclude only the disappearing source, never the receiving ship. */
    public static boolean clearCell(ServerLevel level,Pose at,BodyBase source) {
        Vec3 size=new Vec3(1,1,1);
        if (inWorld(level,at,size,true)) return false;
        for (var other : FarZone.bodies(level)) {
            if (other==source || !there(other)) continue;
            var fold=other.fold();
            if (inBody(other,fold==null ? at : fold.near(at,false),size,null,true)
                    || fold!=null && inBody(other,fold.near(at,true),size,null,true)) return false;
        }
        for (var entity : level.getEntities((Entity)null,AABB.ofSize(at.position(),1.74,1.74,1.74),
                e -> e.isAlive() && !e.isSpectator() && e instanceof net.minecraft.world.entity.LivingEntity)) {
            var box=entity.getBoundingBox();
            if (overlap(at,size,new Pose(box.getCenter()),size(box),TIGHT)) return false;
        }
        return true;
    }

    /** 这些盒子摆在这里，碰不到世界的方块和别的刚体。 */
    public static boolean free(ServerLevel level, List<Colliders.Box> boxes, Pose at) {
        for (var b : boxes) {
            Pose p = at.then(b.local());
            if (com.gaodynasty.gdynworld.internal.physics.Forms.form(b) != null) {
                if (tight(level, at, b)) return false;
                continue;
            }
            if (inWorld(level, p, b.size(), false) || inBodies(level, p, b.size(), null, false)) return false;
        }
        return true;
    }

    /** 圆的、斜的：先当盒子找附近的，再细算。 */
    private static boolean tight(ServerLevel level, Pose at, Colliders.Box box) {
        Vec3 c = at.world(box.local().position());
        double r = box.size().length() / 2;
        for (VoxelShape s : level.getBlockCollisions(null, AABB.ofSize(c, 2 * r, 2 * r, 2 * r)))
            for (AABB b : s.toAabbs()) if (overlap(at, box, new Pose(b.getCenter()), new Colliders.Box(ORIGIN, new Vec3(b.getXsize(), b.getYsize(), b.getZsize())))) return true;
        for (BodyBase b : Backends.of(level).all(level)) {
            double far = b.radius + r;
            if (b.active() && b.center().distanceToSqr(c) <= far * far && hits(at, box, b.pose(), b.boxes())) return true;
        }
        return false;
    }

    /**
     * 原版放方块之前问「这里有没有东西挡着」，两端都问，用的是同一个函数，所以放不下时客户端不会先画出来再收回去。
     * 物体和实体一样算挡着的东西。返回 null 是和物体无关，照原版答。
     */
    public static @Nullable Boolean unobstructed(Level level, @Nullable Entity except, VoxelShape shape) {
        if (shape.isEmpty()) return null;
        AABB box = shape.bounds();
        if (!FarZone.far(box.minX, box.minZ)) {
            for (AABB b : shape.toAabbs()) if (inBodies(level, new Pose(b.getCenter()), size(b), null, true)) return false;
            return null;
        }
        if (!(FarZone.ship(level, BlockPos.containing(box.getCenter())) instanceof Building.Patch piece)) return null;
        Level real = level instanceof SpaceLevel s ? s.owner() : level;
        Pose grid = piece.pose();
        boolean still = still(level, piece);
        for (AABB b : shape.toAabbs()) {
            Pose p = new Pose(piece.real(b.getCenter()), grid.rotation());
            Fold f = piece.fold();
            if (f != null && f.in().front(p.position()) < 0) p = f.way().rigid(p);   // 放在露出门的那截上，看的是门那边有没有地方
            if (inWorld(real, p, size(b), still) || inBodies(real, p, size(b), piece, still)) return false;
        }
        // 船斜着时换算有一点误差，脚踩着的那一格不算挡
        for (Entity e : piece.space().getEntities(except, box, EntitySelector.NO_SPECTATORS))
            if (e.blocksBuilding && !e.isRemoved() && Shapes.joinIsNotEmpty(shape, Shapes.create(piece.box(e).deflate(0.05)), BooleanOp.AND)) return false;
        return true;
    }

    private static boolean still(Level level, Building.Patch piece) {
        for (Building.Site b : FarZone.bodies(level instanceof SpaceLevel s ? s.owner() : level)) if (b.still() && b.pieces().contains(piece)) return true;
        return false;
    }

    /** Fine parts can be thinner than normal solver slop. Check their actual oriented volume. */
    public static boolean fitsFine(Level level, Pose pose, Vec3 size) {
        double d = size.length();
        var bounds = AABB.ofSize(pose.position(), d,d,d);
        for (var shape : level.getBlockCollisions(null, bounds))
            for (var box : shape.toAabbs())
                if (overlap(pose,size,new Pose(box.getCenter()),size(box),1e-5)) return false;
        for (var b : FarZone.bodies(level)) {
            if (!there(b)) continue;
            var fold = b.fold();
            if (inBody(b,fold == null ? pose : fold.near(pose,false),size,null,true,true)
                    || fold != null && inBody(b,fold.near(pose,true),size,null,true,true)) return false;
        }
        for (var e : level.getEntities((Entity)null,bounds,EntitySelector.NO_SPECTATORS)) {
            if (!e.blocksBuilding || e.isRemoved()) continue;
            var box = e.getBoundingBox();
            if (overlap(pose,size,new Pose(box.getCenter()),size(box),1e-5)) return false;
        }
        return true;
    }

    /** 错开的一整格放在这里碰不碰得到别的。 */
    public static boolean fits(Level level, AABB box) {
        Pose p = new Pose(box.getCenter());
        return !inWorld(level, p, size(box), true) && !inBodies(level, p, size(box), null, true);
    }

    private static Vec3 size(AABB b) {
        return new Vec3(b.getXsize(), b.getYsize(), b.getZsize());
    }

    /** 往地上放方块，那里停着船或者场景物品。 */
    @SubscribeEvent
    static void place(BlockEvent.EntityPlaceEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || level instanceof SpaceLevel) return;
        BlockPos at = e.getPos();
        for (AABB b : e.getPlacedBlock().getCollisionShape(level, at).toAabbs()) {
            if (inBodies(level, new Pose(b.getCenter().add(Vec3.atLowerCornerOf(at))), new Vec3(b.getXsize(), b.getYsize(), b.getZsize()), null, true)) {
                e.setCanceled(true);
                return;
            }
        }
    }
}
