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
 * 保存客户端已知的建筑类型和玩家当前维度的建筑，由同步数据包填充。数据类可在两端使用，因此网络处理程序可放在公共代码中。
 */
public final class ClientBuildings {
    /** 客户看到的建筑物。 */
    public record View(UUID id, ResourceLocation typeId, BoundingBox bounds, float completeness, boolean activated,
                       net.minecraft.core.BlockPos origin, int rotation, int residents, boolean demolishing,
                       List<InteractionInfo> interactions, List<ResidentInfo> residentInfo, String side) {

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
                    buf.writeVarInt(v.interactions.size());
                    v.interactions.forEach(i -> InteractionInfo.CODEC.encode(buf, i));
                    ResidentInfo.LIST.encode(buf, v.residentInfo);
                    buf.writeUtf(v.side, 128);
                },
                buf -> new View(buf.readUUID(), buf.readResourceLocation(),
                        new BoundingBox(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()),
                        buf.readFloat(), buf.readBoolean(), buf.readBlockPos(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                        readStrings(buf), ResidentInfo.LIST.decode(buf), buf.readUtf(128)));

        private static List<InteractionInfo> readStrings(RegistryFriendlyByteBuf buf) {
            int n = Math.min(buf.readVarInt(), 64);
            List<InteractionInfo> out = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                out.add(InteractionInfo.CODEC.decode(buf));
            }
            return out;
        }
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

    /** 类型的模板相关方块 蓝图 (如果未知，则空). */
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

    /** 最小的建筑物包含这个方块，或 null. */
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
