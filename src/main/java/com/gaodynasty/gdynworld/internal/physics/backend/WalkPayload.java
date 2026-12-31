package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.LivingMotion;
import com.gaodynasty.gdynworld.api.physics.LivingMotion.Surface;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.IdentityHashMap;
import java.util.Map;

/** 脚本改过滑度的方块，走在上面多滑。玩家怎么走是客户端算的，所以要告诉它。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public record WalkPayload(Map<Block, Float> slick, Map<Block, Surface> materials) implements CustomPacketPayload {
    public static final Type<WalkPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "walk_slick"));
    private static final StreamCodec<RegistryFriendlyByteBuf, Surface> SURFACE = StreamCodec.of(
            (buf, s) -> { buf.writeFloat(s.grip()); buf.writeFloat(s.rain()); buf.writeFloat(s.speed()); },
            buf -> new Surface(buf.readFloat(), buf.readFloat(), buf.readFloat()));
    public static final StreamCodec<RegistryFriendlyByteBuf, WalkPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.<RegistryFriendlyByteBuf, Block, Float, Map<Block, Float>>map(
            IdentityHashMap::new, ByteBufCodecs.registry(Registries.BLOCK), ByteBufCodecs.FLOAT), WalkPayload::slick,
            ByteBufCodecs.<RegistryFriendlyByteBuf, Block, Surface, Map<Block, Surface>>map(
                    IdentityHashMap::new, ByteBufCodecs.registry(Registries.BLOCK), SURFACE), WalkPayload::materials,
            WalkPayload::new);
    public static volatile Map<Block, Surface> travel = Map.of();
    private static Map<Block, Surface> lastMaterials;
    private static Map<Block, Float> told;

    @SubscribeEvent
    static void tick(ServerTickEvent.Post event) {
        var now = Surfaces.walked();
        var materials = LivingMotion.serverSurfaces();
        if (now == told && materials == lastMaterials) return;
        lastMaterials = materials;
        told = now;
        PacketDistributor.sendToAllPlayers(new WalkPayload(now, materials));
    }

    @SubscribeEvent
    static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) PacketDistributor.sendToPlayer(p, new WalkPayload(Surfaces.walked(), LivingMotion.serverSurfaces()));
    }

    public static void handle(WalkPayload p, IPayloadContext ctx) {
        // 单人和服务端是同一份，不用换
        ctx.enqueueWork(() -> travel = java.util.Collections.unmodifiableMap(p.materials));
        if (net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer() == null) Surfaces.walked(p.slick);
    }

    @Override public Type<WalkPayload> type() {
        return TYPE;
    }
}
