package com.gaodynasty.gdynworld.internal.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端 → 玩家本人：这一步物理合成出来的速度增量（格/刻）。玩家和他驾驶的载具由本人客户端算移动，
 * 加到速度上之后原版照常移动、碰撞，再把位置报回服务端。只在有增量的那一刻发。
 * {@code entity} 是 -1 表示玩家自己，否则是他驾驶的载具的实体 ID。
 */
public record PhysicsPayload(int entity, float x, float y, float z) implements CustomPacketPayload {
    public static final Type<PhysicsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "physics_delta"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PhysicsPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> { buf.writeVarInt(p.entity + 1); buf.writeFloat(p.x); buf.writeFloat(p.y); buf.writeFloat(p.z); },
            buf -> new PhysicsPayload(buf.readVarInt() - 1, buf.readFloat(), buf.readFloat(), buf.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    static void send(ServerPlayer player, int entity, double x, double y, double z) {
        if (player.connection != null) {
            PacketDistributor.sendToPlayer(player, new PhysicsPayload(entity, (float) x, (float) y, (float) z));
        }
    }

    public static void handle(PhysicsPayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            if (p.entity < 0) {
                if (!player.isSpectator() && !player.getAbilities().flying) {
                    player.setDeltaMovement(player.getDeltaMovement().add(p.x, p.y, p.z));
                }
                return;
            }
            var e = player.level().getEntity(p.entity);
            if (e != null && e.isControlledByLocalInstance()) {   // 换了人驾驶或已下车就不加
                e.setDeltaMovement(e.getDeltaMovement().add(p.x, p.y, p.z));
            }
        });
    }
}
