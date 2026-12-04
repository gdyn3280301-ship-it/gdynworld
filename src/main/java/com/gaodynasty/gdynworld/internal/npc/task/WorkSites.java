package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 一个维度的活跃工地 (挖掘和构建).网站是运行时间工作 (如NPC任务，不保存).完成或被遗弃的网站每一个tick被删除，列表被同步到维度中的玩家 (推翻) 所以他们的标志总是与实际网站匹配。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class WorkSites {
    /** 每个工地向客户端同步的最大方块数。更大的工地仍可正常运作，客户端只显示其边界框。 */
    private static final int MAX_SYNCED_BLOCKS = 4096;
    private static final Map<ServerLevel, WorkSites> BY_LEVEL = new WeakHashMap<>();

    private final ServerLevel level;
    private boolean dirty;
    /** 上次同步时的工地（工地增减时也要同步）。 */
    private java.util.Set<UUID> lastIds = java.util.Set.of();

    private WorkSites(ServerLevel level) {
        this.level = level;
    }

    public static WorkSites get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, WorkSites::new);
    }

    /** 工地就是共享任务：登记到任务管理器（同一套加入、退出、双向索引）。 */
    public <T extends Task & WorkSite> T add(T site) {
        TaskManager.get(level).add(site);
        dirty = true;
        return site;
    }

    @Nullable
    public WorkSite get(UUID id) {
        return TaskManager.get(level).byId(id) instanceof WorkSite s ? s : null;
    }

    /** 还在的工地。 */
    public java.util.List<WorkSite> all() {
        java.util.List<WorkSite> out = new ArrayList<>();
        for (Task t : TaskManager.get(level).query(Task.class, t -> t instanceof WorkSite)) {
            out.add((WorkSite) t);
        }
        return out;
    }

    void markDirty() {
        dirty = true;
    }

    /** 停止一个站点的每一个工人。然后站点消失。 */
    public void cancel(UUID id) {
        WorkSite site = get(id);
        if (site == null) {
            return;
        }
        ((Task) site).cancel();
        for (int workerId : new ArrayList<>(site.workerIds())) {
            Entity entity = level.getEntity(workerId);
            if (entity instanceof GdynNpc npc && npc.currentTask() != null && npc.currentTask().workSite() == site) {
                npc.setTask(null);
            }
        }
        dirty = true;
    }

    private void tick() {
        if (level.getGameTime() % 10 != 0) {
            return;
        }
        java.util.List<WorkSite> sites = all();
        if (level.getGameTime() % 40 == 0 && sites.stream().anyMatch(s -> s instanceof BuildOrder)) {
            dirty = true; // 建筑师背包的变更：清新材料列表
        }
        java.util.Set<UUID> ids = new java.util.HashSet<>();
        sites.forEach(s -> ids.add(s.id()));
        if (!ids.equals(lastIds)) {
            lastIds = ids;
            dirty = true;
        }
        if (dirty && level.getGameTime() % 10 == 0) {
            dirty = false;
            PacketDistributor.sendToPlayersInDimension(level, payload());
        }
    }

    private SyncPayload payload() {
        List<SyncPayload.Site> list = new ArrayList<>();
        for (WorkSite site : all()) {
            List<BlockPos> blocks = site.remaining();
            UUID building = site instanceof BuildOrder b ? b.building() : null;
            List<com.gaodynasty.gdynworld.internal.building.Materials.Entry> materials =
                    site instanceof BuildOrder b ? b.materials() : List.of();
            list.add(new SyncPayload.Site(site.id(), site.kind(),
                    blocks.size() > MAX_SYNCED_BLOCKS ? blocks.subList(0, MAX_SYNCED_BLOCKS) : blocks,
                    java.util.Optional.ofNullable(building), materials));
        }
        return new SyncPayload(list);
    }

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && !com.gaodynasty.gdynworld.internal.npc.NpcClock.paused()) {
            WorkSites sites = BY_LEVEL.get(level);
            if (sites != null) {
                sites.tick();
            }
        }
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, get(player.serverLevel()).payload());
        }
    }

    @SubscribeEvent
    static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, get(player.serverLevel()).payload());
        }
    }

    /** 服务器 → 客户端：玩家维度的所有 工地及其剩余方块。 */
    public record SyncPayload(List<Site> sites) implements CustomPacketPayload {
        /** {@code building}:建筑物建造地点。{@code materials}:需要与工人承载的建筑物。 */
        public record Site(UUID id, WorkSite.Kind kind, List<BlockPos> blocks, java.util.Optional<UUID> building,
                           List<com.gaodynasty.gdynworld.internal.building.Materials.Entry> materials) {
            static final StreamCodec<RegistryFriendlyByteBuf, Site> CODEC = StreamCodec.of(
                    (buf, s) -> {
                        buf.writeUUID(s.id);
                        buf.writeEnum(s.kind);
                        buf.writeVarInt(s.blocks.size());
                        s.blocks.forEach(p -> buf.writeLong(p.asLong()));
                        buf.writeOptional(s.building, (b, u) -> b.writeUUID(u));
                        com.gaodynasty.gdynworld.internal.building.Materials.Entry.STREAM_CODEC
                                .apply(ByteBufCodecs.list()).encode(buf, s.materials);
                    },
                    buf -> {
                        UUID id = buf.readUUID();
                        WorkSite.Kind kind = buf.readEnum(WorkSite.Kind.class);
                        int n = Math.min(buf.readVarInt(), MAX_SYNCED_BLOCKS);
                        List<BlockPos> blocks = new ArrayList<>(n);
                        for (int i = 0; i < n; i++) {
                            blocks.add(BlockPos.of(buf.readLong()));
                        }
                        java.util.Optional<UUID> building = buf.readOptional(b -> b.readUUID());
                        var materials = com.gaodynasty.gdynworld.internal.building.Materials.Entry.STREAM_CODEC
                                .apply(ByteBufCodecs.list()).decode(buf);
                        return new Site(id, kind, blocks, building, materials);
                    });
        }

        public static final Type<SyncPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "work_sites"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SyncPayload> STREAM_CODEC =
                Site.CODEC.apply(ByteBufCodecs.list()).map(SyncPayload::new, SyncPayload::sites);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 客户端处理器：仅限纯数据(参见{@link ClientWorkSites})。 */
    public static void onSync(SyncPayload payload, IPayloadContext context) {
        ClientWorkSites.set(payload.sites());
    }
}
