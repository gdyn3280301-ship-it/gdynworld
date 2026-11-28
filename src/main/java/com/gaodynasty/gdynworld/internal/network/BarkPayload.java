package com.gaodynasty.gdynworld.internal.network;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Server → nearby players: something happened to an NPC that it might comment on (hurt, a kill,
 * hunger). Whether and what it says is decided on each client (its own settings and LLM).
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public record BarkPayload(int npcId, String event) implements CustomPacketPayload {
    public static final Type<BarkPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "bark"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BarkPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, BarkPayload::npcId,
            ByteBufCodecs.stringUtf8(64), BarkPayload::event,
            BarkPayload::new);

    /** Client: received events, taken by the client bark system each tick (plain data here). */
    public static final Queue<BarkPayload> RECEIVED = new ConcurrentLinkedQueue<>();

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(BarkPayload payload, IPayloadContext context) {
        if (RECEIVED.size() < 64) {
            RECEIVED.add(payload);
        }
    }

    /** Server: tell players near the NPC. */
    public static void send(GdynNpc npc, String event) {
        PacketDistributor.sendToPlayersTrackingEntity(npc, new BarkPayload(npc.getId(), event));
    }

    @SubscribeEvent
    static void onDeath(LivingDeathEvent event) {
        if (event.getSource().getEntity() instanceof GdynNpc killer && !killer.level().isClientSide) {
            send(killer, "kill");
        }
    }
}
