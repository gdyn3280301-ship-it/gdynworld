package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/** 服务器 → 客户端同步建筑类型和玩家维度中的建筑物。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class BuildingSync {
    private BuildingSync() {}

    public record TypesPayload(List<BuildingType> types) implements CustomPacketPayload {
        public static final Type<TypesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "building_types"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TypesPayload> STREAM_CODEC =
                BuildingType.STREAM_CODEC.apply(ByteBufCodecs.list()).map(TypesPayload::new, TypesPayload::types);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record BuildingsPayload(List<ClientBuildings.View> buildings) implements CustomPacketPayload {
        public static final Type<BuildingsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "buildings"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BuildingsPayload> STREAM_CODEC =
                ClientBuildings.View.STREAM_CODEC.apply(ByteBufCodecs.list()).map(BuildingsPayload::new, BuildingsPayload::buildings);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 各类玩家的蓝图可以放置(对于幽灵方块和材料列表)。 */
    public record BlueprintsPayload(List<Entry> blueprints) implements CustomPacketPayload {
        public record Entry(ResourceLocation typeId, List<BlueprintCells.Cell> cells) {
            static final StreamCodec<RegistryFriendlyByteBuf, Entry> CODEC = StreamCodec.composite(
                    ResourceLocation.STREAM_CODEC, Entry::typeId,
                    BlueprintCells.Cell.STREAM_CODEC.apply(ByteBufCodecs.list(BlueprintCells.MAX_CELLS)), Entry::cells,
                    Entry::new);
        }

        public static final Type<BlueprintsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "blueprints"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BlueprintsPayload> STREAM_CODEC =
                Entry.CODEC.apply(ByteBufCodecs.list()).map(BlueprintsPayload::new, BlueprintsPayload::blueprints);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // ---- 客户端处理器 (仅仅简单数据) ----

    public static void onBlueprints(BlueprintsPayload payload, IPayloadContext context) {
        ClientBuildings.setBlueprints(payload.blueprints());
    }

    public static void onTypes(TypesPayload payload, IPayloadContext context) {
        ClientBuildings.setTypes(payload.types());
    }

    public static void onBuildings(BuildingsPayload payload, IPayloadContext context) {
        ClientBuildings.setBuildings(payload.buildings());
    }

    // ---- 服务器侧 ----

    public static void sendTypes(MinecraftServer server) {
        PacketDistributor.sendToAllPlayers(new TypesPayload(new ArrayList<>(BuildingTypes.get(server).all())));
        PacketDistributor.sendToAllPlayers(blueprintsPayload(server));
    }

    private static BlueprintsPayload blueprintsPayload(MinecraftServer server) {
        List<BlueprintsPayload.Entry> list = new ArrayList<>();
        for (BuildingType type : BuildingTypes.get(server).all()) {
            var template = Blueprints.get(server.overworld(), type.structure());
            if (template != null) {
                list.add(new BlueprintsPayload.Entry(type.id(), BlueprintCells.of(template)));
            }
        }
        return new BlueprintsPayload(list);
    }

    public static void sendBuildings(ServerLevel level) {
        PacketDistributor.sendToPlayersInDimension(level, buildingsPayload(level));
    }

    private static BuildingsPayload buildingsPayload(ServerLevel level) {
        List<ClientBuildings.View> views = new ArrayList<>();
        for (BuildingInstance b : BuildingManager.get(level).all()) {
            b.sentInteractions = Interactions.available(level, b);
            views.add(new ClientBuildings.View(b.id(), b.typeId(), b.bounds(), b.completeness(), b.activated(),
                    b.origin(), b.rotation().ordinal(), b.residents().size(), b.demolishing(), b.sentInteractions,
                    b.residents().stream().map(r -> ResidentInfo.of(level, r)).toList(),
                    java.util.Objects.requireNonNullElse(b.ownerKey(com.gaodynasty.gdynworld.internal.faction.Factions.get(level.getServer())), "")));
        }
        return new BuildingsPayload(views);
    }

    private static void sendAllTo(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new TypesPayload(new ArrayList<>(BuildingTypes.get(player.server).all())));
        PacketDistributor.sendToPlayer(player, blueprintsPayload(player.server));
        PacketDistributor.sendToPlayer(player, buildingsPayload(player.serverLevel()));
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sendAllTo(player);
        }
    }

    @SubscribeEvent
    static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, buildingsPayload(player.serverLevel()));
        }
    }

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            BuildingManager.get(level).tick(level);
        }
    }
}
