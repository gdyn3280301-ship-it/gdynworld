package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.menu.ControlMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Client → server: the full list of NPC views the player wants open (in window order).
 * Empty = close all views (back to the plain inventory).
 */
public record SetNpcViewsPayload(List<Integer> npcIds) implements CustomPacketPayload {
    public static final Type<SetNpcViewsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "set_npc_views"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SetNpcViewsPayload> STREAM_CODEC =
            StreamCodec.ofMember(SetNpcViewsPayload::write, SetNpcViewsPayload::read);

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeVarInt(npcIds.size());
        npcIds.forEach(buf::writeVarInt);
    }

    private static SetNpcViewsPayload read(RegistryFriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > ControlMenu.MAX_NPCS) {
            throw new IllegalArgumentException("Too many NPC views: " + count);
        }
        List<Integer> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ids.add(buf.readVarInt());
        }
        return new SetNpcViewsPayload(ids);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
