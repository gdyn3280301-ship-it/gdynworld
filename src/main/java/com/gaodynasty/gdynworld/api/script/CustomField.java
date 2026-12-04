package com.gaodynasty.gdynworld.api.script;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 用原版效果云呈现的脚本区域场。每次施放创建自己的脚本实例。 */
public abstract class CustomField {
    private static final int PULSE_INTERVAL = 8;

    /** 生成区域场，持续时间以游戏刻为单位。返回是否成功入场。 */
    public final boolean spawn(ServerLevel level, @Nullable LivingEntity owner, Vec3 center, float radius,
                               int duration, ParticleOptions particles) {
        if (!(radius > 0) || !Float.isFinite(radius) || duration <= 0) {
            return false;
        }
        var cloud = new AreaEffectCloud(level, center.x, center.y + 0.1, center.z);
        cloud.setOwner(owner);
        cloud.setRadius(radius);
        cloud.setDuration(duration);
        cloud.setWaitTime(0);
        cloud.setParticle(particles);
        configure(cloud);
        if (!level.addFreshEntity(cloud)) {
            return false;
        }
        if (tracksMembers()) {
            pulse(level, cloud, level.getGameTime() + duration, new HashMap<>());
        }
        return true;
    }

    private void pulse(ServerLevel level, AreaEffectCloud cloud, long endAt, Map<UUID, LivingEntity> inside) {
        if (cloud.isRemoved() || level.getGameTime() >= endAt) {
            if (!cloud.isRemoved()) {
                cloud.discard();
            }
            inside.values().forEach(entity -> onLeave(level, entity));
            return;
        }
        Vec3 center = cloud.position();
        double radius = cloud.getRadius();
        var here = new HashMap<UUID, LivingEntity>();
        AABB area = new AABB(center, center).inflate(radius, 2, radius);
        for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, area,
                candidate -> candidate.isAlive() && accepts(candidate))) {
            double dx = entity.getX() - center.x;
            double dz = entity.getZ() - center.z;
            if (dx * dx + dz * dz > radius * radius) {
                continue;
            }
            here.put(entity.getUUID(), entity);
            if (inside.containsKey(entity.getUUID())) {
                onStay(level, entity);
            } else {
                onEnter(level, entity);
            }
        }
        inside.forEach((id, entity) -> {
            if (!here.containsKey(id)) {
                onLeave(level, entity);
            }
        });
        Gdyn.later(level, PULSE_INTERVAL, () -> pulse(level, cloud, endAt, here));
    }

    /** 配置原版云的药水效果、半径变化等属性。 */
    protected void configure(AreaEffectCloud cloud) {}

    /** 仅使用原版云机制的区域场可以关闭额外的成员采样。 */
    protected boolean tracksMembers() { return true; }

    /** 只将符合条件的生物视为区域成员。 */
    protected boolean accepts(LivingEntity entity) { return true; }

    protected void onEnter(ServerLevel level, LivingEntity entity) {}

    /** 每次采样成员仍在区域中时调用。 */
    protected void onStay(ServerLevel level, LivingEntity entity) {}

    protected void onLeave(ServerLevel level, LivingEntity entity) {}
}
