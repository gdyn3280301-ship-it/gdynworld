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

    /**
     * 维度里的建筑。{@code full}：整份替换（进服、换维度、归属等整体变化）；否则 {@code buildings} 是变了的（有就换、没有就加），
     * {@code removed} 是没了的。
     */
    public record BuildingsPayload(boolean full, List<ClientBuildings.View> buildings, List<java.util.UUID> removed) implements CustomPacketPayload {
        public static final Type<BuildingsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "buildings"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BuildingsPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, BuildingsPayload::full,
                ClientBuildings.View.STREAM_CODEC.apply(ByteBufCodecs.list()), BuildingsPayload::buildings,
                net.minecraft.core.UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list()), BuildingsPayload::removed,
                BuildingsPayload::new);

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
        if (payload.full()) {
            ClientBuildings.setBuildings(payload.buildings());
            return;
        }
        java.util.Map<java.util.UUID, ClientBuildings.View> changed = new java.util.HashMap<>();
        for (ClientBuildings.View v : payload.buildings()) {
            changed.put(v.id(), v);
        }
        java.util.Set<java.util.UUID> removed = new java.util.HashSet<>(payload.removed());
        List<ClientBuildings.View> now = ClientBuildings.buildings();
        List<ClientBuildings.View> out = new ArrayList<>(now.size() + changed.size());
        for (ClientBuildings.View v : now) {   // 原来的顺序不变：变了的原地换，没了的去掉
            if (removed.contains(v.id())) {
                continue;
            }
            ClientBuildings.View fresh = changed.remove(v.id());
            out.add(fresh != null ? fresh : v);
        }
        for (ClientBuildings.View v : payload.buildings()) {   // 新的接在后面
            if (changed.containsKey(v.id())) {
                out.add(v);
            }
        }
        ClientBuildings.setBuildings(out);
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

    /** 整维度重发给维度里的玩家（归属、阵营这类可能影响所有建筑的变化用）。 */
    public static void sendBuildings(ServerLevel level) {
        if (level.players().isEmpty()) {
            return;
        }
        PacketDistributor.sendToPlayersInDimension(level, buildingsPayload(level));
    }

    /** 只发变了的和没了的建筑（{@link BuildingManager} 攒一轮发一次）。 */
    static void sendChanges(ServerLevel level, List<BuildingInstance> changed, List<java.util.UUID> removed) {
        if (level.players().isEmpty()) {
            for (BuildingInstance b : changed) {
                b.sentInteractions = Interactions.available(level, b);   // 下一次全量时按最新的发
            }
            return;
        }
        List<ClientBuildings.View> views = new ArrayList<>(changed.size());
        for (BuildingInstance b : changed) {
            views.add(view(level, b));
        }
        PacketDistributor.sendToPlayersInDimension(level, new BuildingsPayload(false, views, removed));
    }

    private static BuildingsPayload buildingsPayload(ServerLevel level) {
        List<ClientBuildings.View> views = new ArrayList<>();
        for (BuildingInstance b : BuildingManager.get(level).all()) {
            views.add(view(level, b));
        }
        return new BuildingsPayload(true, views, List.of());
    }

    private static ClientBuildings.View view(ServerLevel level, BuildingInstance b) {
        b.sentInteractions = Interactions.available(level, b);
        return new ClientBuildings.View(b.id(), b.typeId(), b.bounds(), b.completeness(), b.activated(),
                b.origin(), b.rotation().ordinal(), b.residents().size(), b.demolishing(), b.sentInteractions,
                b.residents().stream().map(r -> ResidentInfo.of(level, r)).toList(),
                java.util.Objects.requireNonNullElse(b.ownerKey(com.gaodynasty.gdynworld.internal.faction.Factions.get(level.getServer())), ""));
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
