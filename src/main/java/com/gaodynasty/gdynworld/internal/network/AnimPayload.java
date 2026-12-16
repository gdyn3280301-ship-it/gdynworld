package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.NpcAnimation;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端 → 客户端：一个实体（NPC、玩家……）正在放的动作动画（整份列表，只在变化时发）。玩家开始看见它时补发一次。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public record AnimPayload(int npcId, List<NpcAnimation.Playing> playing) implements CustomPacketPayload {
    public static final Type<AnimPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "npc_anim"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AnimPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.npcId);
                buf.writeVarInt(p.playing.size());
                for (NpcAnimation.Playing a : p.playing) {
                    buf.writeResourceLocation(a.id());
                    buf.writeVarLong(a.start());
                    buf.writeVarInt(a.instance());
                    buf.writeLong(a.end());
                    buf.writeVarInt(a.version());
                }
            },
            buf -> {
                int id = buf.readVarInt();
                int n = Math.min(buf.readVarInt(), 32);
                List<NpcAnimation.Playing> list = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    list.add(new NpcAnimation.Playing(buf.readResourceLocation(), buf.readVarLong(), buf.readVarInt(), buf.readLong(), buf.readVarInt()));
                }
                return new AnimPayload(id, list);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** 服务端：发给正在看这个实体的玩家（玩家自己也发）。 */
    public static void send(net.minecraft.world.entity.LivingEntity e) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(e, new AnimPayload(e.getId(), NpcAnimation.of(e)));
    }

    /** 玩家开始看见一个 NPC：补发它正在放的动作。 */
    @SubscribeEvent
    static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof net.minecraft.world.entity.LivingEntity e && !NpcAnimation.of(e).isEmpty()
                && event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, new AnimPayload(e.getId(), NpcAnimation.of(e)));
        }
    }

    /** 客户端：记到实体上（模型每帧读）。 */
    public static void handle(AnimPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> com.gaodynasty.gdynworld.api.script.client.ClientAnimations.receive(payload.npcId(), payload.playing()));
    }
}
