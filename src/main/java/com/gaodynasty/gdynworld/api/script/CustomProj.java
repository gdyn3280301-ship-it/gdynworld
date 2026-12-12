package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.projectile.ScriptArrow;
import com.gaodynasty.gdynworld.internal.projectile.ScriptProjectile;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 脚本投射物。写一个子类，重写需要的设置和回调，用 {@link #launch} 发投掷物、{@link #arrow} 发箭。飞行、碰撞、同步都是原版的。
 * <ul>
 *   <li><b>设置</b>（可重写的方法，每发读一次）：{@link #gravity}、{@link #drag}、{@link #lifetime}、{@link #pierce}、
 *       {@link #hitInterval}、{@link #bounces}、{@link #bounceKeep}、{@link #motion}、{@link #canHit}。</li>
 *   <li><b>回调</b>（服务端）：{@link #onLaunch}、{@link #onTick}、{@link #onHitEntity}、{@link #onHitBlock}、{@link #onExpire}。
 *       默认行为（穿透用完消失、弹跳、撞墙消失、到寿命消失）在回调之后由内核做，回调里 {@code p.discard()} 可以提前结束。</li>
 *   <li><b>外观</b>：投掷物默认显示物品（{@code appearance}，空 = 不画），可以再挂着色器 {@link Shaders#on}；箭用原版箭的模型。</li>
 *   <li><b>运动</b>：{@link Motion}（追踪、加速、摆动、环绕、回旋，可叠加）。每发的追踪目标等状态在 {@link Proj} 里。</li>
 * </ul>
 * 同一个脚本对象可以发很多发。投射物不存档（卸载就没了）。
 */
public abstract class CustomProj {
    // ---- 发射 ----

    /** 发一个投掷物（物品外观）。速度单位格/刻；返回 null 表示没加进世界。 */
    public final @Nullable Proj launch(ServerLevel level, @Nullable Entity owner, Vec3 origin, Vec3 velocity, ItemStack appearance) {
        return launch(level, owner, origin, velocity, appearance, 1.0F, null);
    }

    /**
     * 发一个投掷物。{@code renderScale} 只影响外观；{@code appearance} 空 = 不画物品（只靠着色器或粒子）；
     * {@code target} 给追踪 / 环绕用。
     */
    public final @Nullable Proj launch(ServerLevel level, @Nullable Entity owner, Vec3 origin, Vec3 velocity, ItemStack appearance,
                                       float renderScale, @Nullable Entity target) {
        var projectile = new ScriptProjectile(GdynEntities.SCRIPT_PROJECTILE.get(), level, this);
        projectile.setRenderScale(renderScale);
        projectile.setOwner(owner);
        projectile.setPos(origin.x, origin.y, origin.z);
        projectile.setDeltaMovement(velocity);
        projectile.setItem(appearance);
        projectile.setTarget(target);
        if (!level.addFreshEntity(projectile)) {
            return null;
        }
        onLaunch(level, projectile);
        return projectile;
    }

    /**
     * 发一支箭（原版 {@code AbstractArrow}：会插在方块上、暴击、原版伤害和击退、穿透用原版的穿透等级）。
     * {@code damage} 是原版的基础伤害（普通箭 2）；{@code pickup} 能不能捡回来。
     */
    public final @Nullable Proj arrow(ServerLevel level, @Nullable Entity owner, Vec3 origin, Vec3 velocity, double damage,
                                      boolean pickup, @Nullable Entity target) {
        var arrow = new ScriptArrow(GdynEntities.SCRIPT_ARROW.get(), level, this);
        arrow.setOwner(owner);
        arrow.setPos(origin.x, origin.y, origin.z);
        arrow.setDeltaMovement(velocity);
        arrow.setBaseDamage(damage);
        arrow.pickup = pickup ? AbstractArrow.Pickup.ALLOWED : AbstractArrow.Pickup.DISALLOWED;
        arrow.setTarget(target);
        if (pierce() > 0) {
            arrow.setPierce((byte) Math.min(127, pierce()));
        }
        if (!level.addFreshEntity(arrow)) {
            return null;
        }
        onLaunch(level, arrow);
        return arrow;
    }

    // ---- 设置 ----

    /** 每刻重力（格/刻²）。负数 = 原版默认（投掷物 0.03，箭 0.05）。 */
    public double gravity() {
        return -1;
    }

    /** 每刻速度保留比例（空气里）。负数 = 原版默认（0.99；水里原版 0.8 / 箭 0.6 照旧）。 */
    public double drag() {
        return -1;
    }

    /** 寿命（刻），到了调 {@link #onExpire} 然后消失。0 = 不限（原版投掷物飞出世界才没）。 */
    public int lifetime() {
        return 200;
    }

    /** 穿透：能多打几个实体（0 = 打中第一个就停）。箭用原版穿透等级。 */
    public int pierce() {
        return 0;
    }

    /** 穿透时同一个实体隔多少刻才能再被打中。 */
    public int hitInterval() {
        return 10;
    }

    /** 撞方块能弹几次（只有投掷物）。 */
    public int bounces() {
        return 0;
    }

    /** 弹一次保留多少速度。 */
    public double bounceKeep() {
        return 0.7;
    }

    /** 这一发的运动方式（发射时取一次，之后可以 {@link Proj#setMotion} 换）。 */
    public Motion motion() {
        return Motion.NONE;
    }

    /** 能不能打中这个实体（在原版判定之后再筛；默认不打主人和主人的坐骑）。 */
    public boolean canHit(Proj p, Entity entity) {
        Entity owner = p.owner();
        return owner == null || entity != owner && !owner.isPassengerOfSameVehicle(entity);
    }

    // ---- 回调（服务端） ----

    public void onLaunch(ServerLevel level, Proj p) {}

    /** 每刻在原版飞行之后。 */
    public void onTick(ServerLevel level, Proj p) {}

    /** 打中实体（箭在原版伤害之后）。 */
    public void onHitEntity(ServerLevel level, Proj p, EntityHitResult hit) {}

    /** 撞到方块（弹跳之前）。 */
    public void onHitBlock(ServerLevel level, Proj p, BlockHitResult hit) {}

    /** 到寿命了（之后消失）。 */
    public void onExpire(ServerLevel level, Proj p) {}
}
