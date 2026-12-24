package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.mixin.PistonAccessor;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.movement.Platforms;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMath;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;

/** 活塞推东西。原版只会沿坐标轴推、只认实体：船上的要跟着船的朝向推，地上的还要推得动物体。 */
public final class Pistons {
    private Pistons() {}

    /** 船上的活塞这一下推真世界的实体。不在船上返回 false，照原版走。 */
    public static boolean aboard(Level level, BlockPos pos, float next, PistonMovingBlockEntity piston) {
        if (!FarZone.far(pos)) return false;
        Ship ship = FarZone.ship(level, pos);
        if (ship == null || !ship.there()) return true;
        Direction to = piston.getMovementDirection();
        double step = next - ((PistonAccessor) piston).gdynworld$progress();
        VoxelShape shape = ((PistonAccessor) piston).gdynworld$pushing().getCollisionShape(level, pos);
        if (shape.isEmpty()) return true;
        AABB all = PistonAccessor.gdynworld$at(pos, shape.bounds(), piston);
        Vec3 way = ship.turn(Vec3.atLowerCornerOf(to.getNormal()));
        boolean slime = piston.getMovedState().isSlimeBlock();
        for (Entity e : new ArrayList<>(level.getEntities((Entity) null, PistonMath.getMovementArea(all, to, step).minmax(all)))) {
            if (e.getPistonPushReaction() == PushReaction.IGNORE || e.isPassenger()) continue;
            // 玩家由自己的客户端挪，别的由服务端挪
            if (level.isClientSide ? !(e instanceof Player p && p.isLocalPlayer()) : e instanceof ServerPlayer && !Platforms.carried(e)) continue;
            if (slime) {
                Vec3 v = e.getDeltaMovement();
                e.setDeltaMovement(v.add(way.scale(1 - v.dot(way))));
            }
            double far = 0;
            AABB body = ship.box(e);
            for (AABB part : shape.toAabbs()) {
                AABB sweep = PistonMath.getMovementArea(PistonAccessor.gdynworld$at(pos, part, piston), to, step);
                if (sweep.intersects(body)) far = Math.max(far, PistonAccessor.gdynworld$movement(sweep, to, body));
            }
            if (far > 0) e.move(MoverType.SELF, way.scale(Math.min(far, step) + 0.01));
        }
        return true;
    }

    /** 活塞推出来的速度（格/秒），粘液块弹出去的再快一倍。 */
    private static final double SPEED = 10;

    /** 地上的活塞这一下推物体。 */
    public static void ashore(Level at, BlockPos pos, float next, PistonMovingBlockEntity piston) {
        if (!(at instanceof ServerLevel level) || level instanceof SpaceLevel) return;
        AABB area = null;
        Vec3 way = null;
        for (BodyBase b : new ArrayList<>(Backends.of(level).all(level))) {
            double near = b.radius() + 2.5;
            if (b.still() || !b.simulated() || b.surface() == null || b.center().distanceToSqr(Vec3.atCenterOf(pos)) > near * near) continue;
            if (area == null) {
                VoxelShape shape = ((PistonAccessor) piston).gdynworld$pushing().getCollisionShape(level, pos);
                if (shape.isEmpty()) return;
                Direction to = piston.getMovementDirection();
                AABB all = PistonAccessor.gdynworld$at(pos, shape.bounds(), piston);
                area = PistonMath.getMovementArea(all, to, next - ((PistonAccessor) piston).gdynworld$progress()).minmax(all).inflate(0.05);
                way = Vec3.atLowerCornerOf(to.getNormal());
            }
            Vec3 middle = area.getCenter(), best = null;
            double least = Double.MAX_VALUE;
            Colliders.Pose pose = b.pose();
            Vec3 local = pose.local(middle);
            for (var box : b.boxes()) {
                Vec3 q = box.local().local(local), h = box.size().scale(0.5);
                Vec3 p = pose.world(box.local().world(new Vec3(Math.clamp(q.x, -h.x, h.x), Math.clamp(q.y, -h.y, h.y), Math.clamp(q.z, -h.z, h.z))));
                double d = p.distanceToSqr(middle);
                if (d < least && area.contains(p)) {
                    least = d;
                    best = p;
                }
            }
            if (best == null) continue;
            double lack = SPEED * (piston.getMovedState().isSlimeBlock() ? 2 : 1) - b.velocityAt(best).dot(way);
            if (lack > 0) b.pushAt(best.lerp(b.center(), 0.5), way.scale(b.mass() * lack));
        }
    }
}
