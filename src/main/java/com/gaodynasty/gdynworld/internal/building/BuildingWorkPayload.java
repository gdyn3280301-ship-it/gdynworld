package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.network.NpcCommandPayload;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Client → server: these NPCs build / repair this building (join its site or start one). */
public record BuildingWorkPayload(UUID buildingId, List<Integer> npcIds) implements CustomPacketPayload {
    public static final Type<BuildingWorkPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "building_work"));

    public static final StreamCodec<RegistryFriendlyByteBuf, BuildingWorkPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                UUIDUtil.STREAM_CODEC.encode(buf, p.buildingId);
                buf.writeVarInt(p.npcIds.size());
                p.npcIds.forEach(buf::writeVarInt);
            },
            buf -> {
                UUID id = UUIDUtil.STREAM_CODEC.decode(buf);
                int count = buf.readVarInt();
                if (count < 0 || count > NpcCommandPayload.MAX_NPCS) {
                    throw new IllegalArgumentException("Too many NPCs: " + count);
                }
                List<Integer> ids = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    ids.add(buf.readVarInt());
                }
                return new BuildingWorkPayload(id, ids);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
