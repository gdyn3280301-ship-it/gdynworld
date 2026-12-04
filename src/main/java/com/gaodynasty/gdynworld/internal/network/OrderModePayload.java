package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.NpcCommands;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 客户端 → 服务端：接下来的命令怎么入队（替换 / 队尾 / 队首）、带什么一次性修饰、哪一批。客户端在每个命令前都发一次，
 * 同一条连接上的包按顺序处理，所以紧跟着的那个命令一定用的是它。这样每种命令包都不用各自加一个字段。
 */
public record OrderModePayload(byte enqueue, java.util.List<String> modifiers, long batch) implements CustomPacketPayload {
    public static final Type<OrderModePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "order_mode"));
    public static final StreamCodec<ByteBuf, OrderModePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BYTE, OrderModePayload::enqueue,
            ByteBufCodecs.stringUtf8(64).apply(ByteBufCodecs.list(16)), OrderModePayload::modifiers,
            ByteBufCodecs.VAR_LONG, OrderModePayload::batch,
            OrderModePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(OrderModePayload payload, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) {
            var e = com.gaodynasty.gdynworld.api.script.Command.Enqueue.values()[Math.floorMod(payload.enqueue(), 3)];
            NpcCommands.setCommand(player, com.gaodynasty.gdynworld.api.script.Command.player(player.getUUID(), e,
                    java.util.Set.copyOf(payload.modifiers()), payload.batch()));
        }
    }
}
