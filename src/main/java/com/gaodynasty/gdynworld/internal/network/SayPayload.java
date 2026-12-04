package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 服务端 → 附近的玩家：让一个 NPC 说一句话（头顶气泡，客户端设置开了的也进聊天栏）。只是通用的文本展示：
 * 说什么由脚本定（本地化的 {@link Component}），内核不自动触发、不调用任何模型。
 */
public record SayPayload(int npcId, Component text) implements CustomPacketPayload {
    public static final Type<SayPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "say"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SayPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SayPayload::npcId,
            ComponentSerialization.TRUSTED_STREAM_CODEC, SayPayload::text,
            SayPayload::new);

    /** 客户端：收到的，客户端每刻取出来显示。 */
    public static final Queue<SayPayload> RECEIVED = new ConcurrentLinkedQueue<>();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(SayPayload payload, IPayloadContext context) {
        if (RECEIVED.size() < 64) {
            RECEIVED.add(payload);
        }
    }

    /** 服务端：让这个 NPC 说这句话。 */
    public static void send(GdynNpc npc, Component text) {
        PacketDistributor.sendToPlayersTrackingEntity(npc, new SayPayload(npc.getId(), text));
    }
}
