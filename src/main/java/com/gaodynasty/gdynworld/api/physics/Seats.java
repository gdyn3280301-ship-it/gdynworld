package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.seat.SeatEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 让生物坐在刚体上（玩家、NPC、原版生物都行）。走原版的骑乘：潜行键下来，坐着的人不和刚体互相推。
 * 坐着时玩家的移动键不再走路，用 {@link #input} 读出来开车、开船、转炮塔。
 */
public final class Seats {
    private Seats() {}

    /** 坐下，{@code local} 是屁股的位置（刚体自己的坐标）。原来骑着别的会先下来。返回坐没坐上。 */
    public static boolean sit(LivingEntity who, RigidBody body, Vec3 local) {
        if (!(body instanceof BodyBase b) || !b.active() || who.level() != b.level()) return false;
        return SeatEntity.sit(who, b, local);
    }

    /** 坐着的刚体，没坐是 null。 */
    public static @Nullable RigidBody of(LivingEntity who) {
        return who.getVehicle() instanceof SeatEntity s ? s.body() : null;
    }

    /** 这个位置上坐着谁，没人是 null。 */
    public static @Nullable LivingEntity rider(RigidBody body, Vec3 local) {
        return SeatEntity.rider(body, local);
    }

    /** 往前 -1～1（W、S），往左 -1～1（A、D），空格按没按。没坐着都是 0。 */
    public record Motion(com.gaodynasty.gdynworld.api.physics.Colliders.Pose pose,Vec3 velocity,Vec3 spin) {}
    /** Pure one-tick motion in blocks, seconds and radians. May be called repeatedly for the same input. */
    @FunctionalInterface public interface Model {
        Motion step(Motion state, Input input, double seconds);
    }

    public record Input(double forward, double left, boolean jump) {
        public static final Input NONE = new Input(0, 0, false);
    }

    /** 坐着的生物想往哪走。玩家是移动键；NPC 和原版生物没有。 */
    public static Input input(@Nullable LivingEntity who) {
        return who == null || !(who.getVehicle() instanceof SeatEntity) ? Input.NONE : SeatEntity.input(who);
    }
}
