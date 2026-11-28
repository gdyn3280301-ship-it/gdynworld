package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the client knows about buildings: the building types, and the buildings of the dimension
 * the player is in. Filled by sync packets. Plain data (no client-only classes), so the packet
 * handlers can live in common code.
 */
public final class ClientBuildings {
    /** A building as the client sees it. */
    public record View(UUID id, ResourceLocation typeId, BoundingBox bounds, float completeness, boolean activated,
                       net.minecraft.core.BlockPos origin, int rotation, int residents, boolean demolishing) {
        public static final StreamCodec<RegistryFriendlyByteBuf, View> STREAM_CODEC = StreamCodec.of(
                (buf, v) -> {
                    buf.writeUUID(v.id);
                    buf.writeResourceLocation(v.typeId);
                    buf.writeVarInt(v.bounds.minX());
                    buf.writeVarInt(v.bounds.minY());
                    buf.writeVarInt(v.bounds.minZ());
                    buf.writeVarInt(v.bounds.maxX());
                    buf.writeVarInt(v.bounds.maxY());
                    buf.writeVarInt(v.bounds.maxZ());
                    buf.writeFloat(v.completeness);
                    buf.writeBoolean(v.activated);
                    buf.writeBlockPos(v.origin);
                    buf.writeVarInt(v.rotation);
                    buf.writeVarInt(v.residents);
                    buf.writeBoolean(v.demolishing);
                },
                buf -> new View(buf.readUUID(), buf.readResourceLocation(),
                        new BoundingBox(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()),
                        buf.readFloat(), buf.readBoolean(), buf.readBlockPos(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean()));
    }

    private static volatile List<BuildingType> types = List.of();
    private static volatile List<View> buildings = List.of();

    private ClientBuildings() {}

    public static List<BuildingType> types() {
        return types;
    }

    @Nullable
    public static BuildingType type(ResourceLocation id) {
        for (BuildingType t : types) {
            if (t.id().equals(id)) {
                return t;
            }
        }
        return null;
    }

    private static volatile Map<ResourceLocation, List<BlueprintCells.Cell>> blueprints = Map.of();

    /** Template-relative blocks of a type's blueprint (empty if unknown). */
    public static List<BlueprintCells.Cell> blueprint(ResourceLocation typeId) {
        return blueprints.getOrDefault(typeId, List.of());
    }

    static void setBlueprints(List<BuildingSync.BlueprintsPayload.Entry> list) {
        Map<ResourceLocation, List<BlueprintCells.Cell>> map = new java.util.HashMap<>();
        list.forEach(e -> map.put(e.typeId(), List.copyOf(e.cells())));
        blueprints = map;
    }

    @Nullable
    public static View building(UUID id) {
        for (View v : buildings) {
            if (v.id().equals(id)) {
                return v;
            }
        }
        return null;
    }

    /** The smallest building containing this block, or null. */
    @Nullable
    public static View at(net.minecraft.core.BlockPos pos) {
        View best = null;
        long bestVolume = Long.MAX_VALUE;
        for (View v : buildings) {
            if (v.bounds().isInside(pos)) {
                long volume = (long) v.bounds().getXSpan() * v.bounds().getYSpan() * v.bounds().getZSpan();
                if (volume < bestVolume) {
                    best = v;
                    bestVolume = volume;
                }
            }
        }
        return best;
    }

    public static List<View> buildings() {
        return buildings;
    }

    static void setTypes(List<BuildingType> list) {
        types = List.copyOf(list);
    }

    static void setBuildings(List<View> list) {
        buildings = List.copyOf(list);
    }
}
