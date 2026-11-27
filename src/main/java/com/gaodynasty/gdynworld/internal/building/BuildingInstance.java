package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * One building in the world. It exists from the moment it is declared (placed); how much of it is
 * actually standing is its {@link #completeness()} (0..1), recomputed from the real blocks.
 * Buildings are plain data owned by the {@link BuildingManager}, independent of any NPC.
 */
public final class BuildingInstance {
    private final UUID id;
    private final ResourceLocation typeId;
    private final BlockPos origin;
    private final Rotation rotation;
    @Nullable
    private final UUID owner;
    private BoundingBox bounds;
    private float completeness;
    /** Set the first time the building is 100% complete; only then does it ever work. */
    private boolean activated;

    /** Once activated, a damaged building keeps working down to this completeness. TODO: config. */
    public static final float FUNCTIONAL_THRESHOLD = 0.75F;

    public BuildingInstance(UUID id, ResourceLocation typeId, BlockPos origin, Rotation rotation, @Nullable UUID owner,
                            BoundingBox bounds, float completeness) {
        this.id = id;
        this.typeId = typeId;
        this.origin = origin;
        this.rotation = rotation;
        this.owner = owner;
        this.bounds = bounds;
        this.completeness = completeness;
    }

    public UUID id() {
        return id;
    }

    public ResourceLocation typeId() {
        return typeId;
    }

    public BlockPos origin() {
        return origin;
    }

    public Rotation rotation() {
        return rotation;
    }

    @Nullable
    public UUID owner() {
        return owner;
    }

    public BoundingBox bounds() {
        return bounds;
    }

    public float completeness() {
        return completeness;
    }

    public boolean activated() {
        return activated;
    }

    /** Whether the building works now: it was completed once, and isn't too damaged. */
    public boolean functional() {
        return activated && completeness >= FUNCTIONAL_THRESHOLD;
    }

    /** Returns true if the value changed noticeably (worth syncing). */
    boolean setCompleteness(float value) {
        boolean changed = Math.abs(value - completeness) >= 0.005F;
        completeness = value;
        if (!activated && value >= 0.9999F) {
            activated = true;
            changed = true;
        }
        return changed;
    }

    void setBounds(BoundingBox bounds) {
        this.bounds = bounds;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Type", typeId.toString());
        tag.put("Origin", NbtUtils.writeBlockPos(origin));
        tag.putInt("Rotation", rotation.ordinal());
        if (owner != null) {
            tag.putUUID("Owner", owner);
        }
        tag.putIntArray("Bounds", new int[] {bounds.minX(), bounds.minY(), bounds.minZ(), bounds.maxX(), bounds.maxY(), bounds.maxZ()});
        tag.putFloat("Completeness", completeness);
        tag.putBoolean("Activated", activated);
        return tag;
    }

    static BuildingInstance load(CompoundTag tag) {
        BlockPos origin = NbtUtils.readBlockPos(tag, "Origin").orElse(BlockPos.ZERO);
        int[] b = tag.getIntArray("Bounds");
        BoundingBox bounds = b.length == 6 ? new BoundingBox(b[0], b[1], b[2], b[3], b[4], b[5]) : new BoundingBox(origin);
        BuildingInstance building = new BuildingInstance(tag.getUUID("Id"), ResourceLocation.parse(tag.getString("Type")), origin,
                Rotation.values()[Math.floorMod(tag.getInt("Rotation"), 4)], tag.hasUUID("Owner") ? tag.getUUID("Owner") : null,
                bounds, tag.getFloat("Completeness"));
        building.activated = tag.getBoolean("Activated");
        return building;
    }
}
