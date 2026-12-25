package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.combat.Trails;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * 延迟补偿：玩家开枪时瞄的是他屏幕上的位置，那是一小会儿以前的。这里按那时候的位置算打没打中，不用自己提前量。
 * 只管即时命中的（枪、激光、挥砍）；箭、弹幕会飞，照常。NPC 和生物看到的就是现在，时间差是 0。
 *
 * <pre>{@code
 * Vec3 from = player.getEyePosition(), to = 先拿原版 clip 找到挡住的方块;
 * var hit = Rewind.ray(player, from, to, 0.1, e -> e instanceof LivingEntity);
 * if (hit != null) Damage.hurt((LivingEntity) hit.getEntity(), ...);
 * }</pre>
 *
 * 方块、刚体、船不往回倒。补偿多少有上限，在服务端设置里，免得躲到墙后很久还被打中。
 */
public final class Rewind {
    /** 原版客户端把别人的位置分三刻慢慢挪过去，没有延迟也差这么多。 */
    private static final double SMOOTHING = 3;

    private Rewind() {}

    /** 这个人屏幕上看到的是多少刻以前的，包括网络来回。不是真玩家的是 0。 */
    public static double age(@Nullable Entity shooter) {
        if (!(shooter instanceof ServerPlayer p) || p instanceof FakePlayer || p.connection == null || !GdynServerConfig.lagCompensation()) return 0;
        return Math.min(p.connection.latency() / 50.0 + SMOOTHING, GdynServerConfig.lagCompensationMost());
    }

    /** {@code ticks} 刻以前在哪，最多记十五刻。传送过的不会接到传送以前。 */
    public static Vec3 position(Entity e, double ticks) {
        LivingEntity body = body(e);
        return body == null ? e.position() : e.position().add(Trails.at(body, ticks).subtract(body.position()));
    }

    /** {@code ticks} 刻以前的碰撞箱。大小按现在的。 */
    public static AABB box(Entity e, double ticks) {
        LivingEntity body = body(e);
        return body == null || !(ticks > 0) ? e.getBoundingBox() : e.getBoundingBox().move(Trails.at(body, ticks).subtract(body.position()));
    }

    private static @Nullable LivingEntity body(Entity e) {
        return e instanceof PartEntity<?> part ? part.getParent() instanceof LivingEntity l ? l : null : e instanceof LivingEntity l ? l : null;
    }

    /** 从 {@code from} 到 {@code to} 按开枪人看到的位置，先打中谁；没有是 null。不管方块，先自己截短。{@code inflate}：碰撞箱放大多少格。 */
    public static @Nullable EntityHitResult ray(Entity shooter, Vec3 from, Vec3 to, double inflate, Predicate<Entity> who) {
        var all = pierce(shooter, from, to, inflate, who);
        return all.isEmpty() ? null : all.getFirst();
    }

    /** 同 {@link #ray}，沿途每一个，由近到远。多体节的每一节单独算。 */
    public static List<EntityHitResult> pierce(Entity shooter, Vec3 from, Vec3 to, double inflate, Predicate<Entity> who) {
        double age = age(shooter);
        // 那时候在线上的，现在可能已经跑开了：每刻最多按一格算
        AABB area = new AABB(from, to).inflate(1 + inflate + age);
        List<EntityHitResult> out = new ArrayList<>();
        for (Entity e : shooter.level().getEntities(shooter, area, x -> !x.isSpectator() && x.isPickable() && !x.isPassengerOfSameVehicle(shooter) && who.test(x))) {
            AABB box = box(e, age).inflate(inflate);
            Vec3 at = box.contains(from) ? from : box.clip(from, to).orElse(null);
            if (at != null) out.add(new EntityHitResult(e, at));
        }
        out.sort(Comparator.comparingDouble(h -> h.getLocation().distanceToSqr(from)));
        return out;
    }
}
