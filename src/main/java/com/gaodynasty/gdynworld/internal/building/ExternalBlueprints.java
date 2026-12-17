package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.Commands;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 外置蓝图：服务端 {@code <游戏目录>/gdynworld/blueprints/} 下的 {@code 路径.nbt}（原版结构文件），ID 是 {@code local:路径}，
 * 所有存档通用。内置蓝图是模组资源和数据包里的 {@code data/<命名空间>/structure/}，照原版读。
 * <ul>
 *   <li>每个外置蓝图自动是一种建筑类型（ID 同蓝图）；旁边可以放 {@code 路径.json} 写名字和属性：
 *       {@code {"name": "泥土屋", "category": "constructible|admin|natural", "housing": 2, "storage": 0, "claim": 8, "purpose": "housing"}}。</li>
 *   <li>改了、加了、删了文件自动重读（操作系统的目录通知），用到它的建筑尽快复核完整度；读不出来的保留上一份。</li>
 *   <li>建筑法杖保存的蓝图写到可写包（{@code local:buildings/名字}），不再写进存档。</li>
 * </ul>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ExternalBlueprints {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 法杖保存用的命名空间（可写包）。 */
    public static final String NAMESPACE = com.gaodynasty.gdynworld.internal.pack.Packs.LOCAL;

    private record Loaded(long modified, long size) {}

    private static final Map<ResourceLocation, Loaded> LOADED = new HashMap<>();
    private static final com.gaodynasty.gdynworld.internal.pack.Packs.Watcher WATCH = com.gaodynasty.gdynworld.internal.pack.Packs.watcher();

    private ExternalBlueprints() {}

    /** 一个包的蓝图目录（可写包没有就建）。 */
    static Path root(String pack) {
        if (pack.equals(com.gaodynasty.gdynworld.internal.pack.Packs.LOCAL)) return com.gaodynasty.gdynworld.internal.pack.Packs.writable(com.gaodynasty.gdynworld.internal.pack.Packs.BLUEPRINTS);
        var p = com.gaodynasty.gdynworld.internal.pack.Packs.get(pack);
        return p != null ? p.dir(com.gaodynasty.gdynworld.internal.pack.Packs.BLUEPRINTS) : com.gaodynasty.gdynworld.internal.pack.Packs.globalRoot().resolve(pack).resolve(com.gaodynasty.gdynworld.internal.pack.Packs.BLUEPRINTS);
    }

    public static boolean external(ResourceLocation id) {
        return com.gaodynasty.gdynworld.internal.pack.Packs.externalNamespace(id.getNamespace());
    }

    public static Path file(ResourceLocation id) {
        return root(id.getNamespace()).resolve(id.getPath() + ".nbt");
    }

    /** 把一个模板写成外置蓝图文件（法杖保存）。 */
    public static void write(ResourceLocation id, StructureTemplate template) throws IOException {
        Path f = file(id);
        Files.createDirectories(f.getParent());
        Path part = f.resolveSibling(f.getFileName() + ".part");
        NbtIo.writeCompressed(template.save(new CompoundTag()), part);
        Files.move(part, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        LOADED.put(id, stamp(f));
        generation++;   // 正在后台扫的结果可能读的是旧文件：交回时作废并重扫
    }

    /** 写旁边的类型描述（法杖保存）。 */
    public static void writeMeta(ResourceLocation id, String name, BuildingCategory category) throws IOException {
        JsonObject o = new JsonObject();
        o.addProperty("name", name);
        o.addProperty("category", category.name().toLowerCase(Locale.ROOT));
        Path f = root(id.getNamespace()).resolve(id.getPath() + ".json");
        Files.createDirectories(f.getParent());
        Files.writeString(f, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(o), StandardCharsets.UTF_8);
    }

    /** 从文件重新读一个外置蓝图进原版模板管理器（{@link Blueprints#reload} 用）。读不出来返回 false。 */
    static boolean load(MinecraftServer server, ResourceLocation id) {
        Path f = file(id);
        if (!Files.isRegularFile(f)) {
            return false;
        }
        try {
            return apply(server, id, NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap()), stamp(f));
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Bad blueprint {}: {}", id, e.toString());
            return false;
        }
    }

    /** 主线程：把读好的结构 NBT 校验后放进原版模板管理器。 */
    private static boolean apply(MinecraftServer server, ResourceLocation id, CompoundTag tag, Loaded stamp) {
        try {
            StructureTemplate fresh = new StructureTemplate();
            fresh.load(server.registryAccess().lookupOrThrow(Registries.BLOCK), tag);
            Vec3i size = fresh.getSize();
            if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) {
                return false;
            }
            server.getStructureManager().getOrCreate(id).load(server.registryAccess().lookupOrThrow(Registries.BLOCK), tag);
            LOADED.put(id, stamp);
            return true;
        } catch (RuntimeException e) {
            LOGGER.error("Bad blueprint {}: {}", id, e.toString());
            return false;
        }
    }

    private static Loaded stamp(Path f) {
        try {
            return new Loaded(Files.getLastModifiedTime(f).toMillis(), Files.size(f));
        } catch (IOException e) {
            return new Loaded(0, 0);
        }
    }

    @SubscribeEvent
    static void onStarted(ServerStartedEvent event) {
        LOADED.clear();
        META_STAMPS.clear();
        scanning = false;
        again = false;
        generation++;
        scan(event.getServer());
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 != 11) {
            return;
        }
        if (WATCH.changed()) {
            scan(event.getServer());
        }
    }

    // ---- 扫描：遍历目录、读 NBT 和描述在后台，登记类型在主线程 ----

    /** 后台读到的一个蓝图。{@code tag} 为 null 表示文件没变、没读（或读坏了）。 */
    private record Found(ResourceLocation id, Path meta, Loaded stamp, long metaStamp, @org.jetbrains.annotations.Nullable CompoundTag tag,
                         @org.jetbrains.annotations.Nullable String metaJson, boolean bad) {}

    /** 一次扫描的结果。{@code failed}：目录读不了的包（它的类型不撤）。 */
    private record Scan(Map<ResourceLocation, Found> found, Set<String> failed) {}

    /** 正在后台扫；扫的时候又要扫就记下来，交回后再来一次（不重复下单）。 */
    private static boolean scanning, again;
    /** 换服务器、法杖写文件时加一：之前下的单交回时作废重扫。 */
    private static int generation;

    /**
     * 对一遍目录：新的、改了的读进来并登记类型，删掉的撤掉类型。只读变了的文件。
     * 遍历和读文件在后台线程，结果下一刻起交回主线程登记。
     */
    static void scan(MinecraftServer server) {
        if (scanning) {
            again = true;
            return;
        }
        scanning = true;
        again = false;
        int gen = generation;
        List<com.gaodynasty.gdynworld.internal.pack.Packs.Root> roots = List.copyOf(com.gaodynasty.gdynworld.internal.pack.Packs.roots(com.gaodynasty.gdynworld.internal.pack.Packs.BLUEPRINTS, false));
        Map<ResourceLocation, Loaded> known = Map.copyOf(LOADED);
        Map<ResourceLocation, Long> knownMeta = Map.copyOf(META_STAMPS);
        Set<ResourceLocation> typed = new HashSet<>();
        for (var t : BuildingTypes.get(server).all()) {
            if (external(t.id())) typed.add(t.id());
        }
        Workers.io(() -> read(roots, known, knownMeta, typed)).whenComplete((result, error) -> Workers.onServer(() -> {
            if (!server.isRunning()) {
                return;   // 服务器关了：作废（下次开服 onStarted 重置）
            }
            scanning = false;
            if (generation != gen) {
                scan(server);   // 期间写过文件：这份可能是旧的，重扫
                return;
            }
            if (result != null) {
                apply(server, result);
            }
            if (again) scan(server);
        }));
    }

    /** 后台：遍历各包的蓝图目录，读变了的（或还没登记类型的）NBT 和描述。不碰世界。 */
    private static Scan read(List<com.gaodynasty.gdynworld.internal.pack.Packs.Root> roots, Map<ResourceLocation, Loaded> known,
                             Map<ResourceLocation, Long> knownMeta, Set<ResourceLocation> typed) {
        Map<ResourceLocation, Found> found = new LinkedHashMap<>();
        Set<String> failed = new HashSet<>();
        for (var pack : roots) {
            Path root = pack.dir();
            if (!Files.isDirectory(root)) {
                continue;
            }
            try (var walk = Files.walk(root)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    if (!rel.endsWith(".nbt") || !Files.isRegularFile(p)) {
                        continue;
                    }
                    ResourceLocation id = ResourceLocation.tryBuild(pack.namespace(), rel.substring(0, rel.length() - 4).toLowerCase(Locale.ROOT));
                    if (id == null) {
                        LOGGER.warn("Blueprint file name not usable as an ID: {}", rel);
                        continue;
                    }
                    Path meta = root.resolve(id.getPath() + ".json");
                    Loaded stamp = stamp(p);
                    long metaStamp = 0;
                    try {
                        metaStamp = Files.isRegularFile(meta) ? Files.getLastModifiedTime(meta).toMillis() : 0;
                    } catch (IOException ignored) {
                    }
                    boolean fileChanged = !stamp.equals(known.get(id));
                    Long wasMeta = knownMeta.get(id);
                    boolean metaChanged = wasMeta == null || wasMeta != metaStamp;
                    CompoundTag tag = null;
                    boolean bad = false;
                    if (fileChanged || !typed.contains(id)) {
                        try {
                            tag = NbtIo.readCompressed(p, NbtAccounter.unlimitedHeap());
                        } catch (IOException | RuntimeException e) {
                            LOGGER.error("Bad blueprint {}: {}", id, e.toString());
                            bad = true;
                        }
                    }
                    String metaJson = null;
                    if ((tag != null || metaChanged) && metaStamp != 0) {
                        try {
                            metaJson = Files.readString(meta, StandardCharsets.UTF_8);
                        } catch (IOException e) {
                            LOGGER.error("Bad blueprint description {}: {}", meta, e.toString());
                        }
                    }
                    found.put(id, new Found(id, meta, stamp, metaStamp, tag, metaJson, bad));
                }
            } catch (IOException | java.io.UncheckedIOException e) {
                LOGGER.error("Could not read blueprints folder {}", root, e);
                failed.add(pack.namespace());
            }
        }
        return new Scan(found, failed);
    }

    /** 主线程：按后台读到的登记、更新、撤掉类型。 */
    private static void apply(MinecraftServer server, Scan scan) {
        BuildingTypes types = BuildingTypes.get(server);
        boolean changed = false;
        Set<ResourceLocation> reloaded = new HashSet<>();
        for (Found f : scan.found().values()) {
            ResourceLocation id = f.id();
            boolean fileChanged = !f.stamp().equals(LOADED.get(id));
            Long wasMeta = META_STAMPS.put(id, f.metaStamp());
            boolean metaChanged = wasMeta != null && wasMeta != f.metaStamp();
            if (!fileChanged && !metaChanged && types.contains(id)) {
                continue;
            }
            if (fileChanged || !types.contains(id) && server.getStructureManager().get(id).isEmpty()) {
                if (f.tag() == null || !apply(server, id, f.tag(), f.stamp())) {
                    continue;   // 读不出来、校验不过：保留上一份
                }
                reloaded.add(id);
            }
            registerType(server, types, id, f.meta(), f.metaStamp() != 0, f.metaJson());
            changed = true;
        }
        for (var t : types.all()) {
            if (external(t.id()) && !scan.found().containsKey(t.id()) && !scan.failed().contains(t.id().getNamespace())) {
                types.remove(t.id());
                server.getStructureManager().remove(t.structure());
                LOADED.remove(t.id());
                META_STAMPS.remove(t.id());
                changed = true;
            }
        }
        if (!reloaded.isEmpty()) {   // 用到这些蓝图的建筑尽快复核完整度（同 Blueprints.reload）
            for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
                BuildingManager manager = BuildingManager.get(level);
                for (BuildingInstance b : manager.all()) {
                    BuildingType type = types.get(b.typeId());
                    if (type != null && reloaded.contains(type.structure())) {
                        manager.recheckSoon(b.id());
                    }
                }
            }
        }
        if (changed) {
            BuildingSync.sendTypes(server);
        }
    }

    private static final Map<ResourceLocation, Long> META_STAMPS = new HashMap<>();

    private static void registerType(MinecraftServer server, BuildingTypes types, ResourceLocation id, Path meta, boolean hasMeta,
                                     @org.jetbrains.annotations.Nullable String metaJson) {
        StructureTemplate t = server.getStructureManager().get(id).orElse(null);
        if (t == null) {
            return;
        }
        BuildingType old = types.get(id);
        String name = id.getPath().substring(id.getPath().lastIndexOf('/') + 1);
        BuildingCategory category = BuildingCategory.CONSTRUCTIBLE;
        int housing = 0, storage = 0, claim = BuildingType.DEFAULT_CLAIM;
        String purpose = BuildingType.GENERAL;
        if (hasMeta && metaJson != null) {
            try {
                JsonObject o = JsonParser.parseString(metaJson).getAsJsonObject();
                name = o.has("name") ? o.get("name").getAsString() : name;
                category = o.has("category") ? BuildingCategory.valueOf(o.get("category").getAsString().toUpperCase(Locale.ROOT)) : category;
                housing = o.has("housing") ? o.get("housing").getAsInt() : housing;
                storage = o.has("storage") ? o.get("storage").getAsInt() : storage;
                claim = o.has("claim") ? o.get("claim").getAsInt() : claim;
                purpose = o.has("purpose") ? o.get("purpose").getAsString() : purpose;
            } catch (RuntimeException e) {
                LOGGER.error("Bad blueprint description {}: {}", meta, e.toString());
            }
        } else if (old != null) {
            name = old.name();
            category = old.category();
            if (hasMeta) {   // 描述没变、这次没读：其余属性沿用
                housing = old.housing();
                storage = old.storage();
                claim = old.claimRadius();
                purpose = old.purpose();
            }
        }
        types.put(new BuildingType(id, name, id, category, t.getSize(), housing, storage, claim, purpose));
    }

    @SubscribeEvent
    static void onCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("blueprint").requires(s -> s.hasPermission(2))
                .then(Commands.literal("list").executes(c -> {
                    var types = BuildingTypes.get(c.getSource().getServer());
                    StringBuilder sb = new StringBuilder();
                    for (var t : types.all()) {
                        sb.append(external(t.id()) ? "§b" : "§7").append(t.id()).append(" §f").append(t.name()).append('\n');
                    }
                    c.getSource().sendSuccess(() -> Component.literal(sb.toString().trim()), false);
                    return 1;
                }))
                .then(Commands.literal("reload").executes(c -> {
                    LOADED.clear();
                    scan(c.getSource().getServer());
                    c.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.blueprint.reloaded"), true);
                    return 1;
                }))
                .then(Commands.literal("delete").then(Commands.argument("path", StringArgumentType.greedyString()).executes(c -> {
                    String arg = StringArgumentType.getString(c, "path");
                    ResourceLocation id = arg.contains(":") ? ResourceLocation.tryParse(arg) : ResourceLocation.tryBuild(NAMESPACE, arg);
                    if (id == null || !Files.isRegularFile(file(id))) {
                        c.getSource().sendFailure(Component.translatable("message.gdynworld.blueprint.missing"));
                        return 0;
                    }
                    try {
                        Files.delete(file(id));
                        Files.deleteIfExists(root(id.getNamespace()).resolve(id.getPath() + ".json"));
                    } catch (IOException e) {
                        c.getSource().sendFailure(Component.literal(e.toString()));
                        return 0;
                    }
                    scan(c.getSource().getServer());
                    c.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.blueprint.deleted", id.toString()), true);
                    return 1;
                })))));
    }
}
