package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 位置告警（建筑受损、被袭扰、脚本事件……）：发给这一方和盟友、在同一维度的玩家。客户端在视野边缘画箭头指过去，
 * 同一个地方短时间里重复的合并成一条（次数 +1）。怎么画由客户端脚本定（内置 core:BasicCommands 画箭头和文字）。
 * <pre>{@code
 * Alerts.send(level, building.ownerKey(factions), center, Component.translatable("alert.mymod.under_attack"), 0xFFFF453A);
 * }</pre>
 */
public final class Alerts {
    private Alerts() {}

    /** 发给 {@code side}（归属键）这一方和盟友。 */
    public static void send(ServerLevel level, String side, Vec3 pos, Component text, int color) {
        Factions f = Factions.get(level.getServer());
        Payload p = new Payload(pos, text, color);
        for (ServerPlayer player : level.players()) {
            var rel = f.relation(f.ownerKey(player.getUUID()), side);
            if (rel == Relation.SELF || rel == Relation.ALLY) {
                PacketDistributor.sendToPlayer(player, p);
            }
        }
    }

    /** 服务端 → 客户端。 */
    public record Payload(Vec3 pos, Component text, int color) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "alert"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeDouble(p.pos.x);
                    buf.writeDouble(p.pos.y);
                    buf.writeDouble(p.pos.z);
                    ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, p.text);
                    buf.writeInt(p.color);
                },
                buf -> new Payload(new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                        ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf), buf.readInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Payload p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientView.pushAlert(p.pos(), p.text(), p.color()));
        }
    }
}
