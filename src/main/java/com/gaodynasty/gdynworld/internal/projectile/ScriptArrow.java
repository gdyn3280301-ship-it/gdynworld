package com.gaodynasty.gdynworld.internal.projectile;

import com.gaodynasty.gdynworld.api.script.CustomProj;
import com.gaodynasty.gdynworld.api.script.Motion;
import com.gaodynasty.gdynworld.api.script.Proj;
import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/** 脚本箭：原版箭（插地、暴击、伤害、击退、穿透），加上脚本的运动、回调和寿命。 */
public final class ScriptArrow extends AbstractArrow implements Proj {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final EntityDataAccessor<Float> GRAVITY = SynchedEntityData.defineId(ScriptArrow.class, EntityDataSerializers.FLOAT);
    private final @Nullable CustomProj script;
    private @Nullable Entity target;
    private Motion motion = Motion.NONE;
    private int age;
    private int pierced;
    private final CompoundTag data = new CompoundTag();

    public ScriptArrow(EntityType<? extends AbstractArrow> type, Level level) {
        this(type, level, null);
    }

    public ScriptArrow(EntityType<? extends AbstractArrow> type, Level level, @Nullable CustomProj script) {
        super(type, level);
        this.script = script;
        if (script != null) {
            entityData.set(GRAVITY, (float) script.gravity());
            motion = script.motion();
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(GRAVITY, -1.0F);
    }

    @Override
    protected double getDefaultGravity() {
        float g = entityData.get(GRAVITY);
        return g >= 0 ? g : super.getDefaultGravity();
    }

    @Override
    protected ItemStack getDefaultPickupItem() {
        return new ItemStack(Items.ARROW);
    }

    public void setPierce(byte level) {
        setPierceLevel(level);
    }

    @Override public Projectile entity() { return this; }
    @Override public @Nullable Entity target() { return target; }
    @Override public void setTarget(@Nullable Entity t) { this.target = t; }
    @Override public Motion motion() { return motion; }
    @Override public void setMotion(Motion m) { this.motion = m == null ? Motion.NONE : m; }
    @Override public int age() { return age; }
    @Override public int pierced() { return pierced; }
    @Override public int bouncesLeft() { return 0; }
    @Override public CompoundTag data() { return data; }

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
            if (motion != Motion.NONE && !inGround) {
                Vec3 v = motion.next(this, getDeltaMovement());
                if (isRemoved()) {
                    return;
                }
                setDeltaMovement(v);
                hasImpulse = true;
            }
            super.tick();
            if (isRemoved()) {
                return;
            }
            double drag = script.drag();
            if (drag >= 0 && !inGround && !isInWater()) {
                double g = getGravity();
                setDeltaMovement(getDeltaMovement().add(0, g, 0).scale(drag / 0.99).subtract(0, g, 0));
            }
            age++;
            script.onTick(level, this);
            int life = script.lifetime();
            if (!isRemoved() && life > 0 && age >= life) {
                script.onExpire(level, this);
                discard();
            }
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    @Override
    protected boolean canHitEntity(Entity entity) {
        return super.canHitEntity(entity) && (script == null || script.canHit(this, entity));
    }

    @Override
    protected void onHitEntity(EntityHitResult hit) {
        super.onHitEntity(hit);   // 原版伤害、击退、穿透
        if (level() instanceof ServerLevel level && script != null) {
            pierced++;
            try {
                script.onHitEntity(level, this, hit);
            } catch (RuntimeException e) {
                fail(e);
            }
        }
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        super.onHitBlock(hit);   // 原版：插进方块
        if (level() instanceof ServerLevel level && script != null && !isRemoved()) {
            try {
                script.onHitBlock(level, this, hit);
            } catch (RuntimeException e) {
                fail(e);
            }
        }
    }

    private void fail(RuntimeException error) {
        LOGGER.error("Arrow script {} failed", script == null ? "?" : script.getClass().getName(), error);
        discard();
    }
}
