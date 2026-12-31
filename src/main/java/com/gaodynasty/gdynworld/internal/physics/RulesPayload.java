package com.gaodynasty.gdynworld.internal.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import net.minecraft.network.RegistryFriendlyByteBuf;
import com.gaodynasty.gdynworld.api.physics.LivingMotion;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 服务端开了哪些 {@link PhysicsRule}，客户端自己先算的那些要用。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public record RulesPayload(int on, LivingMotion.Factors factors) implements CustomPacketPayload {
    public static final Type<RulesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "physics_rules"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RulesPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.on);
                buf.writeDouble(p.factors.gravity());
                buf.writeDouble(p.factors.grip());
                buf.writeDouble(p.factors.airControl());
                buf.writeDouble(p.factors.wetGrip());
                buf.writeDouble(p.factors.inertia());
                buf.writeDouble(p.factors.airTurn());
                buf.writeBoolean(p.factors.materials());
            },
            buf -> new RulesPayload(buf.readVarInt(), new LivingMotion.Factors(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readBoolean())));
    /** 客户端收到的。 */
    public static int client;
    public static volatile LivingMotion.Factors travel = LivingMotion.Factors.DEFAULT;
    private static LivingMotion.Factors lastTravel;
    private static int told = -1;

    private static int now() {
        int m = 0;
        for (PhysicsRule r : PhysicsRule.values()) if (r.on()) m |= 1 << r.ordinal();
        return m;
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post event) {
        int m = now();
        var next = LivingMotion.server();
        if (m == told && next == lastTravel) return;
        lastTravel = next;
        told = m;
        PacketDistributor.sendToAllPlayers(new RulesPayload(m, next));
    }

    @SubscribeEvent
    static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) PacketDistributor.sendToPlayer(p, new RulesPayload(now(), LivingMotion.server()));
    }

    public static void handle(RulesPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            client = p.on;
            travel = p.factors;
        });
    }

    @EventBusSubscriber(modid = GdynWorld.MOD_ID, value = net.neoforged.api.distmarker.Dist.CLIENT)
    public static final class ClientReset {
        @SubscribeEvent
        static void leave(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
            travel = LivingMotion.Factors.DEFAULT;
            client = 0;
            com.gaodynasty.gdynworld.internal.physics.backend.WalkPayload.travel = java.util.Map.of();
        }
    }

    @Override public Type<RulesPayload> type() {
        return TYPE;
    }
}
