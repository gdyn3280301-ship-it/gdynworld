package com.gaodynasty.gdynworld.internal.slot.dimension;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Arenas;
import com.gaodynasty.gdynworld.api.script.Dimensions;
import com.mojang.logging.LogUtils;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 临时世界（竞技场）：所有临时世界共用一个维度类型空位（{@code gdynworld:arena}），世界 ID {@code gdynworld:arena/<编号>}。
 * 关掉时把记了来处的实体送回去，其余玩家送回出生点，再卸掉世界、删存档文件夹。不存档：关服时全部删掉，开服再清一遍残留。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ArenaLevels {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String TYPE_ID = GdynWorld.MOD_ID + ":arena";
    private static final String PATH = "arena/";

    private record Origin(ResourceKey<Level> dim, Vec3 pos, float yRot, float xRot) {}

    private static final class Live {
        final ServerLevel level;
        final Arenas.Spec spec;
        final Map<UUID, Origin> origins = new HashMap<>();
        int emptyTicks;

        Live(ServerLevel level, Arenas.Spec spec) {
            this.level = level;
            this.spec = spec;
        }
    }

    private static final Map<ResourceKey<Level>, Live> LIVE = new LinkedHashMap<>();
    private static final List<ResourceKey<Level>> CLOSING = new ArrayList<>();

    private ArenaLevels() {}

    @Nullable
    public static ServerLevel open(MinecraftServer server, Arenas.Spec spec) {
        int slot = DimensionSlots.assignType(server, TYPE_ID);
        if (slot < 0) {
            return null;
        }
        Holder<DimensionType> type = DimensionSlots.typeHolder(server, slot);
        if (type == null) {
            LOGGER.warn("Arena dimension type slot {} is not registered yet (restart needed)", slot);
            return null;
        }
        var biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
        Holder<Biome> biome = spec.biome() == null ? biomes.getHolderOrThrow(Biomes.THE_VOID)
                : biomes.getHolder(ResourceKey.create(Registries.BIOME, ResourceLocation.parse(spec.biome())))
                        .map(h -> (Holder<Biome>) h).orElseGet(() -> biomes.getHolderOrThrow(Biomes.THE_VOID));
        List<FlatLayerInfo> layers = new ArrayList<>();
        for (Arenas.Layer l : spec.layers()) {
            layers.add(new FlatLayerInfo(l.height(), l.block()));
        }
        var settings = new FlatLevelGeneratorSettings(Optional.empty(), biome, List.of())
                .withBiomeAndLayers(layers, Optional.empty(), biome);
        ResourceKey<Level> key;
        do {
            key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID,
                    PATH + UUID.randomUUID().toString().substring(0, 8)));
        } while (server.getLevel(key) != null);
        DimensionSlots.deleteTree(server.storageSource.getDimensionPath(key));
        ServerLevel level = DimensionSlots.createLevel(server, key, type, new FlatLevelSource(settings));
        LIVE.put(key, new Live(level, spec));
        if (spec.template() != null) {
            var template = server.getStructureManager().get(ResourceLocation.parse(spec.template())).orElse(null);
            if (template == null) {
                LOGGER.warn("Arena template {} not found", spec.template());
            } else {
                template.placeInWorld(level, spec.templateAt(), spec.templateAt(), new StructurePlaceSettings(),
                        level.getRandom(), 2);
            }
        }
        LOGGER.info("Opened arena {}", key.location());
        return level;
    }

    public static boolean isArena(Level level) {
        return LIVE.containsKey(level.dimension());
    }

    public static Collection<ServerLevel> all() {
        List<ServerLevel> out = new ArrayList<>(LIVE.size());
        for (Live l : LIVE.values()) {
            out.add(l.level);
        }
        return Collections.unmodifiableList(out);
    }

    @Nullable
    public static Entity enter(Entity e, ServerLevel arena, Vec3 pos) {
        Live live = LIVE.get(arena.dimension());
        if (live == null) {
            return null;
        }
        // 从一个竞技场进另一个时，来处沿用最初那个世界外的位置
        Origin from = null;
        for (Live other : LIVE.values()) {
            Origin o = other.origins.remove(e.getUUID());
            if (o != null && from == null) {
                from = o;
            }
        }
        if (from == null) {
            from = new Origin(e.level().dimension(), e.position(), e.getYRot(), e.getXRot());
        }
        live.origins.put(e.getUUID(), from);
        return Dimensions.teleport(e, arena.dimension(), pos);
    }

    /** 下一个服务器刻末尾关掉（不在世界推进当中卸）。 */
    public static void close(ServerLevel arena) {
        if (LIVE.containsKey(arena.dimension()) && !CLOSING.contains(arena.dimension())) {
            CLOSING.add(arena.dimension());
        }
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 == 0) {
            for (Live live : LIVE.values()) {
                int after = live.spec.closeWhenEmpty();
                if (after < 0) {
                    continue;
                }
                live.emptyTicks = live.level.players().isEmpty() ? live.emptyTicks + 20 : 0;
                if (live.emptyTicks >= after) {
                    close(live.level);
                }
            }
        }
        if (!CLOSING.isEmpty()) {
            List<ResourceKey<Level>> keys = new ArrayList<>(CLOSING);
            CLOSING.clear();
            for (ResourceKey<Level> key : keys) {
                shut(server, key);
            }
        }
    }

    private static void shut(MinecraftServer server, ResourceKey<Level> key) {
        Live live = LIVE.remove(key);
        if (live == null) {
            return;
        }
        if (live.spec.onClose() != null) {
            try {
                live.spec.onClose().accept(live.level);
            } catch (Throwable t) {
                LOGGER.warn("Arena close callback of {} failed", key.location(), t);
            }
        }
        // 记了来处的实体（玩家、NPC 都算）送回去
        for (var entry : live.origins.entrySet()) {
            Entity e = live.level.getEntity(entry.getKey());
            Origin o = entry.getValue();
            if (e != null && e.isAlive() && server.getLevel(o.dim()) != null && !isArenaKey(o.dim())) {
                e.setYRot(o.yRot());
                e.setXRot(o.xRot());
                Dimensions.teleport(e, o.dim(), o.pos());
            }
        }
        // 剩下的玩家回出生点
        for (ServerPlayer p : new ArrayList<>(live.level.players())) {
            ServerLevel overworld = server.overworld();
            Dimensions.teleport(p, overworld.dimension(), Vec3.atBottomCenterOf(overworld.getSharedSpawnPos()));
        }
        DimensionSlots.unloadLevel(server, live.level, true);
        LOGGER.info("Closed arena {}", key.location());
    }

    private static boolean isArenaKey(ResourceKey<Level> key) {
        return key.location().getNamespace().equals(GdynWorld.MOD_ID) && key.location().getPath().startsWith(PATH);
    }

    @SubscribeEvent
    static void onStopping(ServerStoppingEvent event) {
        for (ResourceKey<Level> key : new ArrayList<>(LIVE.keySet())) {
            shut(event.getServer(), key);
        }
        CLOSING.clear();
    }

    /** 开服时清掉上次没关干净（崩溃）留下的竞技场文件夹。 */
    @SubscribeEvent
    static void onStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        var probe = ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, PATH + "x"));
        DimensionSlots.deleteTree(server.storageSource.getDimensionPath(probe).getParent());
    }

}
