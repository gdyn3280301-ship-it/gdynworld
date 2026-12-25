package com.gaodynasty.gdynworld.internal.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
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
public record RulesPayload(int on) implements CustomPacketPayload {
    public static final Type<RulesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "physics_rules"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RulesPayload> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, RulesPayload::on, RulesPayload::new);
    /** 客户端收到的。 */
    public static int client;
    private static int told = -1;

    private static int now() {
        int m = 0;
        for (PhysicsRule r : PhysicsRule.values()) if (r.on()) m |= 1 << r.ordinal();
        return m;
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post event) {
        int m = now();
        if (m == told) return;
        told = m;
        PacketDistributor.sendToAllPlayers(new RulesPayload(m));
    }

    @SubscribeEvent
    static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) PacketDistributor.sendToPlayer(p, new RulesPayload(now()));
    }

    public static void handle(RulesPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> client = p.on);
    }

    @Override public Type<RulesPayload> type() {
        return TYPE;
    }
}
