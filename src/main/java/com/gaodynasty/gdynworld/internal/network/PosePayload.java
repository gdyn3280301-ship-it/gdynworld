package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

/**
 * 服务端 → 玩家本人：强制原版姿势（{@code Actions.pose}）。原版每刻在两端各自算玩家姿势，所以本人的客户端也要设；
 * 别人看到的姿势走原版实体数据同步。换维度时客户端的玩家对象是新建的，补发一次。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public record PosePayload(int pose) implements CustomPacketPayload {
    private static final Pose[] POSES = Pose.values();
    public static final Type<PosePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "forced_pose"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PosePayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> buf.writeVarInt(p.pose + 1), buf -> new PosePayload(buf.readVarInt() - 1));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void send(ServerPlayer player, @Nullable Pose pose) {
        if (player.connection != null) {
            PacketDistributor.sendToPlayer(player, new PosePayload(pose == null ? -1 : pose.ordinal()));
        }
    }

    @SubscribeEvent
    static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && p.getForcedPose() != null) {
            send(p, p.getForcedPose());
        }
    }

    public static void handle(PosePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            var player = Minecraft.getInstance().player;
            if (player != null) {
                player.setForcedPose(payload.pose >= 0 && payload.pose < POSES.length ? POSES[payload.pose] : null);
            }
        });
    }
}
