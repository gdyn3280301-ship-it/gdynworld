package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Client → server: these NPCs JOIN an existing dig site, or CANCEL it (all its workers stop). */
public record DigSitePayload(Action action, UUID siteId, List<Integer> npcIds) implements CustomPacketPayload {
    public enum Action { JOIN, CANCEL }

    public static final Type<DigSitePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "dig_site"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DigSitePayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeEnum(p.action);
                buf.writeUUID(p.siteId);
                buf.writeVarInt(p.npcIds.size());
                p.npcIds.forEach(buf::writeVarInt);
            },
            buf -> {
                Action action = buf.readEnum(Action.class);
                UUID id = buf.readUUID();
                int count = buf.readVarInt();
                if (count < 0 || count > NpcCommandPayload.MAX_NPCS) {
                    throw new IllegalArgumentException("Too many NPCs: " + count);
                }
                List<Integer> ids = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    ids.add(buf.readVarInt());
                }
                return new DigSitePayload(action, id, ids);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
