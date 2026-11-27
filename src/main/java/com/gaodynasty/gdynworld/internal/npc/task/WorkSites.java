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
 * The active work sites (dig and build) of one dimension. Sites are runtime work (like NPC tasks,
 * not saved). Finished or abandoned sites are removed every tick, and the list is synced to the
 * players in the dimension (throttled) so their marks always match the real sites.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class WorkSites {
    /** Largest number of blocks synced per site (bigger sites still work; the client shows their box). */
    private static final int MAX_SYNCED_BLOCKS = 4096;
    private static final Map<ServerLevel, WorkSites> BY_LEVEL = new WeakHashMap<>();

    private final ServerLevel level;
    private final Map<UUID, WorkSite> sites = new LinkedHashMap<>();
    private boolean dirty;

    private WorkSites(ServerLevel level) {
        this.level = level;
    }

    public static WorkSites get(ServerLevel level) {
        return BY_LEVEL.computeIfAbsent(level, WorkSites::new);
    }

    public void add(WorkSite site) {
        sites.put(site.id(), site);
        dirty = true;
    }

    @Nullable
    public WorkSite get(UUID id) {
        return sites.get(id);
    }

    public java.util.Collection<WorkSite> all() {
        return sites.values();
    }

    void markDirty() {
        dirty = true;
    }

    /** Stops every worker of a site; the site then disappears. */
    public void cancel(UUID id) {
        WorkSite site = sites.get(id);
        if (site == null) {
            return;
        }
        for (int workerId : new ArrayList<>(site.workerIds())) {
            Entity entity = level.getEntity(workerId);
            if (entity instanceof GdynNpc npc && npc.currentTask() != null && npc.currentTask().workSite() == site) {
                npc.setTask(null);
            }
        }
        sites.remove(id);
        dirty = true;
    }

    private void tick() {
        if (level.getGameTime() % 40 == 0 && sites.values().stream().anyMatch(s -> s instanceof BuildOrder)) {
            dirty = true; // builders' backpacks change: refresh material lists
        }
        if (sites.values().removeIf(WorkSite::isFinished)) {
            dirty = true;
        }
        if (dirty && level.getGameTime() % 10 == 0) {
            dirty = false;
            PacketDistributor.sendToPlayersInDimension(level, payload());
        }
    }

    private SyncPayload payload() {
        List<SyncPayload.Site> list = new ArrayList<>();
        for (WorkSite site : sites.values()) {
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
        if (event.getLevel() instanceof ServerLevel level) {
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

    /** Server → client: all work sites of the player's dimension with their remaining blocks. */
    public record SyncPayload(List<Site> sites) implements CustomPacketPayload {
        /** {@code building}: the building a build site constructs; {@code materials}: needed vs. carried by its workers. */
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

    /** Client handler: plain data only (see {@link ClientWorkSites}). */
    public static void onSync(SyncPayload payload, IPayloadContext context) {
        ClientWorkSites.set(payload.sites());
    }
}
