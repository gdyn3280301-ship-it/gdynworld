package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.projectile.ScriptProjectile;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** 脚本定义的投掷物。可声明为脚本内部类，每次投掷创建一个实例即可独立存状态。 */
public abstract class CustomProj {
    /**
     * 发射并同步物品外观。速度单位为格/刻；返回 null 表示实体未成功加入世界。
     */
    public final @Nullable ThrowableItemProjectile launch(ServerLevel level, @Nullable Entity owner,
                                                          Vec3 origin, Vec3 velocity, ItemStack appearance) {
        return launch(level, owner, origin, velocity, appearance, 1.0F);
    }

    /** `renderScale` 仅影响外观，碰撞仍由原版飞行处理。 */
    public final @Nullable ThrowableItemProjectile launch(ServerLevel level, @Nullable Entity owner,
                                                          Vec3 origin, Vec3 velocity, ItemStack appearance,
                                                          float renderScale) {
        var projectile = new ScriptProjectile(GdynEntities.SCRIPT_PROJECTILE.get(), level, this);
        projectile.setRenderScale(renderScale);
        projectile.setOwner(owner);
        projectile.setPos(origin.x, origin.y, origin.z);
        projectile.setDeltaMovement(velocity);
        if (!appearance.isEmpty()) {
            projectile.setItem(appearance);
        }
        return level.addFreshEntity(projectile) ? projectile : null;
    }

    /** 服务端每刻在原版飞行完成后调用。 */
    public void onTick(ServerLevel level, ThrowableItemProjectile projectile) {}

    /** 服务端收到原版命中时调用。重写后由脚本决定是否移除投掷物。 */
    public void onHit(ServerLevel level, ThrowableItemProjectile projectile, HitResult hit) {
        projectile.discard();
    }
}
