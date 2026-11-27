package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.network.NpcCommandPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Client → server: declare a building here (it exists from now on, completeness 0) and have these NPCs build it. */
public record DeclareBuildingPayload(ResourceLocation typeId, BlockPos origin, int rotation, List<Integer> npcIds)
        implements CustomPacketPayload {
    public static final Type<DeclareBuildingPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "declare_building"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DeclareBuildingPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeResourceLocation(p.typeId);
                buf.writeBlockPos(p.origin);
                buf.writeVarInt(p.rotation);
                buf.writeVarInt(p.npcIds.size());
                p.npcIds.forEach(buf::writeVarInt);
            },
            buf -> {
                ResourceLocation type = buf.readResourceLocation();
                BlockPos origin = buf.readBlockPos();
                int rotation = buf.readVarInt();
                int count = buf.readVarInt();
                if (count < 0 || count > NpcCommandPayload.MAX_NPCS) {
                    throw new IllegalArgumentException("Too many NPCs: " + count);
                }
                List<Integer> ids = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    ids.add(buf.readVarInt());
                }
                return new DeclareBuildingPayload(type, origin, rotation, ids);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
