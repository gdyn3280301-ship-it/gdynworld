package com.gaodynasty.gdynworld.internal.npc.body;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.entity.PartEntity;
import org.jetbrains.annotations.Nullable;

/** NPC 的一节（照原版 {@code EnderDragonPart}）：只有碰撞箱，打它等于打本体，不存档、不单独同步。 */
public final class NpcPart extends PartEntity<GdynNpc> {
    public final int index;
    public final String name;
    private final float damage;
    private final EntityDimensions size;

    public NpcPart(GdynNpc parent, int index, String name, float width, float height, float damage) {
        super(parent);
        this.index = index;
        this.name = name;
        this.damage = damage;
        this.size = EntityDimensions.scalable(width, height);
        this.noPhysics = true;
        refreshDimensions();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    @Nullable
    public ItemStack getPickResult() {
        return getParent().getPickResult();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return !isInvulnerableTo(source) && getParent().hurtPart(this, source, amount * damage);
    }

    @Override
    public boolean is(Entity entity) {
        return this == entity || getParent() == entity;
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return size;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }
}
