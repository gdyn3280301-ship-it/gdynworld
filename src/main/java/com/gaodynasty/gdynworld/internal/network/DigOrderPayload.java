package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Client → server: a dig order for these NPCs.
 * BOX: every block from {@code from} to {@code to} (inclusive). VEIN: the vein connected to {@code from}.
 */
public record DigOrderPayload(Mode mode, List<Integer> npcIds, BlockPos from, BlockPos to) implements CustomPacketPayload {
    public enum Mode { BOX, VEIN }

    public static final Type<DigOrderPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "dig_order"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DigOrderPayload> STREAM_CODEC =
            StreamCodec.ofMember(DigOrderPayload::write, DigOrderPayload::read);

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeEnum(mode);
        buf.writeVarInt(npcIds.size());
        npcIds.forEach(buf::writeVarInt);
        buf.writeBlockPos(from);
        buf.writeBlockPos(to);
    }

    private static DigOrderPayload read(RegistryFriendlyByteBuf buf) {
        Mode mode = buf.readEnum(Mode.class);
        int count = buf.readVarInt();
        if (count < 0 || count > NpcCommandPayload.MAX_NPCS) {
            throw new IllegalArgumentException("Too many NPCs in one order: " + count);
        }
        List<Integer> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ids.add(buf.readVarInt());
        }
        return new DigOrderPayload(mode, ids, buf.readBlockPos(), buf.readBlockPos());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
