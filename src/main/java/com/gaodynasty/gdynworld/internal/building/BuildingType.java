package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

/**
 * A kind of building: a name, a blueprint (a vanilla structure template, same .nbt format as
 * structure blocks) and a category. Instances in the world are {@link BuildingInstance}s.
 */
public record BuildingType(ResourceLocation id, String name, ResourceLocation structure, BuildingCategory category, Vec3i size) {

    public static final StreamCodec<RegistryFriendlyByteBuf, BuildingType> STREAM_CODEC = StreamCodec.of(
            (buf, t) -> {
                buf.writeResourceLocation(t.id);
                buf.writeUtf(t.name, 64);
                buf.writeResourceLocation(t.structure);
                buf.writeVarInt(t.category.ordinal());
                buf.writeVarInt(t.size.getX());
                buf.writeVarInt(t.size.getY());
                buf.writeVarInt(t.size.getZ());
            },
            buf -> new BuildingType(buf.readResourceLocation(), buf.readUtf(64), buf.readResourceLocation(),
                    BuildingCategory.byId(buf.readVarInt()), new Vec3i(buf.readVarInt(), buf.readVarInt(), buf.readVarInt())));

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", id.toString());
        tag.putString("Name", name);
        tag.putString("Structure", structure.toString());
        tag.putInt("Category", category.ordinal());
        tag.putIntArray("Size", new int[] {size.getX(), size.getY(), size.getZ()});
        return tag;
    }

    public static BuildingType load(CompoundTag tag) {
        int[] s = tag.getIntArray("Size");
        return new BuildingType(ResourceLocation.parse(tag.getString("Id")), tag.getString("Name"),
                ResourceLocation.parse(tag.getString("Structure")), BuildingCategory.byId(tag.getInt("Category")),
                s.length == 3 ? new Vec3i(s[0], s[1], s[2]) : Vec3i.ZERO);
    }
}
