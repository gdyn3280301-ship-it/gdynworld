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
public final class BuildingInstance implements com.gaodynasty.gdynworld.internal.api.InventoryHolder {
    private final UUID id;
    private final ResourceLocation typeId;
    private final BlockPos origin;
    private final Rotation rotation;
    @Nullable
    private final UUID owner;
    private BoundingBox bounds;
    private float completeness;
    /** Game time of the last building progress (or of the declaration); -1 = not known yet. */
    long lastProgress = -1;
    /** Game time it stopped working after having worked; -1 while working or never activated. */
    long brokenSince = -1;
    /** Set the first time the building is 100% complete; only then does it ever work. */
    private boolean activated;

    /** The building's own inventory (the same interface as an NPC backpack); sized by its type. */
    private final Storage storage = new Storage();
    /** NPCs living inside, as saved entity data (no entities while inside). */
    private final java.util.List<CompoundTag> residents = new java.util.ArrayList<>();
    /** Called when stored data changes (set by the manager, so it saves). */
    Runnable onChange = () -> {};

    private final class Storage extends net.neoforged.neoforge.items.ItemStackHandler {
        Storage() {
            super(0);
        }

        @Override
        protected void onContentsChanged(int slot) {
            onChange.run();
        }

        /** Grows/shrinks to {@code size}; returns what no longer fits. */
        java.util.List<net.minecraft.world.item.ItemStack> resize(int size) {
            java.util.List<net.minecraft.world.item.ItemStack> overflow = new java.util.ArrayList<>();
            if (size == stacks.size()) {
                return overflow;
            }
            net.minecraft.core.NonNullList<net.minecraft.world.item.ItemStack> next =
                    net.minecraft.core.NonNullList.withSize(size, net.minecraft.world.item.ItemStack.EMPTY);
            for (int i = 0; i < stacks.size(); i++) {
                if (i < size) {
                    next.set(i, stacks.get(i));
                } else if (!stacks.get(i).isEmpty()) {
                    overflow.add(stacks.get(i));
                }
            }
            stacks = next;
            onChange.run();
            return overflow;
        }
    }

    @Override
    public net.neoforged.neoforge.items.IItemHandlerModifiable inventory() {
        return storage;
    }

    public net.neoforged.neoforge.items.IItemHandlerModifiable storage() {
        return storage;
    }

    /** Matches the storage to the type; returns items that no longer fit (to drop). */
    java.util.List<net.minecraft.world.item.ItemStack> resizeStorage(int size) {
        return storage.resize(size);
    }

    public java.util.List<CompoundTag> residents() {
        return residents;
    }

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

    /** Being taken down: the record goes away once nothing of it is left (cancelling keeps it). */
    private boolean demolishing;

    public boolean demolishing() {
        return demolishing;
    }

    void setDemolishing(boolean value) {
        if (demolishing != value) {
            demolishing = value;
            onChange.run();
        }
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

    CompoundTag save(net.minecraft.core.HolderLookup.Provider registries) {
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
        tag.putBoolean("Demolishing", demolishing);
        tag.putLong("LastProgress", lastProgress);
        tag.putLong("BrokenSince", brokenSince);
        tag.put("Storage", storage.serializeNBT(registries));
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        list.addAll(residents);
        tag.put("Residents", list);
        return tag;
    }

    static BuildingInstance load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        BlockPos origin = NbtUtils.readBlockPos(tag, "Origin").orElse(BlockPos.ZERO);
        int[] b = tag.getIntArray("Bounds");
        BoundingBox bounds = b.length == 6 ? new BoundingBox(b[0], b[1], b[2], b[3], b[4], b[5]) : new BoundingBox(origin);
        BuildingInstance building = new BuildingInstance(tag.getUUID("Id"), ResourceLocation.parse(tag.getString("Type")), origin,
                Rotation.values()[Math.floorMod(tag.getInt("Rotation"), 4)], tag.hasUUID("Owner") ? tag.getUUID("Owner") : null,
                bounds, tag.getFloat("Completeness"));
        building.activated = tag.getBoolean("Activated");
        building.demolishing = tag.getBoolean("Demolishing");
        building.lastProgress = tag.contains("LastProgress") ? tag.getLong("LastProgress") : -1;
        building.brokenSince = tag.contains("BrokenSince") ? tag.getLong("BrokenSince") : -1;
        if (tag.contains("Storage")) {
            building.storage.deserializeNBT(registries, tag.getCompound("Storage"));
        }
        net.minecraft.nbt.ListTag list = tag.getList("Residents", net.minecraft.nbt.Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            building.residents.add(list.getCompound(i));
        }
        return building;
    }
}
