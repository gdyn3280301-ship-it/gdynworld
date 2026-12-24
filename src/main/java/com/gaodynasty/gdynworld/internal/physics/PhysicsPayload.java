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
public record PhysicsPayload(int entity, float x, float y, float z, boolean ground) implements CustomPacketPayload {
    public static final Type<PhysicsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "physics_delta"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PhysicsPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> { buf.writeVarInt(p.entity + 1); buf.writeFloat(p.x); buf.writeFloat(p.y); buf.writeFloat(p.z); buf.writeBoolean(p.ground); },
            buf -> new PhysicsPayload(buf.readVarInt() - 1, buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    static void send(ServerPlayer player, int entity, double x, double y, double z) {
        if (player.connection != null) {
            PacketDistributor.sendToPlayer(player, new PhysicsPayload(entity, (float) x, (float) y, (float) z, false));
        }
    }

    /**
     * 软东西推了它一下。{@code ground}：是托着它，这一刻算踩着地，跳得起来。
     * {@code now} 是服务端看到的竖直速度：玩家隔着网络，直接加会把几刻前的推力叠起来，所以托着时发「至少要有多快」。
     */
    public static void soft(net.minecraft.world.entity.Entity e, double x, double y, double z, boolean ground, double now) {
        if (e instanceof ServerPlayer p) {
            if (p.connection != null) PacketDistributor.sendToPlayer(p, new PhysicsPayload(-1, (float) x, (float) (ground ? now + y : y), (float) z, ground));
            return;
        }
        e.setDeltaMovement(e.getDeltaMovement().add(x, y, z));
        if (ground) e.setOnGround(true);
    }

    public static void handle(PhysicsPayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            if (p.entity < 0) {
                if (!player.isSpectator() && !player.getAbilities().flying) {
                    var v = player.getDeltaMovement();
                    player.setDeltaMovement(v.x + p.x, p.ground ? Math.max(v.y, p.y) : v.y + p.y, v.z + p.z);
                    if (p.ground) player.setOnGround(true);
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
