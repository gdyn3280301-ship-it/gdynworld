package com.gaodynasty.gdynworld.internal.projectile;

import com.gaodynasty.gdynworld.api.script.CustomProj;
import com.mojang.logging.LogUtils;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/** 原版飞行和同步由共用实体负责，服务端实体持有本次发射的脚本实例。 */
public final class ScriptProjectile extends ThrowableItemProjectile {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final EntityDataAccessor<Float> RENDER_SCALE =
            SynchedEntityData.defineId(ScriptProjectile.class, EntityDataSerializers.FLOAT);
    private final @Nullable CustomProj script;

    public ScriptProjectile(EntityType<? extends ThrowableItemProjectile> type, Level level) {
        this(type, level, null);
    }

    public ScriptProjectile(EntityType<? extends ThrowableItemProjectile> type, Level level, @Nullable CustomProj script) {
        super(type, level);
        this.script = script;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(RENDER_SCALE, 1.0F);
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
    public void tick() {
        if (!(level() instanceof ServerLevel level)) {
            super.tick();
            return;
        }
        if (script == null) {
            discard();
            return;
        }
        super.tick();
        if (!isRemoved()) {
            try {
                script.onTick(level, this);
            } catch (RuntimeException e) {
                fail(script, e);
            }
        }
    }

    @Override
    protected void onHit(HitResult hit) {
        super.onHit(hit);
        if (level() instanceof ServerLevel level && script != null && !isRemoved()) {
            try {
                script.onHit(level, this, hit);
            } catch (RuntimeException e) {
                fail(script, e);
            }
        }
    }

    private void fail(CustomProj script, RuntimeException error) {
        LOGGER.error("Projectile script {} failed", script.getClass().getName(), error);
        discard();
    }
}
