package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.api.script.PerLevel;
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

/**
 * 一个维度的活跃工地（挖掘和施工；运行时的，不存档）。列表<b>按通知</b>同步给这个维度的玩家：工地新建、结束、进度、
 * 有人加入退出、施工队背包变了（材料清单）时标脏，最多每 10 刻发一次。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class WorkSites {
    /** 每个工地向客户端同步的最大方块数。更大的工地仍可正常运作，客户端只显示其边界框。 */
    private static final int MAX_SYNCED_BLOCKS = 4096;
    private static final Map<ServerLevel, WorkSites> BY_LEVEL = PerLevel.map();

    private final ServerLevel level;
    private boolean dirty;
    private final Map<UUID, List<WorkSite>> byBuilding = new java.util.HashMap<>();

    // Groups owns registration, including orders added without WorkSites.add().
    public void index(WorkSite site, boolean add) {
        UUID id = site instanceof BuildOrder b ? b.building() : site instanceof DigOrder d ? d.building() : null;
        if (id == null) return;
        if (add) {
            byBuilding.computeIfAbsent(id, ignored -> new ArrayList<>(1)).add(site);
        } else {
            var bucket = byBuilding.get(id);
            if (bucket != null && bucket.remove(site) && bucket.isEmpty()) byBuilding.remove(id);
        }
    }

    public boolean hasActive(UUID id, Class<? extends WorkSite> type) {
        var bucket = byBuilding.get(id);
        if (bucket == null) return false;
        for (int i = 0; i < bucket.size(); i++) {
            WorkSite site = bucket.get(i);
            if (type.isInstance(site) && !((com.gaodynasty.gdynworld.internal.exec.Group) site).ended()
                    && !site.isFinished()) return true;
        }
        return false;
    }

    private WorkSites(ServerLevel level) {
        this.level = level;
    }

    public static WorkSites get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, WorkSites::new);
    }

    /** 工地就是共享任务：登记到任务管理器（同一套加入、退出、双向索引）。 */
    public <T extends com.gaodynasty.gdynworld.internal.exec.Group & WorkSite> T add(T site) {
        com.gaodynasty.gdynworld.internal.exec.Groups.get(level).add(site);
        dirty = true;
        return site;
    }

    @Nullable
    public WorkSite get(UUID id) {
        return com.gaodynasty.gdynworld.internal.exec.Groups.get(level).byId(id) instanceof WorkSite s ? s : null;
    }

    /** 还在的工地。 */
    public java.util.List<WorkSite> all() {
        java.util.List<WorkSite> out = new ArrayList<>();
        for (com.gaodynasty.gdynworld.internal.exec.Group t : com.gaodynasty.gdynworld.internal.exec.Groups.get(level).query(com.gaodynasty.gdynworld.internal.exec.Group.class, t -> t instanceof WorkSite)) {
            out.add((WorkSite) t);
        }
        return out;
    }

    /** 工地有变化（新建、结束、进度、成员、施工队背包）：下次同步时发。 */
    public void markDirty() {
        dirty = true;
    }

    /** 取消工地（显式命令）：分组结束，加入它的分支跟着结束。 */
    public void cancel(UUID id) {
        WorkSite site = get(id);
        if (site == null) {
            return;
        }
        ((com.gaodynasty.gdynworld.internal.exec.Group) site).cancel();   // 分组结束：各人执行器里属于它的分支下一刻以 ABORTED 结束
        dirty = true;
    }

    private void tick() {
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
