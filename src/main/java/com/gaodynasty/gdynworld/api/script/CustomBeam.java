package com.gaodynasty.gdynworld.api.script;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** 即时射线。原版检测方块与第一个符合条件的生物，脚本提供呈现和命中效果。 */
public abstract class CustomBeam {
    public final void fire(ServerLevel level, LivingEntity owner, Vec3 from, Vec3 direction, double range) {
        double lengthSqr = direction.lengthSqr();
        if (!Double.isFinite(range) || range <= 0 || !Double.isFinite(lengthSqr) || lengthSqr < 1.0e-6) {
            return;
        }
        Vec3 end = from.add(direction.normalize().scale(range));
        var block = level.clip(new ClipContext(from, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        Vec3 limit = block.getLocation();
        var entity = ProjectileUtil.getEntityHitResult(level, owner, from, limit, new AABB(from, limit).inflate(0.25),
                candidate -> candidate instanceof LivingEntity living && living.isAlive() && accepts(owner, living), 0.15F);
        HitResult result = entity != null ? entity : block;
        draw(level, from, result.getLocation());
        if (entity != null && entity.getEntity() instanceof LivingEntity living) {
            onHitEntity(level, owner, living);
        } else if (block.getType() == HitResult.Type.BLOCK) {
            onHitBlock(level, owner, block);
        }
    }

    protected boolean accepts(LivingEntity owner, LivingEntity target) { return true; }

    protected void draw(ServerLevel level, Vec3 from, Vec3 to) {}

    protected void onHitEntity(ServerLevel level, LivingEntity owner, LivingEntity target) {}

    protected void onHitBlock(ServerLevel level, LivingEntity owner, BlockHitResult hit) {}
}
