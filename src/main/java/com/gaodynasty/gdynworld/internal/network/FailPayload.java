package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端 → 客户端：某件事失败了，以及原因（语言键 + 参数）。客户端在控制界面光标旁弹红字，不在控制界面就显示在快捷栏上方。
 * {@code npcId} 是哪个 NPC 失败的（-1 表示不是某个 NPC，比如命令本身就不成立）。
 */
public record FailPayload(String key, List<String> args, int npcId) implements CustomPacketPayload {
    public static final Type<FailPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "fail"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FailPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(256), FailPayload::key,
            ByteBufCodecs.stringUtf8(256).apply(ByteBufCodecs.list(8)), FailPayload::args,
            ByteBufCodecs.VAR_INT, FailPayload::npcId,
            FailPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** 告诉一个玩家：他下的命令没成立。 */
    public static void toPlayer(ServerPlayer player, String key, Object... args) {
        List<String> list = new ArrayList<>();
        for (Object a : args) {
            list.add(String.valueOf(a));
        }
        PacketDistributor.sendToPlayer(player, new FailPayload(key, list.subList(0, Math.min(8, list.size())), -1));
    }

    /** 告诉 NPC 的主人（在线的话）；无主的告诉 32 格内最近的玩家。 */
    public static void toOwner(GdynNpc npc, String key, String... args) {
        if (npc.getServer() == null) {
            return;
        }
        ServerPlayer target = npc.owner() != null ? npc.getServer().getPlayerList().getPlayer(npc.owner()) : null;
        if (target == null && npc.owner() == null
                && npc.level().getNearestPlayer(npc, 32.0) instanceof ServerPlayer near) {
            target = near;
        }
        if (target != null) {
            List<String> list = List.of(args);
            PacketDistributor.sendToPlayer(target, new FailPayload(key, list.subList(0, Math.min(8, list.size())), npc.getId()));
        }
    }

    /** 把「语言键|参数|参数」拼成可显示的文字。 */
    public static Component text(String packed) {
        String[] parts = packed.split("\\|");
        Object[] args = new Object[parts.length - 1];
        System.arraycopy(parts, 1, args, 0, args.length);
        return Component.translatable(parts[0], args);
    }

    public static void handle(FailPayload payload, IPayloadContext context) {
        com.gaodynasty.gdynworld.internal.client.control.ControlToasts.fail(payload);
    }
}
