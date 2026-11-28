package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

/**
 * A kind of building: a name, a blueprint (a vanilla structure template, same .nbt format as
 * structure blocks) and a category. Instances in the world are {@link BuildingInstance}s.
 * <p>
 * The rest is the building's side of the building ↔ NPC contract (NPCs never look at the
 * building's code, only at these numbers):
 * <ul>
 *   <li>{@code housing}: how many NPCs can live inside (they become data while inside);</li>
 *   <li>{@code storage}: slots of the building's own inventory (same interface as an NPC backpack).</li>
 * </ul>
 */
public record BuildingType(ResourceLocation id, String name, ResourceLocation structure, BuildingCategory category, Vec3i size,
                           int housing, int storage, int claimRadius) {
    /** Default land claim: the building's own chunk and the ring around it. */
    public static final int DEFAULT_CLAIM = 1;
    public static final int MAX_CLAIM = 4;

    public BuildingType(ResourceLocation id, String name, ResourceLocation structure, BuildingCategory category, Vec3i size,
                        int housing, int storage) {
        this(id, name, structure, category, size, housing, storage, DEFAULT_CLAIM);
    }
    public static final int MAX_HOUSING = 64;
    public static final int MAX_STORAGE = 54;

    public BuildingType(ResourceLocation id, String name, ResourceLocation structure, BuildingCategory category, Vec3i size) {
        this(id, name, structure, category, size, 0, 0, DEFAULT_CLAIM);
    }

    /** Shown name: the lang key {@code building.<ns>.<path>} if there is one (built-in types), else the stored name. */
    public net.minecraft.network.chat.Component displayName() {
        return net.minecraft.network.chat.Component.translatableWithFallback("building." + id.getNamespace() + "." + id.getPath(), name);
    }

    public BuildingType withSize(Vec3i newSize) {
        return new BuildingType(id, name, structure, category, newSize, housing, storage, claimRadius);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, BuildingType> STREAM_CODEC = StreamCodec.of(
            (buf, t) -> {
                buf.writeResourceLocation(t.id);
                buf.writeUtf(t.name, 64);
                buf.writeResourceLocation(t.structure);
                buf.writeVarInt(t.category.ordinal());
                buf.writeVarInt(t.size.getX());
                buf.writeVarInt(t.size.getY());
                buf.writeVarInt(t.size.getZ());
                buf.writeVarInt(t.housing);
                buf.writeVarInt(t.storage);
                buf.writeVarInt(t.claimRadius);
            },
            buf -> new BuildingType(buf.readResourceLocation(), buf.readUtf(64), buf.readResourceLocation(),
                    BuildingCategory.byId(buf.readVarInt()), new Vec3i(buf.readVarInt(), buf.readVarInt(), buf.readVarInt()),
                    Math.min(buf.readVarInt(), MAX_HOUSING), Math.min(buf.readVarInt(), MAX_STORAGE), Math.min(buf.readVarInt(), MAX_CLAIM)));

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", id.toString());
        tag.putString("Name", name);
        tag.putString("Structure", structure.toString());
        tag.putInt("Category", category.ordinal());
        tag.putIntArray("Size", new int[] {size.getX(), size.getY(), size.getZ()});
        tag.putInt("Housing", housing);
        tag.putInt("Storage", storage);
        tag.putInt("Claim", claimRadius);
        return tag;
    }

    public static BuildingType load(CompoundTag tag) {
        int[] s = tag.getIntArray("Size");
        return new BuildingType(ResourceLocation.parse(tag.getString("Id")), tag.getString("Name"),
                ResourceLocation.parse(tag.getString("Structure")), BuildingCategory.byId(tag.getInt("Category")),
                s.length == 3 ? new Vec3i(s[0], s[1], s[2]) : Vec3i.ZERO,
                Math.min(tag.getInt("Housing"), MAX_HOUSING), Math.min(tag.getInt("Storage"), MAX_STORAGE),
                tag.contains("Claim") ? Math.min(tag.getInt("Claim"), MAX_CLAIM) : DEFAULT_CLAIM);
    }
}
