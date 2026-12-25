package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 坐在车、船、飞机里按 F5 看出去的镜头：对着车的正中，车越大退得越远，鼠标绕着车转。
 * 车拐弯时镜头慢半拍跟过去，开快了再退远一点。只躲地形，自己的车挡不住镜头。
 */
public final class VehicleCamera {
    /** 镜头在哪、朝哪。 */
    public record View(Vec3 at, float yaw, float pitch) {}

    /** 拐弯慢多少秒，最多落后多少度；远近多少秒变过去。 */
    private static final double SWING = 0.28, MOST = 35, EASE = 0.35;

    private static int body = -1;
    private static long last;
    private static double heading, behind, distance;
    private static @Nullable Vec3 was;
    private static double speed;

    private VehicleCamera() {}

    public static @Nullable View view(Entity entity, float yaw, float pitch, float partial) {
        if (!GdynClientConfig.vehicleCamera() || !(entity.getVehicle() instanceof SeatEntity seat)) {
            body = -1;
            return null;
        }
        var pose = ClientBodies.shown(seat.net(), partial);
        var box = ClientBodies.bounds(seat.net());
        if (pose == null || box == null) return null;
        long now = System.nanoTime();
        double dt = Math.clamp((now - last) / 1e9, 0, 0.25);
        last = now;
        Vec3 middle = pose.world(box.getCenter()), front = pose.rotate(new Vec3(0, 0, 1));
        double size = new Vec3(box.getXsize(), box.getYsize(), box.getZsize()).length() / 2;
        double turned = front.x * front.x + front.z * front.z < 0.01 ? heading : Math.toDegrees(Math.atan2(-front.x, front.z));
        boolean fresh = body != seat.net() || was == null || was.distanceToSqr(middle) > 400;
        if (fresh) {
            body = seat.net();
            behind = speed = 0;
            distance = 0;
        } else {
            behind = Math.clamp((behind + Mth.wrapDegrees(turned - heading)) * Math.exp(-dt / SWING), -MOST, MOST);
            if (dt > 1e-4) speed += (middle.distanceTo(was) / dt - speed) * (1 - Math.exp(-dt / EASE));
        }
        heading = turned;
        was = middle;
        double want = Math.max(3.5, 2 + size * 1.35) * GdynClientConfig.vehicleDistance() / 100 * (1 + Math.min(speed / 40, 1) * 0.25);
        distance = fresh ? want : distance + (want - distance) * (1 - Math.exp(-dt / EASE));
        float y = (float) (yaw - behind);
        // 从正上方一点看过去，车不会把前面的路全挡住
        Vec3 focus = middle.add(0, box.getYsize() * 0.25 + distance * 0.14, 0), back = Vec3.directionFromRotation(pitch, y).scale(-1);
        return new View(focus.add(back.scale(room(entity, middle, focus, back, distance))), y, pitch);
    }

    /** 往后退多远不会退进墙里。 */
    private static double room(Entity entity, Vec3 middle, Vec3 focus, Vec3 back, double far) {
        var world = new Bare(entity.level());
        var up = world.clip(new ClipContext(middle, focus, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity));
        Vec3 from = up.getType() == HitResult.Type.MISS ? focus : middle;
        double least = far;
        for (int i = 0; i < 8; i++) {
            Vec3 a = from.add((i & 1) * 0.3 - 0.15, (i >> 1 & 1) * 0.3 - 0.15, (i >> 2 & 1) * 0.3 - 0.15);
            var hit = world.clip(new ClipContext(a, a.add(back.scale(far)), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity));
            if (hit.getType() != HitResult.Type.MISS) least = Math.min(least, hit.getLocation().distanceTo(a) - 0.1);
        }
        return Math.max(0.5, least);
    }

    /** 只有地图上的方块，没有船和车。问真的世界会先打到自己的车。 */
    private record Bare(BlockGetter level) implements BlockGetter {
        @Override public @Nullable BlockEntity getBlockEntity(BlockPos pos) { return level.getBlockEntity(pos); }
        @Override public BlockState getBlockState(BlockPos pos) { return level.getBlockState(pos); }
        @Override public FluidState getFluidState(BlockPos pos) { return level.getFluidState(pos); }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }

    /** 坐在里面往外看时跟着歪多少，0～1。 */
    static double lean() {
        return Minecraft.getInstance().options.getCameraType().isFirstPerson() ? GdynClientConfig.vehicleLean() / 100.0 : 0;
    }
}
