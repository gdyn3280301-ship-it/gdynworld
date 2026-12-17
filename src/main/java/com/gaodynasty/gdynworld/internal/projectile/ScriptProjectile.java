package com.gaodynasty.gdynworld.internal.projectile;

import com.gaodynasty.gdynworld.api.script.CustomProj;
import com.gaodynasty.gdynworld.api.script.Motion;
import com.gaodynasty.gdynworld.api.script.Proj;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/** 脚本投掷物：原版飞行和同步，服务端实体持有这一发的脚本和状态（运动、穿透、弹跳、寿命）。 */
public final class ScriptProjectile extends ThrowableItemProjectile implements Proj {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final EntityDataAccessor<Float> RENDER_SCALE =
            SynchedEntityData.defineId(ScriptProjectile.class, EntityDataSerializers.FLOAT);
    /** 重力同步给客户端（客户端自己模拟飞行，重力对不上会一跳一跳）。负数 = 原版。 */
    private static final EntityDataAccessor<Float> GRAVITY =
            SynchedEntityData.defineId(ScriptProjectile.class, EntityDataSerializers.FLOAT);
    private final @Nullable CustomProj script;
    private @Nullable Entity target;
    private Motion motion = Motion.NONE;
    private int age;
    private int pierced;
    private int bouncesLeft;
    private final Int2IntOpenHashMap lastHit = new Int2IntOpenHashMap();
    private final CompoundTag data = new CompoundTag();
    private double drag = -1;

    public ScriptProjectile(EntityType<? extends ThrowableItemProjectile> type, Level level) {
        this(type, level, null);
    }

    public ScriptProjectile(EntityType<? extends ThrowableItemProjectile> type, Level level, @Nullable CustomProj script) {
        super(type, level);
        this.script = script;
        if (script != null) {
            entityData.set(GRAVITY, (float) script.gravity());
            motion = script.motion();
            bouncesLeft = script.bounces();
            drag = script.drag();
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(RENDER_SCALE, 1.0F);
        builder.define(GRAVITY, -1.0F);
    }

    public float renderScale() {
        return entityData.get(RENDER_SCALE);
    }

    public void setRenderScale(float scale) {
        if (scale > 0 && Float.isFinite(scale)) {
            entityData.set(RENDER_SCALE, scale);
        }
    }

    @Override
    protected Item getDefaultItem() {
        return Items.SNOWBALL;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        double range = 128.0 * getViewScale();
        return distance < range * range;
    }

    @Override
    protected double getDefaultGravity() {
        float g = entityData.get(GRAVITY);
        return g >= 0 ? g : super.getDefaultGravity();
    }

    // ---- Proj ----

    @Override public Projectile entity() { return this; }
    @Override public @Nullable Entity target() { return target; }
    @Override public void setTarget(@Nullable Entity t) { this.target = t; }
    @Override public Motion motion() { return motion; }
    @Override public void setMotion(Motion m) { this.motion = m == null ? Motion.NONE : m; }
    @Override public int age() { return age; }
    @Override public int pierced() { return pierced; }
    @Override public int bouncesLeft() { return bouncesLeft; }
    @Override public CompoundTag data() { return data; }

    // ---- 飞行 ----

    @Override
    public void tick() {
        if (!(level() instanceof ServerLevel level)) {
            super.tick();
            return;
        }
        if (script == null) {
            discard();
            return;
        }
        try {
            if (motion != Motion.NONE) {
                Vec3 v = motion.next(this, getDeltaMovement());
                if (isRemoved()) {
                    return;
                }
                setDeltaMovement(v);
                hasImpulse = true;
            }
            boolean bounced = bouncedThisTick;
            bouncedThisTick = false;
            super.tick();
            if (isRemoved()) {
                return;
            }
            if (drag >= 0 && !isInWater() && !bouncedThisTick && !bounced) {   // 原版每刻 ×0.99 再减重力：换成脚本的阻力
                double g = getGravity();
                Vec3 v = getDeltaMovement().add(0, g, 0).scale(drag / 0.99).subtract(0, g, 0);
                setDeltaMovement(v);
            }
            age++;
            script.onTick(level, this);
            int life = script.lifetime();
            if (!isRemoved() && life > 0 && age >= life) {
                script.onExpire(level, this);
                discard();
            }
        } catch (RuntimeException e) {
            fail(script, e);
        }
    }

    private boolean bouncedThisTick;

    @Override
    protected boolean canHitEntity(Entity entity) {
        if (!super.canHitEntity(entity)) {
            return false;
        }
        if (script == null) {
            return true;
        }
        int at = lastHit.getOrDefault(entity.getId(), Integer.MIN_VALUE);
        return (at == Integer.MIN_VALUE || age - at >= script.hitInterval()) && script.canHit(this, entity);
    }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        super.onHitEntity(hit);
        if (!(level() instanceof ServerLevel level) || script == null || isRemoved()) {
            return;
        }
        lastHit.put(hit.getEntity().getId(), age);
        try {
            script.onHitEntity(level, this, hit);
        } catch (RuntimeException e) {
            fail(script, e);
            return;
        }
        if (!isRemoved() && ++pierced > script.pierce()) {
            discard();
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        super.onHitBlock(hit);   // 原版：方块的 onProjectileHit（标靶、钟、紫水晶……）
        if (!(level() instanceof ServerLevel level) || script == null || isRemoved()) {
            return;
        }
        try {
            script.onHitBlock(level, this, hit);
        } catch (RuntimeException e) {
            fail(script, e);
            return;
        }
        if (isRemoved()) {
            return;
        }
        if (bouncesLeft > 0) {
            bouncesLeft--;
            Vec3 n = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
            Vec3 v = getDeltaMovement();
            setDeltaMovement(v.subtract(n.scale(2 * v.dot(n))).scale(script.bounceKeep()));
            Vec3 at = hit.getLocation().add(n.scale(0.05));
            setPos(at.x, at.y, at.z);
            bouncedThisTick = true;
            hasImpulse = true;
        } else {
            discard();
        }
    }

    private void fail(CustomProj script, RuntimeException error) {
        LOGGER.error("Projectile script {} failed", script.getClass().getName(), error);
        discard();
    }
}
