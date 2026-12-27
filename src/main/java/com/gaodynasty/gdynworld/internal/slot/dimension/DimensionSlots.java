package com.gaodynasty.gdynworld.internal.slot.dimension;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ScriptDimension;
import com.gaodynasty.gdynworld.internal.slot.MemoryPack;
import com.gaodynasty.gdynworld.internal.slot.SlotAssignments;
import com.gaodynasty.gdynworld.internal.slot.SlotPool;
import com.mojang.logging.LogUtils;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 脚本维度（壳子）：维度类型走空位池（内存数据包注册 {@code gdynworld:dimension_slot_N}），世界在重载脚本时运行中建，
 * 放进服务器的世界表，原版照常推进、存档（{@code 世界/dimensions/<ns>/<路径>/}）、关服保存。
 * 临时世界（竞技场）见 {@link ArenaLevels}，共用这里的建世界、卸世界。
 * 待做：按句柄改维度类型参数（写进数据包，下次启动生效）、生成器构建器、客户端外观。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class DimensionSlots {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final SlotPool<DimensionType> TYPES = SlotPool.data("dimension_type", "dimension_slot_", 8);

    private static Map<ResourceLocation, byte[]> pack;
    private static final Map<String, ScriptDimension> HANDLES = new LinkedHashMap<>();
    private static Map<String, ScriptDimension> collecting;
    private static final java.util.Set<ServerLevel> CREATED=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private static final java.util.Set<ServerLevel> PENDING=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    public static boolean requestUnload(ScriptDimension d) {
        ServerLevel level=level(d);
        if(level==null || !level.getServer().isSameThread() || HANDLES.get(d.id())!=d
                || !CREATED.contains(level) || !level.players().isEmpty()) return false;
        return PENDING.add(level);
    }

    @SubscribeEvent static void drain(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        for (var level : java.util.List.copyOf(PENDING)) {
            PENDING.remove(level);
            if (!CREATED.contains(level) || !level.players().isEmpty()
                    || event.getServer().getLevel(level.dimension())!=level) continue;
            try {
                level.save(null,true,false);
                unloadLevel(event.getServer(),level,false);
                CREATED.remove(level);
            } catch (RuntimeException e) {
                LOGGER.error("Could not save/unload script level {}",level.dimension().location(),e);
            }
        }
    }

    @SubscribeEvent static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        CREATED.clear(); PENDING.clear(); HANDLES.clear(); BORDERS.clear();
    }

    private static final Map<ResourceKey<Level>, BorderChangeListener> BORDERS = new java.util.HashMap<>();

    private DimensionSlots() {}

    @SubscribeEvent
    static void onPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() == PackType.SERVER_DATA) {
            event.addRepositorySource(add -> add.accept(MemoryPack.pack("gdynworld_dimension_slots", "Lord Era dimension slots",
                    PackType.SERVER_DATA, DimensionSlots::content)));
        }
    }

    private static synchronized Map<ResourceLocation, byte[]> content() {
        if (pack == null) {
            Map<ResourceLocation, byte[]> m = new LinkedHashMap<>();
            for (int i = 0; i < TYPES.size(); i++) {
                // 先全是主世界那套参数；之后按存档里绑定的句柄写
                m.put(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "dimension_type/" + TYPES.prefix + i + ".json"), """
                        {"ultrawarm":false,"natural":true,"coordinate_scale":1.0,"has_skylight":true,"has_ceiling":false,
                         "ambient_light":0.0,"monster_spawn_light_level":{"type":"minecraft:uniform","min_inclusive":0,"max_inclusive":7},
                         "monster_spawn_block_light_limit":0,"piglin_safe":false,"bed_works":true,"respawn_anchor_works":false,
                         "has_raids":true,"logical_height":384,"min_y":-64,"height":384,
                         "infiniburn":"#minecraft:infiniburn_overworld","effects":"minecraft:overworld"}"""
                        .getBytes(StandardCharsets.UTF_8));
            }
            pack = m;
        }
        return pack;
    }

    // ---- 收集脚本句柄（和 DataSlots 同一时机） ----

    public static void beginCollect() {
        collecting = new LinkedHashMap<>();
    }

    public static void collect(Class<?> cls) {
        if (collecting == null) {
            return;
        }
        try {
            for (Field f : cls.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && ScriptDimension.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    if (f.get(null) instanceof ScriptDimension d && collecting.putIfAbsent(d.id(), d) != null) {
                        LOGGER.warn("Script dimension {} is defined twice; the first one is used", d.id());
                    }
                }
            }
            for (Class<?> inner : cls.getDeclaredClasses()) {
                collect(inner);
            }
        } catch (Throwable t) {
            LOGGER.warn("Could not read script dimensions of {}", cls.getName(), t);
        }
    }

    public static void finishCollect(MinecraftServer server) {
        if (collecting == null) {
            return;
        }
        HANDLES.clear();
        HANDLES.putAll(collecting);
        collecting = null;
        for (ScriptDimension d : HANDLES.values()) {
            int slot = d.typeKey()==null ? assignType(server, d.id()) : 0;
            if (slot < 0) {
                continue;
            }
            if (server.getLevel(d.key()) == null) {
                create(server, d, slot);
            }
        }
        // 句柄删掉的维度先留着（已加载的世界不在运行中卸），下次启动不再建
    }

    @Nullable
    public static ServerLevel level(ScriptDimension d) {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getLevel(d.key());
    }

    private static void create(MinecraftServer server, ScriptDimension d, int slot) {
        ServerLevel like = server.getLevel(d.terrainLike());
        if (like == null) {
            like = server.overworld();
        }
        Holder<DimensionType> type = d.typeKey()==null ? typeHolder(server, slot) :
                server.registryAccess().registryOrThrow(Registries.DIMENSION_TYPE).getHolder(d.typeKey()).orElse(null);
        if (type == null) {
            LOGGER.warn("Dimension type slot {} is not registered (restart needed); {} not created", slot, d.id());
            return;
        }
        try {
            var gen=d.makeGenerator(server,like);
            var settings=type.value();
            // FlatLevelSource reports 0..384 but anchors its layers at the target chunk minimum.
            if (!(gen instanceof net.minecraft.world.level.levelgen.FlatLevelSource)
                    && (gen.getMinY()<settings.minY() || (long)gen.getMinY()+gen.getGenDepth()>(long)settings.minY()+settings.height()))
                throw new IllegalArgumentException("Generator build range exceeds dimension type");
            CREATED.add(createLevel(server,d.key(),type,gen));
        } catch (RuntimeException ex) {
            LOGGER.error("Could not create script dimension {}",d.id(),ex);
            return;
        }
        LOGGER.info("Created script dimension {} with type {}",d.id(),type.unwrapKey());
    }

    /** 按 ID 占一个维度类型空位；占不到红字提示 OP，返回 -1。 */
    static int assignType(MinecraftServer server, String id) {
        int slot = SlotAssignments.get(server).assign(TYPES, id);
        if (slot < 0) {
            int next = TYPES.nextSize();
            LOGGER.error("Slots {} are all used ({}): {} was not added; {} slots on next start", TYPES.key, TYPES.size(), id, next);
            Component msg = Component.translatable("message.gdynworld.content_slots_full", TYPES.key, TYPES.size(), id, next)
                    .withStyle(net.minecraft.ChatFormatting.RED);
            for (var p : server.getPlayerList().getPlayers()) {
                if (p.hasPermissions(2)) {
                    p.sendSystemMessage(msg);
                }
            }
        }
        return slot;
    }

    @Nullable
    static Holder<DimensionType> typeHolder(MinecraftServer server, int slot) {
        ResourceKey<DimensionType> typeKey = ResourceKey.create(Registries.DIMENSION_TYPE,
                ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, TYPES.prefix + slot));
        return server.registryAccess().registryOrThrow(Registries.DIMENSION_TYPE).getHolder(typeKey).orElse(null);
    }

    /** 运行中建一个世界放进服务器的世界表（原版照常推进和存档）。 */
    @SuppressWarnings("deprecation")
    public static ServerLevel createLevel(MinecraftServer server, ResourceKey<Level> key, Holder<DimensionType> type, ChunkGenerator gen) {
        var worldData = server.getWorldData();
        ServerLevel overworld = server.overworld();
        ServerLevel level = new ServerLevel(server, server.executor, server.storageSource,
                new DerivedLevelData(worldData, worldData.overworldData()), key, new LevelStem(type, gen), NO_PROGRESS,
                worldData.isDebugWorld(), BiomeManager.obfuscateSeed(worldData.worldGenOptions().seed()), List.of(), false,
                overworld.getRandomSequences());
        var border = new BorderChangeListener.DelegateBorderChangeListener(level.getWorldBorder());
        overworld.getWorldBorder().addListener(border);
        BORDERS.put(key, border);
        server.forgeGetWorldMap().put(key, level);
        server.markWorldsDirty();
        NeoForge.EVENT_BUS.post(new LevelEvent.Load(level));
        return level;
    }

    /**
     * 卸掉运行中建的世界：调用前要把玩家送走（还在里面的其他实体跟着世界存盘）。不能在世界推进当中调，放在服务器刻末尾。
     * {@code delete} 时再删掉它的存档文件夹。
     */
    public static void unloadLevel(MinecraftServer server, ServerLevel level, boolean delete) {
        ResourceKey<Level> key = level.dimension();
        NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        server.forgeGetWorldMap().remove(key);
        server.markWorldsDirty();
        var border = BORDERS.remove(key);
        if (border != null) {
            server.overworld().getWorldBorder().removeListener(border);
        }
        level.noSave = delete;
        level.getChunkSource().removeTicketsOnClosing();
        try {
            level.close();
        } catch (Exception e) {
            LOGGER.error("Could not close dimension {}", key.location(), e);
        }
        com.gaodynasty.gdynworld.api.script.PerLevel.forget(level);
        if (delete) {
            deleteTree(server.storageSource.getDimensionPath(key));
        }
    }

    static void deleteTree(java.nio.file.Path dir) {
        if (!java.nio.file.Files.exists(dir)) {
            return;
        }
        try (var walk = java.nio.file.Files.walk(dir)) {
            for (var p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                java.nio.file.Files.deleteIfExists(p);
            }
        } catch (Exception e) {
            LOGGER.warn("Could not delete {}", dir, e);
        }
    }

    private static final ChunkProgressListener NO_PROGRESS = new ChunkProgressListener() {
        @Override
        public void updateSpawnPos(ChunkPos center) {}

        @Override
        public void onStatusChange(ChunkPos pos, @Nullable ChunkStatus status) {}

        @Override
        public void start() {}

        @Override
        public void stop() {}
    };
}
