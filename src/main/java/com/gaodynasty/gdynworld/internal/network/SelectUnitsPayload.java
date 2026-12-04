package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * 服务端 → 客户端：选中这些单位（比如刚从建筑里请出来的住户），{@code append} 时加到现有选区。
 * 实体可能比这个包晚一点到客户端，客户端会等一会儿再选上。
 */
public record SelectUnitsPayload(List<Integer> ids, boolean append) implements CustomPacketPayload {
    public static final Type<SelectUnitsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "select_units"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SelectUnitsPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(NpcCommandPayload.MAX_NPCS)), SelectUnitsPayload::ids,
            ByteBufCodecs.BOOL, SelectUnitsPayload::append,
            SelectUnitsPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void send(ServerPlayer player, List<Integer> ids) {
        send(player, ids, false);
    }

    public static void send(ServerPlayer player, List<Integer> ids, boolean append) {
        if (!ids.isEmpty()) {
            PacketDistributor.sendToPlayer(player, new SelectUnitsPayload(ids, append));
        }
    }

    public static void handle(SelectUnitsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.control.ControlSelection
                .selectArriving(payload.ids(), payload.append()));
    }
}
