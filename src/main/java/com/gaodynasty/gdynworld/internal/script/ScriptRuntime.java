package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.Notices;
import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.api.script.ServerSettings;
import com.gaodynasty.gdynworld.internal.config.ServerSettingsManager;
import com.gaodynasty.gdynworld.internal.network.ServerSettingsNetwork;

import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import com.gaodynasty.gdynworld.api.script.ActiveSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * 加载脚本并挂到 NPC 或建筑上，分发回调和调度被动技能。
 * <p>
 * 通过回调索引只访问实际重写了方法的挂载。只有存在 {@code onTick} 重写的宿主参与每刻更新。被动技能进入按到期时间排序的队列，到点再处理。只有空脚本的宿主建好后无需参与这些调度。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ScriptRuntime {
    static final Logger LOGGER = LogUtils.getLogger();
    private static final int BUILDING_SCAN_INTERVAL = 20;
    private static final int WATCH_INTERVAL = 40;

    private static Map<String, ScriptType> types = Map.of();
    /** 默认挂在每个 NPC 上的脚本（@Script(defaultOn = true) 的 NPC 脚本），编辑器里不列出来。 */
    static boolean isBuiltin(String name) {
        ScriptType t = types.get(name);
        return t != null && t.defaultOn && t.kind == ScriptType.Kind.NPC;
    }

    /** 按名字或脚本 ID 找类型。 */
    @Nullable
    static ScriptType type(String nameOrId) {
        ScriptType t = types.get(nameOrId);
        if (t != null) {
            return t;
        }
        for (ScriptType x : types.values()) {
            if (x.id.equals(nameOrId)) {
                return x;
            }
        }
        return null;
    }

    /** 脚本 ID 换成显示用的名字（类名）。 */
    public static java.util.List<String> namesOf(java.util.List<String> ids) {
        return ids.stream().map(id -> { ScriptType t = type(id); return t != null ? t.name : id; }).toList();
    }

    /** 名字换成脚本 ID（找不到就原样返回）。 */
    public static String idOf(String nameOrId) {
        ScriptType t = type(nameOrId);
        return t != null ? t.id : nameOrId;
    }

    /** 规则脚本的宿主（全服一个）和各维度脚本的宿主。 */
    @Nullable
    private static ScriptHost ruleHost;
    private static final Map<ServerLevel, ScriptHost> DIM_HOSTS = PerLevel.map();
    /** 静态方法里的插入点：只有规则脚本的改写。 */
    @Nullable
    static Hooks.Chain globalSiteChain(int slot) {
        return ruleHost != null ? ruleHost.siteChain(slot) : null;
    }

    static boolean globalRemoved(int slot) {
        return ruleHost != null && ruleHost.removed(slot);
    }
    private static Map<Path, List<String>> errors = Map.of();
    private static int generation;
    private static long lastStamp;
    private static final com.gaodynasty.gdynworld.internal.pack.Packs.Watcher WATCH = com.gaodynasty.gdynworld.internal.pack.Packs.watcher();

    private record Due(long at, ScriptHost host, ScriptHost.SkillEntry entry) {}

    private static final Map<ServerLevel, ActiveSet<ScriptHost>> TICKERS = PerLevel.map();
    private static final Map<ServerLevel, PriorityQueue<Due>> QUEUE = PerLevel.map();
    private static final Map<ServerLevel, Map<UUID, ScriptHost>> BUILDINGS = PerLevel.map();
    /** 记录构建建筑脚本宿主时使用的脚本列表，以检测建筑类型的配置变化。 */
    private static final Map<ScriptHost, List<String>> BUILT_FROM = new WeakHashMap<>();

    private ScriptRuntime() {}

    // ---- 加载 ----

    public static Map<String, ScriptType> types() {
        return types;
    }

    /** 能挂到实体上的脚本 ID（命令补全用）。 */
    public static List<String> entityScriptIds() {
        return types.values().stream().filter(t -> t.kind == ScriptType.Kind.LIVING || t.kind == ScriptType.Kind.MOB
                || t.kind == ScriptType.Kind.NPC || t.kind == ScriptType.Kind.PLAYER).map(t -> t.id).sorted().toList();
    }

    public static List<String> effectScriptIds() {
        return types.values().stream().filter(t -> t.effectTarget != null)
                .map(t -> t.id).sorted().toList();
    }

    public static Map<Path, List<String>> errors() {
        return errors;
    }

    private static final ScriptLibrary LIBRARY = new ScriptLibrary();

    /** 包含没能加载的源文件。命令只读 ID 与诊断路径，不再遍历磁盘。 */
    static void forEachSource(java.util.function.BiConsumer<String, Path> visitor) {
        LIBRARY.entries().forEach((id, entry) -> visitor.accept(id, Path.of(entry.fileName)));
    }

    static ScriptLibrary library() {
        return LIBRARY;
    }

    /**
     * 重载脚本：增量编译（只重编改了的和受影响的），换一代类加载器，重建所有挂载（状态存在挂载实例里，不丢）。
     * 编译失败的脚本继续用上一份能用的版本。
     */
    /** 游戏启动时在后台线程预编译（服务端脚本目录在游戏目录下，启动时就知道）。进世界时 {@link #reload} 只增量编改过的。 */
    public static void prewarm() {
        PREWARM = java.util.concurrent.CompletableFuture.runAsync(() -> {
            synchronized (ScriptRuntime.class) {
                try {
                    ScriptFiles.ensure();
                    long start = System.currentTimeMillis();
                    LIBRARY.reload(com.gaodynasty.gdynworld.internal.pack.Packs.SERVER_SCRIPTS, ScriptRuntime.class.getClassLoader());
                    LOGGER.info("Pre-compiled scripts in the background in {} ms", System.currentTimeMillis() - start);
                } catch (Throwable ex) {
                    LOGGER.warn("Background script pre-compile failed; scripts compile when the world loads", ex);
                }
            }
        }, com.gaodynasty.gdynworld.internal.concurrent.Workers.background());
    }

    /** 启动预编译；开服时等它做完再准备（它改的是 {@link #LIBRARY} 本身，准备要从它做完的状态复制）。 */
    private static volatile java.util.concurrent.CompletableFuture<Void> PREWARM;

    public static void reload(MinecraftServer server) {
        reload(server, diagnostics -> true);
        ClientScriptSync.broadcast(server);
    }

    static synchronized void reload(MinecraftServer server, java.util.function.Predicate<Map<Path, List<String>>> accept) {
        ReloadTimer timer = new ReloadTimer("Script reload");
        try (var settings = ServerSettingsManager.collectScripts()) {
            if (!reloadScripts(server, accept, timer)) return;
            settings.commit(server);
        }
        ServerSettingsNetwork.broadcast(server);
        timer.mark("settings");
        timer.log(LOGGER);
    }

    private static boolean reloadScripts(MinecraftServer server, java.util.function.Predicate<Map<Path, List<String>>> accept, ReloadTimer timer) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.hasPermissions(2)) {
                Notices.send(p, Notices.SCRIPTS, Notices.Level.BUSY, Component.translatable("message.gdynworld.scripts_compiling"));   // 开始编了（编完有「已加载」）
            }
        }
        // 这个服务器第一次加载（或者换了存档）：全建；之后只换受影响的脚本
        boolean full = ruleHost == null || ruleHost.owner != server;
        if (full) LIBRARY.forgetLoaded();
        Set<String> affected = null;
        Map<String, EntryTypes> entryTypes = new HashMap<>();
        Map<String, ScriptType> loaded = new LinkedHashMap<>();
        Map<Path, List<String>> problems = new LinkedHashMap<>();
        try {
            ScriptFiles.ensure();
            Set<String> rebuilt = LIBRARY.reload(com.gaodynasty.gdynworld.internal.pack.Packs.SERVER_SCRIPTS, ScriptRuntime.class.getClassLoader());
            timer.mark(LIBRARY.lastReloadPrepared() ? "scan" : "scan+compile");
            com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.beginCollect();
            com.gaodynasty.gdynworld.internal.slot.data.DataSlots.beginCollect();
            com.gaodynasty.gdynworld.internal.slot.dimension.DimensionSlots.beginCollect();
            com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.beginCollect();
            ScriptClassLoader loader = LIBRARY.newGeneration(ScriptRuntime.class.getClassLoader());
            affected = full ? null : LIBRARY.lastAffected();
            Set<String> sourceIds = new java.util.HashSet<>();
            for (var entry : LIBRARY.entries().values()) sourceIds.add(entry.id);
            TestScripts.begin(LIBRARY);
            for (ScriptLibrary.Entry e : LIBRARY.entries().values()) {
                if (!e.errors.isEmpty() || !e.notes.isEmpty()) {
                    List<String> all = new ArrayList<>(e.errors);
                    all.addAll(e.notes);                         // 改写没生效的锚点
                    problems.put(Path.of(e.fileName), all);
                }
                if (e.classes.isEmpty()) {
                    LOGGER.warn("Script {} has no compiled classes (errors: {})", e.id, e.errors);
                    continue; // 从没编译成功过
                }
                try {
                    Class<?> main = loader.loadClass(e.mainClass());
                    if (TestScripts.take(e, main)) continue;
                    com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.collect(main);   // 脚本物品、方块的静态句柄
                    com.gaodynasty.gdynworld.internal.slot.dimension.DimensionSlots.collect(main);   // 脚本维度
                    com.gaodynasty.gdynworld.internal.slot.data.DataSlots.collect(main);       // 脚本附魔、伤害类型
                    EntryTypes cached = affected != null && !affected.contains(e.id) ? ENTRY_TYPES.get(e.id) : null;
                    if (cached != null && cached.main() != main) cached = null;   // 不是同一个类了：重新分析
                    var declarations = cached != null ? cached.declarations() : DefinedScripts.collect(main, e.origin, e.id);
                    ScriptType type = cached != null ? cached.type() : ScriptType.of(main, e.id, e.origin);   // 没换的脚本：还是原来那份类型（宿主上的实例认它）
                    entryTypes.put(e.id, new EntryTypes(main, type, declarations));
                    for (var declared : declarations) {
                        if (sourceIds.contains(declared.id) || loaded.putIfAbsent(declared.id, declared) != null) {
                            problems.computeIfAbsent(Path.of(e.fileName), p -> new ArrayList<>())
                                    .add("Duplicate ScriptDef ID: " + declared.id);
                        }
                    }
                    if (type == null && !declarations.isEmpty()) continue;
                    if (type == null && (Components.is(main)
                            || java.lang.reflect.Modifier.isAbstract(main.getModifiers())
                            && com.gaodynasty.gdynworld.api.script.ScriptBase.class.isAssignableFrom(main))) {
                        continue;   // 脚本基类、组件：本身不挂，给别的脚本继承或放进字段
                    }
                    if (type == null) {
                        LOGGER.warn("Script {}: main class {} is not a script (classes: {}, base loader same: {})", e.id, e.mainClass(),
                                e.classes.keySet(), com.gaodynasty.gdynworld.api.script.ScriptBase.class.isAssignableFrom(main));
                        continue;
                    }
                    if (loaded.containsKey(type.name)) {
                        problems.computeIfAbsent(Path.of(e.fileName), p -> new ArrayList<>()).add("duplicate script name " + type.name);
                        continue;
                    }
                    com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.collect(main);
                    loaded.put(type.name, type);
                } catch (Throwable t) {
                    LOGGER.warn("Script {} could not be loaded", e.id, t);
                    problems.computeIfAbsent(Path.of(e.fileName), p -> new ArrayList<>()).add(t.toString());
                }
            }
            timer.mark(loader.preloaded() ? "load classes (preloaded)" : "load classes");
            LOGGER.info("Scripts: {} recompiled, {} total", rebuilt.size(), LIBRARY.entries().size());
            lastStamp = ScriptFiles.stamp(com.gaodynasty.gdynworld.internal.pack.Packs.SERVER_SCRIPTS, false);
        } catch (Exception e) {
            LOGGER.error("Loading scripts failed", e);
            problems.computeIfAbsent(ScriptFiles.root(), p -> new ArrayList<>()).add(e.toString());
        }
        if (!accept.test(problems)) {
            return false;
        }
        ENTRY_TYPES.clear();
        ENTRY_TYPES.putAll(entryTypes);
        types = Map.copyOf(loaded);
        errors = Map.copyOf(problems);
        COST_ITEMS.clear();
        generation++;
        if (full) {
            com.gaodynasty.gdynworld.internal.fx.FxLibrary.clearCustom(); // 脚本挂载时重新注册视觉效果
            com.gaodynasty.gdynworld.internal.physics.PhysicsEngine.purge(LIBRARY::stale);   // 物理来源由脚本重新登记
            purgeScriptOwned(ScriptClasses.serverStale());   // 只撤上一代的：新一代的静态块在上面收集时已经跑过，登记的要留下
            List<LivingEntity> hosted = List.copyOf(LIVING_HOSTED);
            detachAll(server);
            timer.mark("detach");
            // 新脚本的 onAttach 也能使用刚声明的物品和注册表空位。
            com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.finishCollect(server);
            com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.finishCollect(server);
            timer.mark("slots");
            buildGlobalHosts(server);
            registerExternalSettings(server);
            rebuildChunkHosts(server);
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                livingHost(p);   // 玩家脚本
            }
            for (LivingEntity e : hosted) {
                livingHost(e);   // 挂了脚本的原版和模组生物
            }
            timer.mark("attach (all)");
        } else {
            // 只清被换掉的脚本登记的；没改的脚本不会重新登记
            com.gaodynasty.gdynworld.internal.fx.FxLibrary.clearCustom(LIBRARY::stale);
            com.gaodynasty.gdynworld.internal.physics.PhysicsEngine.purge(LIBRARY::stale);
            purgeScriptOwned(LIBRARY::stale);
            com.gaodynasty.gdynworld.internal.slot.content.ContentSlots.finishCollect(server);
            com.gaodynasty.gdynworld.internal.slot.AdditionalSlots.finishCollect(server);
            timer.mark("slots");
            int[] counts = updateHosts(server);
            registerExternalSettings(server);
            rebuildChunkHosts(server);   // 新加的「一加载就挂」区块脚本：没宿主的区块补上
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                livingHost(p);   // 新加了默认玩家脚本时补建
            }
            timer.mark("update hosts (" + affectedCount(affected) + " scripts replaced, " + counts[0] + "/" + counts[1] + " hosts changed)");
        }
        ScriptLang.load(LIBRARY.langDirs());
        Map<String, List<String>> ancestry = new java.util.HashMap<>();
        types.forEach((name, t) -> { if (!t.ancestors.isEmpty()) ancestry.put(name, t.ancestors); });
        ScriptLang.inherit(ancestry);
        Map<String, List<String>> skillLang = new java.util.HashMap<>();
        types.forEach((name, t) -> skillLang.putAll(t.skillLang));
        ScriptLang.alias(skillLang);
        timer.mark("lang");
        ScriptNet.broadcast(server);
        timer.mark("broadcast");
        com.gaodynasty.gdynworld.internal.slot.effect.EffectSlots.bindAll(server);   // 效果的名字、颜色、图标可能改了
        com.gaodynasty.gdynworld.internal.slot.data.DataSlots.finishCollect(server);
        com.gaodynasty.gdynworld.internal.slot.dimension.DimensionSlots.finishCollect(server);
        timer.mark("data slots");
        // 规则脚本改的配方、标签（含脚本方块的挖掘工具标签）；输入没变（纯逻辑改动）就连算都不算
        timer.mark(DataEdits.reapply(server, full) ? "recipes+tags" : "recipes+tags (skipped)");
        report(server);
        return true;
    }

    /** 报错时显示的文件名：包里的相对包目录，内置的就是「来源/路径」。 */
    private static String shown(Path file) {
        return file.isAbsolute() && file.startsWith(ScriptFiles.root()) ? ScriptFiles.root().relativize(file).toString() : file.toString();
    }

    private static void report(MinecraftServer server) {
        LOGGER.info("Loaded {} script(s) from {}", types.size(), ScriptFiles.root());
        errors.forEach((file, list) -> list.forEach(msg -> LOGGER.warn("Script {}: {}", shown(file), msg)));
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.hasPermissions(2)) {
                continue;
            }
            Notices.send(player, Notices.SCRIPTS, errors.isEmpty() ? Notices.Level.GOOD : Notices.Level.WARN, errors.isEmpty()
                    ? Component.translatable("message.gdynworld.scripts_loaded", types.size())
                    : Component.translatable("message.gdynworld.scripts_loaded_errors", types.size(), errors.size()));
            errors.forEach((file, list) -> list.stream().limit(3).forEach(msg -> Notices.send(player, Notices.SCRIPTS,
                    Component.translatable("message.gdynworld.script_error", shown(file), msg)
                            .withStyle(net.minecraft.ChatFormatting.RED))));
        }
    }

    // ---- 重载时就地更新宿主：只换受影响的脚本实例 ----

    /** 一个脚本文件上次分析出的类型（没换的脚本直接用，宿主上的实例认的就是这份）。 */
    private record EntryTypes(Class<?> main, @Nullable ScriptType type, List<ScriptType> declarations) {}

    private static final Map<String, EntryTypes> ENTRY_TYPES = new HashMap<>();

    private static String affectedCount(@Nullable Set<String> affected) {
        return affected == null ? "all" : String.valueOf(affected.size());
    }

    /**
     * 所有宿主就地更新到这一代：挂着的脚本类型没换的留着（对象、参数、冷却、任务都不动），换了的、列表里没有了的摘掉，新的挂上。
     * 规则、维度宿主动了，别的宿主都要重新绑回调链（它们的改写范围里有规则、维度）。返回 {动了的宿主数, 宿主总数}。
     */
    private static int[] updateHosts(MinecraftServer server) {
        int[] counts = new int[2];
        ScriptState state = ScriptState.get(server);
        com.gaodynasty.gdynworld.internal.exec.Arbiter.scripts(ScriptRuntime::arbitrate);
        com.gaodynasty.gdynworld.api.script.Param.bindGlobalStore(state.globalParams, state::setDirty);
        boolean global = update(ruleHost, state.rule, ScriptType.Kind.RULE, false, counts);
        for (ServerLevel level : server.getAllLevels()) {
            ScriptHost dim = DIM_HOSTS.get(level);
            AttachmentList list = state.dimension(level.dimension().location().toString());
            if (dim == null) {
                DIM_HOSTS.put(level, build(level, level, list, ScriptType.Kind.DIMENSION));
                global = true;
            } else {
                global |= update(dim, list, ScriptType.Kind.DIMENSION, false, counts);
            }
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (ScriptHost h : List.copyOf(CHUNK_HOSTS.getOrDefault(level, Map.of()).values())) {
                if (h.alive && h.owner instanceof com.gaodynasty.gdynworld.api.script.ChunkArea area) {
                    update(h, area.attachments(), ScriptType.Kind.CHUNK, global, counts);
                }
            }
            for (ScriptHost h : List.copyOf(BUILDINGS.getOrDefault(level, Map.of()).values())) {
                List<String> names = BUILT_FROM.get(h);
                if (h.alive && names != null && h.owner instanceof BuildingInstance b) {
                    b.attachments().setScripts(server, buildingIds(names));
                    update(h, b.attachments(), ScriptType.Kind.BUILDING, global, counts);
                }
            }
            for (GdynNpc npc : level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(GdynNpc.class), e -> true)) {
                ScriptHost h = hostOf(npc);
                if (h != null) update(h, npc.attachments(), ScriptType.Kind.NPC, global, counts);
            }
        }
        for (ScriptHost h : List.copyOf(BODY_HOSTS.values())) {
            if (h.alive && h.owner instanceof BodyBase b) update(h, b.scripts(), ScriptType.Kind.BODY, global, counts);
        }
        for (LivingEntity e : List.copyOf(LIVING_HOSTED)) {
            if (((ScriptCarrier) e).lordera$host() instanceof ScriptHost h && h.alive) {
                update(h, listOf(e), layerOf(e), global, counts);
            }
        }
        return counts;
    }

    /** 一个宿主就地更新。返回挂载动没动。 */
    private static boolean update(ScriptHost host, AttachmentList list, ScriptType.Kind kind, boolean rebindAnyway, int[] counts) {
        counts[1]++;
        List<ScriptHost.Attached> fresh = new ArrayList<>();
        boolean changed = reconcile(host, list, kind, fresh);
        host.generation = generation;
        if (changed || rebindAnyway) rebindHost(host);
        if (!changed) return false;
        counts[0]++;
        long now = host.level.getGameTime();
        for (ScriptHost.SkillEntry entry : host.skills) {
            if (fresh.contains(entry.from) && entry.skill.spec().passive()) {
                entry.nextFire = now + entry.skill.spec().interval();
                QUEUE.computeIfAbsent(host.level, l -> new PriorityQueue<>(java.util.Comparator.comparingLong(Due::at)))
                        .add(new Due(entry.nextFire, host, entry));
            }
        }
        for (ScriptHost.Attached a : fresh) {
            if (!a.type().has(ScriptType.ATTACH)) continue;
            try {
                attachHook(a, host);
            } catch (Throwable t) {
                LOGGER.error("Script {} failed in onAttach", a.type().name, t);
            }
        }
        return true;
    }

    /** 按挂载列表和这一代的类型对一遍：类型换了的、不该挂的摘掉，缺的挂上（挂上的放进 {@code fresh}），按列表顺序排。 */
    private static boolean reconcile(ScriptHost host, AttachmentList list, ScriptType.Kind kind, List<ScriptHost.Attached> fresh) {
        for (ScriptType t : types.values()) {
            if (t.defaultOn && kind.defaults(t.kind)) list.applyDefault(host.level.getServer(), t.id);
        }
        List<AttachmentList.Rec> want = new ArrayList<>();
        for (AttachmentList.Rec rec : list.recs()) {
            ScriptType type = type(rec.script);
            if (rec.on && type != null && kind.accepts(type.kind)) want.add(rec);
        }
        Set<AttachmentList.Rec> wanted = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        wanted.addAll(want);
        Set<AttachmentList.Rec> kept = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        List<ScriptHost.Attached> gone = new ArrayList<>();
        for (ScriptHost.Attached a : host.attached) {
            if (wanted.contains(a.rec()) && type(a.rec().script) == a.type()) kept.add(a.rec());
            else gone.add(a);
        }
        List<AttachmentList.Rec> add = new ArrayList<>();
        for (AttachmentList.Rec rec : want) if (!kept.contains(rec)) add.add(rec);
        if (gone.isEmpty() && add.isEmpty()) return false;
        indexSkills(host, false);   // 技能索引按重绑时的实际挂载重建
        for (ScriptHost.Attached a : gone) detachInstance(host, a);
        for (AttachmentList.Rec rec : add) {
            ScriptHost.Attached a = attachOne(host, host.level, rec, type(rec.script));
            if (a != null) fresh.add(a);
        }
        Map<AttachmentList.Rec, Integer> order = new java.util.IdentityHashMap<>();
        for (AttachmentList.Rec rec : want) order.put(rec, order.size());
        host.attached.sort(java.util.Comparator.comparingInt(a -> order.getOrDefault(a.rec(), Integer.MAX_VALUE)));
        return true;
    }

    /** 撤掉这些脚本类登记的订阅、延时任务；协程搬到新类上、重来或取消。 */
    private static void purgeScriptOwned(java.util.function.Predicate<Class<?>> stale) {
        com.gaodynasty.gdynworld.internal.co.Signals.purge(stale);
        com.gaodynasty.gdynworld.internal.co.LaterJob.purge(stale);
        com.gaodynasty.gdynworld.internal.uikit.net.UiSessions.purge(stale);
        com.gaodynasty.gdynworld.internal.co.CoTask.afterReload(stale);
        com.gaodynasty.gdynworld.internal.co.CoTask.scriptsReady();
    }

    /** 摘掉宿主上的一份挂载：调它的 onDetach，放回参数槽位，冷却存回挂载实例，摘掉它的技能。 */
    private static void detachInstance(ScriptHost host, ScriptHost.Attached a) {
        if (a.type().has(ScriptType.DETACH)) {
            try {
                detachHook(host, a);
            } catch (Throwable t) {
                LOGGER.error("Script {} failed in onDetach", a.type().name, t);
            }
        }
        a.script().engineCloseOwned();
        ScriptParams.release(a);
        for (java.util.Iterator<ScriptHost.SkillEntry> it = host.skills.iterator(); it.hasNext(); ) {
            ScriptHost.SkillEntry e = it.next();
            if (e.from != a) continue;
            a.rec().state.put("cd." + e.defId, e.skill.saveCooldown());
            e.broken = true;   // 排着的被动触发跳过它
            e.skill.attributes().release();
            it.remove();
        }
        host.attached.remove(a);
    }

    /** 按现在挂着的实例重新绑：钩子索引、技能索引、改写点函数池、定时回调、每刻回调、实体的回调表。 */
    private static void rebindHost(ScriptHost host) {
        host.index();
        indexSkills(host, true);
        for (ScriptHost.Attached a : host.attached) {
            if (a.script() instanceof com.gaodynasty.gdynworld.api.script.ScriptBase b) b.bindEngineHost(host);
        }
        host.bindSites();
        UpdateScheduler.register(host);
        if (host.has(ScriptType.TICK)) {
            TICKERS.computeIfAbsent(host.level, l -> new ActiveSet<>()).add(host);
        } else {
            ActiveSet<ScriptHost> tickers = TICKERS.get(host.level);
            if (tickers != null) tickers.remove(host);
        }
        if (host.owner instanceof LivingEntity e) setChains(e, host);
    }

    private static void detachAll(MinecraftServer server) {
        if (ruleHost != null) {
            detach(ruleHost);
            ruleHost = null;
        }
        DIM_HOSTS.values().forEach(ScriptRuntime::detach);
        DIM_HOSTS.clear();
        for (ScriptHost h : List.copyOf(BODY_HOSTS.values())) detach(h);
        BODY_WAITING.addAll(BODY_HOSTS.keySet());   // 下一刻重新挂
        BODY_HOSTS.clear();
        for (LivingEntity e : List.copyOf(LIVING_HOSTED)) {
            detachLiving(e);
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (GdynNpc npc : level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(GdynNpc.class), e -> true)) {
                detachNpc(npc);
            }
            Map<UUID, ScriptHost> hosts = BUILDINGS.remove(level);
            if (hosts != null) {
                hosts.values().forEach(h -> detach(h));
            }
            for (ServerPlayer p : level.players()) {
                detachLiving(p);
            }
            Map<Long, ScriptHost> chunkHosts = CHUNK_HOSTS.remove(level);
            if (chunkHosts != null) {
                chunkHosts.values().forEach(ScriptRuntime::detach);
            }
            TICKERS.remove(level);
            QUEUE.remove(level);
        }
    }

    // ---- 挂载 ----

    /** 规则 / 维度脚本的宿主：服务器启动和每次重载后建。 */
    private static void buildGlobalHosts(MinecraftServer server) {
        com.gaodynasty.gdynworld.internal.exec.Arbiter.scripts(ScriptRuntime::arbitrate);
        ScriptState state = ScriptState.get(server);
        com.gaodynasty.gdynworld.api.script.Param.bindGlobalStore(state.globalParams, state::setDirty);
        ruleHost = build(server, server.overworld(), state.rule, ScriptType.Kind.RULE);
        for (ServerLevel level : server.getAllLevels()) {
            DIM_HOSTS.put(level, build(level, level, state.dimension(level.dimension().location().toString()), ScriptType.Kind.DIMENSION));
        }
    }

    private static void registerExternalSettings(MinecraftServer server) {
        ServerSettings.registerPage(ServerSettings.EXTERNAL_SCRIPTS, Component.translatable("config.gdynworld.page.external_scripts"), 5, page -> {
            page.saveWith(s -> s.overworld().getDataStorage().save());
            ScriptParams.collectServerSettings(page, ruleHost, null);
            for (ServerLevel level : server.getAllLevels()) {
                ScriptParams.collectServerSettings(page, DIM_HOSTS.get(level), level.dimension().location().toString());
            }
            ScriptParams.collectGlobalSettings(page, types.values());
        });
    }

    /**
     * 建一个宿主：先把没处理过的默认脚本挂上（记下，关掉以后不再自动挂），再按挂载列表一份份建对象，恢复参数和冷却。
     */
    private static ScriptHost build(Object owner, ServerLevel level, AttachmentList list, ScriptType.Kind kind) {
        for (ScriptType t : types.values()) {
            if (t.defaultOn && kind.defaults(t.kind)) {   // 默认脚本只自动挂到 NPC（和玩家脚本到玩家）
                list.applyDefault(level.getServer(), t.id);
            }
        }
        ScriptHost host = new ScriptHost(owner, level, generation);
        for (AttachmentList.Rec rec : list.recs()) {
            ScriptType type = type(rec.script);
            if (!rec.on || type == null || !kind.accepts(type.kind)) {
                continue;
            }
            attachOne(host, level, rec, type);
        }
        host.index();
        indexSkills(host, true);
        // 改写生效的范围：规则 → 维度 → 自己
        java.util.List<ScriptHost> scope = new ArrayList<>();
        if (kind != ScriptType.Kind.RULE && ruleHost != null) scope.add(ruleHost);
        if ((kind.entity() || kind == ScriptType.Kind.BUILDING) && DIM_HOSTS.get(level) != null) scope.add(DIM_HOSTS.get(level));
        scope.add(host);
        host.scope = java.util.List.copyOf(scope);
        for (ScriptHost.Attached a : host.attached) {
            if (a.script() instanceof com.gaodynasty.gdynworld.api.script.ScriptBase b) {
                b.bindEngineHost(host);
            }
        }
        host.bindSites();
        UpdateScheduler.register(host);
        if (host.has(ScriptType.TICK)) {
            TICKERS.computeIfAbsent(level, l -> new ActiveSet<>()).add(host);
        }
        long now = level.getGameTime();
        for (ScriptHost.SkillEntry entry : host.skills) {
            if (entry.skill.spec().passive()) {
                entry.nextFire = now + entry.skill.spec().interval();
                QUEUE.computeIfAbsent(level, l -> new PriorityQueue<>(java.util.Comparator.comparingLong(Due::at)))
                        .add(new Due(entry.nextFire, host, entry));
            }
        }
        call(host, ScriptType.ATTACH, a -> attachHook(a, host));
        if (owner instanceof GdynNpc npc) ModelSync.refresh(npc, host);
        return host;
    }

    // ---- 技能 ↔ 拥有者 双向索引 ----
    // 拥有者 → 技能：宿主自己的技能表；技能 → 拥有者：这张表。挂载、卸载、重载（宿主建好 / 卸下）时按实际挂载一起增删。

    private static final Map<String, Set<UUID>> SKILL_OWNERS = new java.util.HashMap<>();

    @Nullable
    static UUID ownerId(Object owner) {
        return owner instanceof LivingEntity e ? e.getUUID() : owner instanceof BuildingInstance b ? b.id() : null;
    }

    private static void indexSkills(ScriptHost host, boolean add) {
        UUID id = ownerId(host.owner);
        if (id == null) {
            return;
        }
        for (ScriptHost.SkillEntry e : host.skills) {
            if (add) {
                SKILL_OWNERS.computeIfAbsent(e.key, k -> new java.util.HashSet<>()).add(id);
            } else {
                Set<UUID> s = SKILL_OWNERS.get(e.key);
                if (s != null && s.remove(id) && s.isEmpty()) {
                    SKILL_OWNERS.remove(e.key);
                }
            }
        }
    }

    /** 这个拥有者（NPC UUID / 建筑 ID）现在有没有这个技能。 */
    public static boolean hasSkill(UUID owner, String key) {
        Set<UUID> s = SKILL_OWNERS.get(key);
        return s != null && s.contains(owner);
    }

    /** 现在拥有这个技能的全部拥有者。 */
    public static Set<UUID> ownersOf(String key) {
        return java.util.Collections.unmodifiableSet(SKILL_OWNERS.getOrDefault(key, Set.of()));
    }

    @SuppressWarnings("unchecked")
    private static Skill<Object> makeSkill(ScriptBase script, ScriptType.EffectDef def) throws ReflectiveOperationException {
        Skill<Object> skill;
        if (def.field() != null) {
            skill = (Skill<Object>) def.field().of(script);   // 字段技能：就是字段里那份（组件绑定时已接上脚本）
            if (skill == null) throw new IllegalStateException("skill field " + def.id() + " is null");
        } else {
            Object outer = def.needsOuter() ? ScriptInherit.target(script, def.path()) : null;
            skill = (Skill<Object>) (outer != null ? def.skillConstructor().newInstance(outer) : def.skillConstructor().newInstance());
            skill.bindEngine(script, def.id());
        }
        script.registerSkill(skill);
        return skill;
    }

    /** 挂一份脚本：建对象、恢复参数和冷却、建技能。返回挂上的那份，失败返回 null。 */
    @Nullable
    private static ScriptHost.Attached attachOne(ScriptHost host, ServerLevel level, AttachmentList.Rec rec, ScriptType type) {
        if (host.owner instanceof LivingEntity le && ScriptEffects.stale(le, rec)) {
            return null;   // 效果带来的那份，效果已经不在了
        }
        try {
            ScriptBase script = type.instantiate();
            ScriptHost.Attached attached = new ScriptHost.Attached(type, script, rec);
            host.attached.add(attached);
            ScriptParams.restore(attached, host.owner); // 存档里调过的参数
            if (type.effects.isEmpty()) return attached;
            for (ScriptType.EffectDef def : type.effects) {
                Skill<Object> skill = makeSkill(script, def);
                skill.resolve(def.effect(), def.written());   // 注解写了的项（按类文件，写成默认值也算）用注解，没写的调方法
                skill.attachClock(() -> com.gaodynasty.gdynworld.internal.npc.NpcClock.now(level));   // NPC 时钟：OP 暂停时冷却也停
                String key = type.multi ? rec.id + ":" + def.id() : type.name + "." + def.id();   // 多开的按挂载 ID 区分
                skill.attachScheduler((at, r) -> TimeWheel.schedule(level, level.getGameTime() + (at - com.gaodynasty.gdynworld.internal.npc.NpcClock.now(level)), r));   // 计时冷却按时间轮到点
                skill.loadCooldown(rec.state.getCompound("cd." + def.id()));   // 冷却跨重载、存档
                ScriptHost.SkillEntry entry = new ScriptHost.SkillEntry(key, attached, skill);
                entry.defId = def.id();
                var spec = skill.spec();
                entry.manual = spec.manual();
                entry.whileObeying = spec.whileObeying();
                entry.button = spec.button();
                entry.tags = spec.tags();
                entry.order = spec.order();
                entry.isDefault = spec.isDefault();
                try {
                    entry.spec = skill.tree();
                } catch (Throwable t) {
                    LOGGER.error("Skill {} failed to build its selection tree", key, t);
                    entry.broken = true;
                }
                host.skills.add(entry);
            }
        return attached;
        } catch (Throwable t) {
            LOGGER.warn("Script {} could not be attached", rec.script, t);
            return null;
        }
    }

    // ---- 单个挂载实例的启停、限时挂载（不重建宿主、不重编） ----

    /** 限时挂载的截止刻存在挂载实例的状态里：只是记录（{@code Mounts.until}），结束由原版效果决定（{@link ScriptEffects}）。 */
    static final String UNTIL_KEY = "lordera:until";

    /**
     * 启用 NPC 的一份挂载：只建这一份的脚本对象和技能，按编号重新绑这个 NPC 的回调链，只调用这一份的 onAttach。
     * 同一个 NPC 的其他脚本对象、冷却、进行中的任务都不动。已经开着就什么都不做。
     */
    public static boolean enableInstance(LivingEntity npc, AttachmentList.Rec rec) {
        rec.on = true;
        ScriptHost host = hostOf(npc);
        if (host == null) {
            if (!(npc instanceof GdynNpc)) {
                livingHost(npc);   // 原版生物、玩家：第一次挂脚本，现在建宿主
            }
            return true;   // NPC 还没建宿主：建的时候自然挂上
        }
        for (ScriptHost.Attached a : host.attached) {
            if (a.rec() == rec) {
                return true;
            }
        }
        ScriptType type = type(rec.script);
        if (type == null || !layerOf(npc).accepts(type.kind)) {
            return false;
        }
        ScriptHost.Attached a = attachOne(host, host.level, rec, type);
        if (a == null) {
            return false;
        }
        rebind(npc, host);
        long now = host.level.getGameTime();
        for (ScriptHost.SkillEntry entry : host.skills) {
            if (entry.from == a && entry.skill.spec().passive()) {
                entry.nextFire = now + entry.skill.spec().interval();
                QUEUE.computeIfAbsent(host.level, l -> new PriorityQueue<>(java.util.Comparator.comparingLong(Due::at)))
                        .add(new Due(entry.nextFire, host, entry));
            }
        }
        if (a.type().has(ScriptType.ATTACH)) {
            try {
                attachHook(a, host);
            } catch (Throwable t) {
                LOGGER.error("Script {} failed in onAttach", a.type().name, t);
            }
        }
        return true;
    }

    /** 关掉 NPC 的一份挂载：只调这一份的 onDetach，摘掉它的技能和回调绑定，冷却存回挂载实例。 */
    public static boolean disableInstance(LivingEntity npc, AttachmentList.Rec rec) {
        rec.on = false;
        ScriptHost host = hostOf(npc);
        if (host == null) {
            return true;
        }
        ScriptHost.Attached a = null;
        for (ScriptHost.Attached x : host.attached) {
            if (x.rec() == rec) {
                a = x;
            }
        }
        if (a == null) {
            return true;
        }
        if (a.type().has(ScriptType.DETACH) && a.script() instanceof com.gaodynasty.gdynworld.api.script.LivingScript<?> s) {
            try {
                attachLiving(s, npc, false);
                detachParts(a, host);
            } catch (Throwable t) {
                LOGGER.error("Script {} failed in onDetach", a.type().name, t);
            }
        }
        ScriptParams.release(a);   // 参数槽位空出来
        UUID owner = npc.getUUID();
        for (java.util.Iterator<ScriptHost.SkillEntry> it = host.skills.iterator(); it.hasNext(); ) {
            ScriptHost.SkillEntry e = it.next();
            if (e.from != a) {
                continue;
            }
            rec.state.put("cd." + e.defId, e.skill.saveCooldown());   // 冷却存回挂载实例
            e.broken = true;   // 排着的被动触发跳过它
            e.skill.attributes().release();   // 技能属性的槽位放回去
            it.remove();
            boolean still = host.skills.stream().anyMatch(o -> o.key.equals(e.key));   // 别的实例还提供同一个技能就留着索引
            if (!still) {
                Set<UUID> owners = SKILL_OWNERS.get(e.key);
                if (owners != null && owners.remove(owner) && owners.isEmpty()) {
                    SKILL_OWNERS.remove(e.key);
                }
            }
        }
        host.attached.remove(a);
        rebind(npc, host);
        return true;
    }

    /**
     * 编辑器保存 NPC 的挂载：按实例增删，不重建宿主。去掉的脚本按实例关掉并摘掉，新加的按实例挂上，留着的脚本对象、冷却、任务都不动；
     * 顺序变了只按新顺序重新绑回调链。
     */
    static void applyEditor(ServerPlayer editor, @Nullable LivingEntity entity, List<ScriptNet.EditorRow> rows) {
        var server = editor.server;
        var list = entity == null ? ScriptState.get(server).rule : listOf(entity);
        reconcileEditor(server, editor, entity, list, rows);
    }

    static void reconcileEditor(MinecraftServer server, ServerPlayer editor, @Nullable LivingEntity entity,
                                AttachmentList list, List<ScriptNet.EditorRow> rows) {
        var layer = entity == null ? ScriptType.Kind.RULE : layerOf(entity);
        Map<Long, AttachmentList.Rec> keep = new LinkedHashMap<>();
        for (var rec : list.recs()) keep.put(rec.id, rec);
        List<AttachmentList.Rec> order = new ArrayList<>();
        for (var row : rows) {
            var type = type(row.name());
            if (type != null && (!layer.accepts(type.kind) || ScriptNet.isHidden(type))) continue;
            String id = type == null ? row.name() : type.id;
            AttachmentList.Rec rec;
            if (row.instance() != 0) {
                rec = keep.get(row.instance());
                if (rec == null || !rec.script.equals(id)) continue;
            } else {
                if (type == null) continue;
                rec = type.multi ? null : list.find(id);
                if (rec != null && !keep.containsKey(rec.id)) continue;
                if (entity == null) rec = list.add(server, id, type.multi);
                else if (type.definition != null) rec = mount(entity, id, editor);
                else {
                    rec = list.add(server, id, type.multi);
                    enableInstance(entity, rec);
                }
                if (rec == null) continue;
            }
            keep.remove(rec.id);
            order.add(rec);
        }
        for (var rec : keep.values()) {
            var type = type(rec.script);
            if (type != null && ScriptNet.isHidden(type)) continue;
            if (entity == null) list.remove(rec.id);
            else unmount(entity, rec, true, editor);
        }
        order.retainAll(new java.util.HashSet<>(list.recs()));
        list.reorderInstances(order);
        ScriptHost host = entity == null ? null : hostOf(entity);
        if (host != null) {
            Map<AttachmentList.Rec, Integer> positions = new HashMap<>();
            for (var rec : list.recs()) positions.put(rec, positions.size());
            host.attached.sort(java.util.Comparator.comparingInt(a -> positions.getOrDefault(a.rec(), Integer.MAX_VALUE)));
            rebind(entity, host);
        }
    }

    /** 按现在挂着的实例重新绑这个 NPC 的回调：原版回调表、改写点函数池、钩子索引。 */
    private static void rebind(LivingEntity npc, ScriptHost host) {
        host.index();
        indexSkills(host, true);
        for (ScriptHost.Attached a : host.attached) {
            if (a.script() instanceof com.gaodynasty.gdynworld.api.script.ScriptBase b) {
                b.bindEngineHost(host);
            }
        }
        host.bindSites();
        UpdateScheduler.register(host);
        setChains(npc, host);
    }

    /** 预告打到这个实体：调它身上写了 {@code onThreat} 的挂载（没挂、没写的直接返回）。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static void threat(LivingEntity e, com.gaodynasty.gdynworld.api.script.Intent intent) {
        ScriptHost host = hostOf(e);
        if (host == null || !host.has(ScriptType.THREAT)) {
            return;
        }
        call(host, ScriptType.THREAT, a -> ((com.gaodynasty.gdynworld.api.script.LivingScript) a.script()).onThreat(e, intent));
    }

    /** 受伤事件：攻击者身上写了 {@code onDeal}、被打的身上写了 {@code onDamaged} 的挂载依次改这一下。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static void damage(com.gaodynasty.gdynworld.api.script.Hit hit) {
        if (ruleHost != null && ruleHost.has(ScriptType.DEAL) && hit.attacker != null) {
            call(ruleHost, ScriptType.DEAL, a -> a.type().definition.deal().accept(a.script(), hit.attacker, hit));
        }
        if (hit.attacker != null) {
            ScriptHost a = hostOf(hit.attacker);
            if (a != null && a.has(ScriptType.DEAL)) {
                call(a, ScriptType.DEAL, x -> ((com.gaodynasty.gdynworld.api.script.LivingScript) x.script()).onDeal(hit.attacker, hit));
            }
        }
        if (ruleHost != null && ruleHost.has(ScriptType.DAMAGED)) {
            call(ruleHost, ScriptType.DAMAGED, a -> a.type().definition.damaged().accept(a.script(), hit.victim, hit));
        }
        ScriptHost v = hostOf(hit.victim);
        if (v != null && v.has(ScriptType.DAMAGED)) {
            call(v, ScriptType.DAMAGED, x -> ((com.gaodynasty.gdynworld.api.script.LivingScript) x.script()).onDamaged(hit.victim, hit));
        }
    }

    /** 实体脚本的 onAttach / onDetach（类型参数擦除后都是 LivingEntity；挂载时已按层检查过实体类型）。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void attachLiving(com.gaodynasty.gdynworld.api.script.LivingScript s, LivingEntity e, boolean attach) {
        if (attach) {
            s.onAttach(e);
        } else {
            s.onDetach(e);
        }
    }

    private static void attachHook(ScriptHost.Attached a, ScriptHost host) {
        if (host.owner instanceof LivingEntity e && a.script() instanceof com.gaodynasty.gdynworld.api.script.LivingScript<?> s) {
            attachLiving(s, e, true);
        } else if (host.owner instanceof BuildingInstance b && a.script() instanceof BuildingScript s) {
            s.onAttach(host.level, b);
        } else if (host.owner instanceof MinecraftServer server && a.script() instanceof com.gaodynasty.gdynworld.api.script.RuleScript s) {
            s.onAttach(server);
        } else if (host.owner instanceof ServerLevel level && a.script() instanceof com.gaodynasty.gdynworld.api.script.DimensionScript s) {
            s.onAttach(level);
        } else if (host.owner instanceof com.gaodynasty.gdynworld.api.script.ChunkArea chunk && a.script() instanceof com.gaodynasty.gdynworld.api.script.ChunkScript s) {
            s.onLoad(chunk);
        }
        for (ScriptInherit.PartRef part : a.type().parts) {
            Components.onAttach(part.of(a.script()), host.owner);
        }
        // 刚体脚本要用装好的轮子、转子
        if (host.owner instanceof BodyBase body && a.script() instanceof com.gaodynasty.gdynworld.api.physics.BodyScript s) s.onAttach(body);
    }

    private static void detachParts(ScriptHost.Attached a, ScriptHost host) {
        for (ScriptInherit.PartRef part : a.type().parts) {
            Object o = part.of(a.script());
            Components.onDetach(o, host.owner);
            Components.unbind(o);
        }
    }

    private static void detach(ScriptHost host) {
        if (!host.alive) {
            return;
        }
        host.alive = false;
        if (host.owner instanceof LivingEntity e) ModelSync.refresh(e, null);
        indexSkills(host, false);
        UpdateScheduler.unregister(host);
        ActiveSet<ScriptHost> tickers = TICKERS.get(host.level);
        if (tickers != null) {
            tickers.remove(host);
        }
        for (ScriptHost.SkillEntry e : host.skills) {
            e.from.rec().state.put("cd." + e.defId, e.skill.saveCooldown()); // 冷却存回挂载实例
            e.skill.attributes().release();   // 技能属性的槽位放回去
        }
        call(host, ScriptType.DETACH, a -> detachHook(host, a));
        for (ScriptHost.Attached a : host.attached) {
            a.script().engineCloseOwned();
            ScriptParams.release(a);
        }
    }

    private static void detachHook(ScriptHost host, ScriptHost.Attached a) {
        if (host.owner instanceof LivingEntity e && a.script() instanceof com.gaodynasty.gdynworld.api.script.LivingScript<?> s) {
            attachLiving(s, e, false);
        } else if (host.owner instanceof BuildingInstance b && a.script() instanceof BuildingScript s) {
            s.onDetach(host.level, b);
        } else if (host.owner instanceof MinecraftServer server && a.script() instanceof com.gaodynasty.gdynworld.api.script.RuleScript s) {
            s.onDetach(server);
        } else if (host.owner instanceof ServerLevel level && a.script() instanceof com.gaodynasty.gdynworld.api.script.DimensionScript s) {
            s.onDetach(level);
        } else if (host.owner instanceof com.gaodynasty.gdynworld.api.script.ChunkArea chunk && a.script() instanceof com.gaodynasty.gdynworld.api.script.ChunkScript s) {
            s.onUnload(chunk);
        } else if (host.owner instanceof BodyBase body && a.script() instanceof com.gaodynasty.gdynworld.api.physics.BodyScript s) {
            s.onDetach(body);
        }
        detachParts(a, host);
    }

    private static void tickBuilding(ScriptHost h) {
        if (!h.alive || !(h.owner instanceof BuildingInstance building)) return;
        for (ScriptHost.Attached a : h.hook(ScriptType.TICK)) {
            if (!(a.script() instanceof BuildingScript script)) continue;
            try {
                script.onTick(h.level, building);
            } catch (Throwable failure) {
                LOGGER.error("Script {} failed in onTick; that hook is now off for this attachment", a.type().name, failure);
                h.disable(ScriptType.TICK, a);
            }
        }
    }

    /** 只调用实际重写该方法的挂载回调。某个回调抛出异常后关闭该实例的此回调。 */
    private static void call(ScriptHost host, int bit, Consumer<ScriptHost.Attached> action) {
        for (ScriptHost.Attached a : host.hook(bit)) {
            try {
                action.accept(a);
            } catch (Throwable t) {
                LOGGER.error("Script {} failed in a hook; that hook is now off for this attachment", a.type().name, t);
                host.disable(bit, a);
            }
        }
    }

    // ---- NPC ----

    @Nullable
    static ScriptHost hostOf(GdynNpc npc) {
        return npc.scriptHost instanceof ScriptHost h && h.alive ? h : null;
    }

    /** 由 NPC 的服务端更新调用，需要时创建或重建脚本宿主。没有变更时仅做轻量检查。 */
    public static void tickNpc(GdynNpc npc) {
        Object current = npc.scriptHost;
        if (current == null) {
            if (npc.level() instanceof ServerLevel level) {
                npc.scriptHost = build(npc, level, npc.attachments(), ScriptType.Kind.NPC); // 默认脚本在 build 里补上
                // 钩子表：规则、这个维度、这个 NPC 自己的钩子按优先级合成一张
                npc.hooks(Hooks.table(java.util.Arrays.asList(ruleHost, DIM_HOSTS.get(level), (ScriptHost) npc.scriptHost)));
            }
        } else if (((ScriptHost) current).generation != generation || !((ScriptHost) current).alive) {
            detachNpc(npc);
        }
    }

    /** NPC 的脚本列表改变、实体卸载或入住建筑时，卸下脚本。 */
    public static void detachNpc(GdynNpc npc) {
        npc.hookChains = null;
        if (npc.scriptHost instanceof ScriptHost h) {
            detach(h);
        }
        npc.scriptHost = null;
    }


    // ---- 建筑 ----

    public static void residentEntered(ServerLevel level, BuildingInstance building, CompoundTag resident) {
        ScriptHost h = buildingHost(level, building.id());
        if (h != null && h.has(ScriptType.RESIDENT_ENTER)) {
            call(h, ScriptType.RESIDENT_ENTER, a -> ((BuildingScript) a.script()).onResidentEnter(level, building, resident));
        }
    }

    public static void residentLeft(ServerLevel level, BuildingInstance building, Entity resident) {
        ScriptHost h = buildingHost(level, building.id());
        if (h != null && h.has(ScriptType.RESIDENT_LEAVE)) {
            call(h, ScriptType.RESIDENT_LEAVE, a -> ((BuildingScript) a.script()).onResidentLeave(level, building, resident));
        }
    }

    public static void buildingRemoved(ServerLevel level, UUID id) {
        Map<UUID, ScriptHost> hosts = BUILDINGS.get(level);
        ScriptHost h = hosts != null ? hosts.remove(id) : null;
        if (h != null) {
            detach(h);
        }
    }

    /** 建筑的职位表：所有挂着的建筑脚本取并集（同 ID 取最大容量），按声明顺序。 */
    public static List<com.gaodynasty.gdynworld.api.script.Role> roles(ServerLevel level, BuildingInstance building) {
        ScriptHost h = buildingHost(level, building.id());
        if (h == null) {
            return List.of();
        }
        java.util.LinkedHashMap<String, com.gaodynasty.gdynworld.api.script.Role> out = new java.util.LinkedHashMap<>();
        for (ScriptHost.Attached a : h.attached) {
            if (a.script() instanceof BuildingScript s) {
                try {
                    for (var r : s.roles(building)) {
                        out.merge(r.id(), r, (x, y) -> y.capacity() > x.capacity() ? y : x);
                    }
                } catch (Throwable t) {
                    LOGGER.error("Script {} failed in roles", a.type().name, t);
                }
            }
        }
        return List.copyOf(out.values());
    }

    /**
     * 收集建筑当前可用的脚本交互 ID（{@code Script.method}）。默认交互（{@code isDefault}）放入 {@code first}，其余放入 {@code rest}。
     */
    public static void interactions(ServerLevel level, BuildingInstance building,
                                    List<com.gaodynasty.gdynworld.internal.building.InteractionInfo> first,
                                    List<com.gaodynasty.gdynworld.internal.building.InteractionInfo> rest) {
        ScriptHost h = buildingHost(level, building.id());
        if (h != null) {
            interactions(h, building, first, rest);
        }
    }

    /** NPC 脚本提供的交互（长按这个 NPC 时的菜单）。 */
    public static List<com.gaodynasty.gdynworld.internal.building.InteractionInfo> npcInteractions(GdynNpc npc) {
        ScriptHost h = hostOf(npc);
        List<com.gaodynasty.gdynworld.internal.building.InteractionInfo> first = new ArrayList<>(), rest = new ArrayList<>();
        if (h != null) {
            interactions(h, npc, first, rest);
        }
        first.addAll(rest);
        return first;
    }

    /** 一个提供者（建筑或 NPC）的交互菜单：根节点对提供者的条件过了才列；有选项节点的每个选项一项。 */
    static void interactions(ScriptHost h, Object provider,
                             List<com.gaodynasty.gdynworld.internal.building.InteractionInfo> first,
                             List<com.gaodynasty.gdynworld.internal.building.InteractionInfo> rest) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<ScriptHost.SkillEntry> entries = new ArrayList<>();
        for (ScriptHost.SkillEntry e : h.skills) {
            if (e.skill.spec().interact() && !e.broken && seen.add(e.key)) {
                entries.add(e);
            }
        }
        entries.sort(java.util.Comparator.<ScriptHost.SkillEntry>comparingInt(e -> e.order).thenComparing(e -> e.key));
        for (ScriptHost.SkillEntry e : entries) {
            com.gaodynasty.gdynworld.api.script.Usable u = admission(h, e, false);   // 根节点对这座建筑的条件、冷却、消耗
            if (u == null || u.isHidden()) {
                continue; // 不显示在菜单里
            }
            String reason = u.isReady() ? "" : !u.reason().isEmpty() ? u.reason() : "gui.gdynworld.interact.unavailable";
            var list = e.isDefault ? first : rest;
            com.gaodynasty.gdynworld.api.script.SelectionSpec spec = e.spec;
            int useMask = spec.viewerMask();   // 根节点的 viewers
            com.gaodynasty.gdynworld.api.script.Select optionNode = optionNode(spec);
            int color = e.skill.spec().color();
            if (optionNode != null) {
                // 选项节点：每个选项列成一项（id#选项），名字、说明、颜色、原因都由脚本给
                List<com.gaodynasty.gdynworld.api.script.Select.Option> options;
                try {
                    options = optionNode.optionsFn().apply(provider);
                } catch (Throwable t) {
                    continue;
                }
                for (var o : options) {
                    String why = !reason.isEmpty() ? reason : o.reason();
                    list.add(new com.gaodynasty.gdynworld.internal.building.InteractionInfo(e.key + "#" + o.id(), why,
                            o.color() != 0 ? o.color() : color, useMask, o.name(), o.detail()));
                }
            } else {
                list.add(new com.gaodynasty.gdynworld.internal.building.InteractionInfo(e.key, reason, color, useMask));
            }
        }
    }

    /** 选择树的第一个选项节点（交互菜单按它展开）。 */
    @Nullable
    static com.gaodynasty.gdynworld.api.script.Select optionNode(@Nullable com.gaodynasty.gdynworld.api.script.SelectionSpec spec) {
        if (spec == null) {
            return null;
        }
        for (var n : spec.nodes()) {
            if (n.kind() == com.gaodynasty.gdynworld.api.script.Select.Kind.OPTION && n.optionsFn() != null) {
                return n;
            }
        }
        return null;
    }

    /** 建筑脚本的转换（全部挂着的脚本的并集）。 */
    public static void buildingProcesses(ServerLevel level, BuildingInstance b, com.gaodynasty.gdynworld.api.script.Processes out) {
        ScriptHost h = buildingHost(level, b.id());
        if (h != null) {
            for (ScriptHost.Attached a : h.attached) {
                try {
                    ((BuildingScript) a.script()).processes(b, out);
                } catch (Throwable t) {
                    // 脚本自己的问题：这一份不算
                }
                partProcesses(a, b, out);
            }
        }
    }

    /** 组件声明的转换（ID 带组件名）。 */
    private static void partProcesses(ScriptHost.Attached a, Object owner, com.gaodynasty.gdynworld.api.script.Processes out) {
        for (ScriptInherit.PartRef ref : a.type().processParts) {
            out.engineScope(ref.name());
            try {
                Components.processes(ref.of(a.script()), owner, out);
            } catch (Throwable t) {
                // 组件自己的问题：这一份不算
            } finally {
                out.engineScope("");
            }
        }
    }

    /** 建筑的仓储给不给别人拿（任何一个脚本说不给就不给）。 */
    public static boolean shareStorage(ServerLevel level, BuildingInstance b) {
        ScriptHost h = buildingHost(level, b.id());
        if (h != null) {
            for (ScriptHost.Attached a : h.attached) {
                try {
                    if (!((BuildingScript) a.script()).shareStorage(b)) {
                        return false;
                    }
                } catch (Throwable t) {
                    return false;
                }
            }
        }
        return true;
    }

    /** NPC 脚本的转换。 */
    public static void npcProcesses(GdynNpc npc, com.gaodynasty.gdynworld.api.script.Processes out) {
        ScriptHost h = hostOf(npc);
        if (h != null) {
            for (ScriptHost.Attached a : h.attached) {
                if (!(a.script() instanceof NpcScript script)) continue;
                try {
                    script.processes(npc, out);
                } catch (Throwable t) {
                    // 脚本自己的问题：这一份不算
                }
                partProcesses(a, npc, out);
            }
        }
    }

    /** 这座建筑的脚本给的住户位置（第一个返回了位置的脚本说了算）。 */
    public static List<com.gaodynasty.gdynworld.api.script.Spot> residentSpots(ServerLevel level, BuildingInstance building) {
        ScriptHost h = buildingHost(level, building.id());
        if (h == null) {
            return List.of();
        }
        for (ScriptHost.Attached a : h.attached) {
            try {
                var spots = ((BuildingScript) a.script()).residentSpots(building);
                if (spots != null && !spots.isEmpty()) {
                    return spots;
                }
            } catch (Throwable t) {
                // 脚本自己的问题：不显示
            }
        }
        return List.of();
    }

    @Nullable
    static ScriptHost buildingHost(ServerLevel level, UUID id) {
        Map<UUID, ScriptHost> hosts = BUILDINGS.get(level);
        return hosts != null ? hosts.get(id) : null;
    }

    /** 在下达入住指令和实际入住时检查建筑脚本。 */
    /** 行为树节点包装（{@code @Around("tree:节点ID")} 等）：按这个 NPC 的改写范围（规则 → 维度 → 自己）。 */
    /** 行为树节点的改写点编号（{@code Nodes.id} 建节点时取一次）。 */
    public static int treeSlot(String id) {
        Patches.TREES.add(id);
        return Patches.slot("tree:" + id);
    }

    /** 建筑上的修改点（比如 {@code lordera:production}）：建筑宿主上的改写方拿原对象、返回新对象；没人改返回原对象。 */
    public static Object wrapBuildingTree(ServerLevel level, BuildingInstance b, int slot, Object node) {
        ScriptHost h = buildingHost(level, b.id());
        Hooks.Chain c = h != null ? h.siteChain(slot) : globalSiteChain(slot);
        if (c == null) {
            return node;
        }
        Object out = c.run(0, b, new Object[] {node}, a -> a[0]);
        return out != null ? out : node;
    }

    /** 维度范围的修改点（比如调度策略 {@code lordera:dispatch/policy}）：维度宿主的链（已经含规则脚本，规则在外层）；没有维度宿主就只有规则脚本的。 */
    public static Object wrapLevelTree(ServerLevel level, int slot, Object value) {
        ScriptHost dim = DIM_HOSTS.get(level);
        Hooks.Chain c = dim != null ? dim.siteChain(slot) : globalSiteChain(slot);
        if (c == null) {
            return value;
        }
        Object out = c.run(0, level, new Object[] {value}, a -> a[0]);
        return out != null ? out : value;
    }

    public static com.gaodynasty.gdynworld.internal.npc.ai.Node wrapTreeNode(GdynNpc npc, int slot, com.gaodynasty.gdynworld.internal.npc.ai.Node node) {
        ScriptHost h = hostOf(npc);
        Hooks.Chain c = h != null ? h.siteChain(slot) : globalSiteChain(slot);
        if (c == null) {
            return node;
        }
        Object out = c.run(0, npc, new Object[] {node}, a -> a[0]);
        return out instanceof com.gaodynasty.gdynworld.internal.npc.ai.Node n ? n : node;
    }

    /** NPC 击杀了一个目标：它自己正在冷却的技能记一次，并交给技能的 {@code onKill} 规则（只算发动者自己的击杀）。 */
    public static void onKill(GdynNpc npc, net.minecraft.world.entity.LivingEntity victim) {
        ScriptHost h = hostOf(npc);
        if (h != null) {
            for (ScriptHost.SkillEntry e : List.copyOf(h.skills)) {
                try {
                    e.skill.recordKill(victim);
                } catch (Throwable t) {
                    LOGGER.error("Skill {} failed in onKill", e.key, t);
                }
            }
        }
    }

    /** NPC 现在的技能实例（光环这类外部效果按标签筛、改技能属性用）。 */
    /** 任何活体的技能实例（NPC、玩家、挂了脚本的原版生物）。 */
    /** 实体现在的特征：挂着的脚本的 {@code @Script(tags)} 加上它们组件的 {@code @Part}（只读挂着的、开着的）。 */
    public static Set<String> partIdsOf(net.minecraft.world.entity.LivingEntity entity) {
        ScriptHost h = hostOf(entity);
        if (h == null || h.attached.isEmpty()) return Set.of();
        Set<String> out = new java.util.LinkedHashSet<>();
        for (ScriptHost.Attached a : h.attached) {
            out.addAll(a.type().tags);
            out.addAll(a.type().partIds);
        }
        return out;
    }

    /** 实体身上某种组件的全部实例（按挂载顺序，子类也算）。 */
    public static <T> List<T> partsOf(net.minecraft.world.entity.LivingEntity entity, Class<T> type) {
        ScriptHost h = hostOf(entity);
        if (h == null) return List.of();
        List<T> out = new ArrayList<>(1);
        for (ScriptHost.Attached a : h.attached) {
            for (ScriptInherit.PartRef part : a.type().parts) {
                if (type.isAssignableFrom(part.type())) {
                    Object o = part.of(a.script());
                    if (type.isInstance(o)) out.add(type.cast(o));
                }
            }
        }
        return out;
    }

    public static List<Skill<?>> skillsOf(net.minecraft.world.entity.LivingEntity entity) {
        ScriptHost h = hostOf(entity);
        if (h == null) {
            return List.of();
        }
        List<Skill<?>> out = new ArrayList<>(h.skills.size());
        for (ScriptHost.SkillEntry e : h.skills) {
            out.add(e.skill);
        }
        return out;
    }

    public static List<Skill<?>> npcSkills(GdynNpc npc) {
        ScriptHost h = hostOf(npc);
        if (h == null) {
            return List.of();
        }
        List<Skill<?>> out = new ArrayList<>();
        for (ScriptHost.SkillEntry e : h.skills) {
            out.add(e.skill);
        }
        return out;
    }

    /** 规则脚本里写了某个回调的（按挂载顺序）；没有规则脚本返回空。给配方、标签、掉落用。 */
    static List<com.gaodynasty.gdynworld.api.script.RuleScript> rules(int bit) {
        if (ruleHost == null) {
            return List.of();
        }
        ScriptHost.Attached[] hooked = ruleHost.hook(bit);
        List<com.gaodynasty.gdynworld.api.script.RuleScript> out = new ArrayList<>(hooked.length);
        for (ScriptHost.Attached a : hooked) {
            out.add((com.gaodynasty.gdynworld.api.script.RuleScript) a.script());
        }
        return out;
    }

    /** 界面视图的数据：按顺序问每个规则脚本填。 */
    public static void fillView(String viewId, net.minecraft.server.level.ServerPlayer player, com.gaodynasty.gdynworld.api.script.ViewTarget target,
                                com.gaodynasty.gdynworld.api.script.ViewData out) {
        if (ruleHost == null) {
            return;
        }
        for (ScriptHost.Attached a : ruleHost.attached) {
            try {
                ((com.gaodynasty.gdynworld.api.script.RuleScript) a.script()).view(viewId, player, target, out);
            } catch (Throwable t) {
                ViewNet.logFailure(a.type().name, t);
            }
        }
    }

    /** 界面上点了一个操作：按顺序交给每个规则脚本。 */
    public static void viewAction(String viewId, net.minecraft.server.level.ServerPlayer player, com.gaodynasty.gdynworld.api.script.ViewTarget target,
                                  String action) {
        if (ruleHost == null) {
            return;
        }
        for (ScriptHost.Attached a : ruleHost.attached) {
            try {
                ((com.gaodynasty.gdynworld.api.script.RuleScript) a.script()).viewAction(viewId, player, target, action);
            } catch (Throwable t) {
                ViewNet.logFailure(a.type().name, t);
            }
        }
    }

    /** NPC 死了：规则脚本表决要不要留死亡记录。 */
    public static boolean keepRecord(GdynNpc npc, net.minecraft.world.damagesource.DamageSource source) {
        if (ruleHost == null) {
            return false;
        }
        for (ScriptHost.Attached a : ruleHost.attached) {
            try {
                if (((com.gaodynasty.gdynworld.api.script.RuleScript) a.script()).keepRecord(npc, source)) {
                    return true;
                }
            } catch (Throwable t) {
                LOGGER.error("Rule script {} failed in keepRecord", a.type().name, t);
            }
        }
        return false;
    }

    // ---- 挂载仲裁（动态挂 / 摘脚本） ----

    private static final int MOUNT_SLOT = treeSlot("lordera:script/mount");

    /** 跑挂载仲裁的钩子链（规则 → 维度 → 这个 NPC 的），最里面是 {@code builtin}。 */
    private static void arbitrateMount(com.gaodynasty.gdynworld.api.script.MountEdit e, Runnable builtin) {
        ScriptHost h = hostOf(e.target());
        Hooks.Chain c = h != null ? h.siteChain(MOUNT_SLOT) : globalSiteChain(MOUNT_SLOT);
        if (c == null) {
            builtin.run();
            return;
        }
        try {
            c.run(0, e.target(), new Object[] {e}, a -> {
                builtin.run();
                return null;
            });
        } catch (Throwable t) {
            LOGGER.error("Mount hook failed", t);
            if (!e.rejected()) {
                builtin.run();
            }
        }
    }

    private static final int BODY_HURT_SLOT = treeSlot("lordera:body/hurt");

    /** 打中某一节：跑修改点 {@code tree:lordera:body/hurt}（规则 → 维度 → 这个 NPC 的）。 */
    public static void bodyHurt(com.gaodynasty.gdynworld.api.script.PartHit hit) {
        ScriptHost h = hostOf(hit.npc());
        Hooks.Chain c = h != null ? h.siteChain(BODY_HURT_SLOT) : globalSiteChain(BODY_HURT_SLOT);
        if (c == null) {
            return;
        }
        try {
            c.run(0, hit.npc(), new Object[] {hit}, a -> null);
        } catch (Throwable t) {
            LOGGER.error("Body hurt hook failed", t);
        }
    }

    /** 脚本声明的标签（没有这个脚本是空集）。 */
    public static Set<String> scriptTags(String scriptId) {
        ScriptType t = type(scriptId);
        return t != null ? t.tags : Set.of();
    }

    public static List<com.gaodynasty.gdynworld.api.script.Column> scriptColumns(String id) {
        var t = type(id);
        return t == null || t.definition == null ? List.of() : t.definition.columns();
    }

    /** NPC 开着的、带这个标签的挂载。 */
    public static List<AttachmentList.Rec> mountsWithTag(LivingEntity npc, String tag) {
        List<AttachmentList.Rec> out = new ArrayList<>();
        for (AttachmentList.Rec rec : listOf(npc).recs()) {
            ScriptType t = type(rec.script);
            if (rec.on && t != null && t.tags.contains(tag)) {
                out.add(rec);
            }
        }
        return out;
    }

    /** 动态启用已经存在的常驻挂载。 */
    public static boolean mount(LivingEntity npc, AttachmentList.Rec rec, @Nullable Object source) {
        return !arbitrateEnable(npc, rec.script, -1, source).rejected() && enableInstance(npc, rec);
    }

    /** Resolve the current generation by ID, including when a caller holds an old definition. */
    @Nullable
    public static AttachmentList.Rec mount(LivingEntity entity, String id, @Nullable Object source) {
        var server = entity.getServer();
        var type = type(id);
        if (server == null || type == null || type.definition == null || !layerOf(entity).accepts(type.kind)) return null;
        if (arbitrateEnable(entity, id, -1, source).rejected()) return null;
        var list = listOf(entity);
        var existing = type.multi ? null : list.find(id);
        var rec = existing == null ? list.add(server, id, type.multi) : existing;
        boolean wasOn = rec.on;
        if (enableInstance(entity, rec)) return rec;
        if (existing == null) list.remove(rec.id);
        else rec.on = wasOn;
        return null;
    }

    static com.gaodynasty.gdynworld.api.script.MountEdit arbitrateEnable(LivingEntity npc, String scriptId, int ticks, @Nullable Object source) {
        ScriptType type = type(scriptId);
        var edit = new com.gaodynasty.gdynworld.api.script.MountEdit(com.gaodynasty.gdynworld.api.script.MountEdit.Op.ENABLE,
                npc, scriptId, type != null ? type.tags : Set.of(), ticks, source);
        arbitrateMount(edit, () -> cancelOut(npc, edit, type));
        return edit;
    }

    /** 动态关掉 / 摘掉一份（经过仲裁）。 */
    public static boolean unmount(LivingEntity npc, AttachmentList.Rec rec, boolean remove, @Nullable Object source) {
        var e = new com.gaodynasty.gdynworld.api.script.MountEdit(com.gaodynasty.gdynworld.api.script.MountEdit.Op.DISABLE, npc, rec.script,
                scriptTags(rec.script), -1, source);
        arbitrateMount(e, () -> {});
        if (e.rejected()) {
            return false;
        }
        if (rec.state.getBoolean(ScriptEffects.TEMPORARY)) {
            ScriptEffects.drop(npc, rec);   // 效果带来的：连效果一起去掉（关掉也是去掉）
            return true;
        }
        disableInstance(npc, rec);
        if (remove) {
            listOf(npc).remove(rec.id);
        }
        return true;
    }

    /**
     * 内置规则：{@code @Script(cancels)} 的抵消。新来的声明抵消某个标签、或者已挂着的声明抵消新来的标签：已挂着的那份摘掉，
     * 这次挂载也不生效（{@code fail.gdynworld.cancelled_out}）。同一个脚本（刷新时长）不算。
     */
    private static void cancelOut(LivingEntity npc, com.gaodynasty.gdynworld.api.script.MountEdit e, @Nullable ScriptType incoming) {
        if (incoming == null || e.rejected()) {
            return;
        }
        boolean cancelled = false;
        for (AttachmentList.Rec rec : List.copyOf(listOf(npc).recs())) {
            ScriptType t = type(rec.script);
            if (!rec.on || t == null || rec.script.equals(e.script())) {
                continue;
            }
            if (!java.util.Collections.disjoint(incoming.cancels, t.tags) || !java.util.Collections.disjoint(t.cancels, incoming.tags)) {
                ScriptEffects.drop(npc, rec);
                cancelled = true;
            }
        }
        if (cancelled) {
            e.reject("fail.gdynworld.cancelled_out");
        }
    }

    /** 仲裁的修改点：往行为树根下面加、撤、挪节点之前（{@code @Before / @Around("tree:lordera:tree/edit")}，参数是 {@code Edit}）。 */
    private static final int EDIT_SLOT = treeSlot("lordera:tree/edit");

    /** 跑修改点上的钩子链（NPC：规则 → 维度 → 它自己的；别的执行者：规则脚本的），最里面是内置规则。 */
    static void arbitrate(com.gaodynasty.gdynworld.internal.exec.Edit e, Runnable builtin) {
        ScriptHost h = e.actor() instanceof GdynNpc npc ? hostOf(npc) : null;
        Hooks.Chain c = h != null ? h.siteChain(EDIT_SLOT) : globalSiteChain(EDIT_SLOT);
        if (c == null) {
            builtin.run();
            return;
        }
        try {
            c.run(0, e.actor(), new Object[] {e}, a -> {
                builtin.run();
                return null;
            });
        } catch (Throwable t) {
            LOGGER.error("Edit hook failed", t);
            if (!e.rejected()) {
                builtin.run();   // 钩子出错：至少按内置规则裁决
            }
        }
    }

    private static final Map<Class<?>, Boolean> OVERRIDES_MATCHES = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 这座建筑的完整度格位得分回调：挂着的建筑脚本里有重写 {@code matches} 的就用它（第一个），没有返回 null（用默认匹配）。
     * 装卸、重载时宿主重建，自然换成新的。
     */
    @Nullable
    public static com.gaodynasty.gdynworld.internal.building.Blueprints.CellScore cellScore(ServerLevel level, BuildingInstance b) {
        ScriptHost h = buildingHost(level, b.id());
        if (h == null) {
            return null;
        }
        for (ScriptHost.Attached a : h.attached) {
            if (!(a.script() instanceof BuildingScript s)) {
                continue;
            }
            boolean overrides = OVERRIDES_MATCHES.computeIfAbsent(s.getClass(), c -> {
                try {
                    return c.getMethod("matches", BuildingInstance.class, net.minecraft.core.BlockPos.class,
                            net.minecraft.world.level.block.state.BlockState.class, net.minecraft.world.level.block.state.BlockState.class)
                            .getDeclaringClass() != BuildingScript.class;
                } catch (NoSuchMethodException e) {
                    return false;
                }
            });
            if (overrides) {
                return (pos, expected, current) -> {
                    try {
                        return s.matches(b, pos, expected, current);
                    } catch (Throwable t) {
                        return com.gaodynasty.gdynworld.internal.building.Dyeables.matches(current, expected) ? 1 : 0;
                    }
                };
            }
        }
        return null;
    }

    /** 这座建筑挂着的建筑脚本（升级、形状这类按脚本问的）。 */
    /** 建筑挂着的技能（效果）对象：生产效果的进度这类给界面视图读。 */
    public static List<Skill<?>> buildingSkills(ServerLevel level, BuildingInstance b) {
        ScriptHost h = buildingHost(level, b.id());
        if (h == null) {
            return List.of();
        }
        List<Skill<?>> out = new ArrayList<>();
        for (ScriptHost.SkillEntry e : h.skills) {
            out.add(e.skill);
        }
        return out;
    }

    public static List<BuildingScript> buildingScripts(ServerLevel level, BuildingInstance b) {
        ScriptHost h = buildingHost(level, b.id());
        if (h == null) {
            return List.of();
        }
        List<BuildingScript> out = new ArrayList<>();
        for (ScriptHost.Attached a : h.attached) {
            if (a.script() instanceof BuildingScript s) {
                out.add(s);
            }
        }
        return out;
    }

    /** 建造资格（规则脚本，有一个说不行就不行）。 */
    public static com.gaodynasty.gdynworld.api.script.Usable buildable(net.minecraft.server.level.ServerPlayer player,
                                                                      com.gaodynasty.gdynworld.internal.building.BuildingType type) {
        if (ruleHost == null) {
            return com.gaodynasty.gdynworld.api.script.Usable.READY;
        }
        for (ScriptHost.Attached a : ruleHost.attached) {
            try {
                var u = ((com.gaodynasty.gdynworld.api.script.RuleScript) a.script()).buildable(player, type);
                if (u != null && !u.isReady()) {
                    return u;
                }
            } catch (Throwable t) {
                LOGGER.error("Rule script {} failed in buildable", a.type().name, t);
            }
        }
        return com.gaodynasty.gdynworld.api.script.Usable.READY;
    }

    /** 解锁查询（规则脚本，有一个说解锁就算）。 */
    public static boolean unlocked(String side, String id) {
        if (ruleHost == null) {
            return false;
        }
        for (ScriptHost.Attached a : ruleHost.attached) {
            try {
                if (((com.gaodynasty.gdynworld.api.script.RuleScript) a.script()).unlocked(side, id)) {
                    return true;
                }
            } catch (Throwable t) {
                LOGGER.error("Rule script {} failed in unlocked", a.type().name, t);
            }
        }
        return false;
    }

    /** NPC 的脚本接不接这种调度的活（有一个说不接就不接）。 */
    public static boolean acceptsJob(GdynNpc npc, com.gaodynasty.gdynworld.api.script.Res res,
                                     com.gaodynasty.gdynworld.api.script.Channel channel) {
        ScriptHost h = hostOf(npc);
        if (h != null) {
            for (ScriptHost.Attached a : h.attached) {
                try {
                    if (a.script() instanceof NpcScript script && !script.acceptsJob(npc, res, channel)) {
                        return false;
                    }
                } catch (Throwable t) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 哪一方能住进来（所有脚本里最宽的，没脚本就是只有自己这一方）。 */
    public static com.gaodynasty.gdynworld.api.script.Use residentUse(ServerLevel level, BuildingInstance building) {
        com.gaodynasty.gdynworld.api.script.Use use = com.gaodynasty.gdynworld.api.script.Use.SELF;
        ScriptHost h = buildingHost(level, building.id());
        if (h != null) {
            for (ScriptHost.Attached a : h.attached) {
                try {
                    use = com.gaodynasty.gdynworld.api.script.Use.wider(use, ((BuildingScript) a.script()).residents(building));
                } catch (Throwable t) {
                    // 脚本自己的问题：按默认
                }
            }
        }
        return use;
    }

    /** 能不能被袭扰（任何一个脚本说不行就不行）。 */
    public static boolean harassable(ServerLevel level, BuildingInstance building) {
        ScriptHost h = buildingHost(level, building.id());
        if (h != null) {
            for (ScriptHost.Attached a : h.attached) {
                try {
                    if (!((BuildingScript) a.script()).harassable(building)) {
                        return false;
                    }
                } catch (Throwable t) {
                    return false;
                }
            }
        }
        return true;
    }

    public static boolean canResidentEnter(ServerLevel level, BuildingInstance building, GdynNpc npc) {
        List<String> names = ScriptAssignments.get(level.getServer()).scripts(building.typeId());
        if (names.isEmpty()) {
            return true;
        }
        ScriptHost host = ensureBuildingHost(level, building, names, BUILDINGS.computeIfAbsent(level, l -> new HashMap<>()));
        for (ScriptHost.Attached attachment : host.attached) {
            try {
                if (!((BuildingScript) attachment.script()).canResidentEnter(level, building, npc)) {
                    return false;
                }
            } catch (Throwable e) {
                LOGGER.error("Script {} failed its resident admission check", attachment.type().name, e);
                return false;
            }
        }
        return true;
    }

    @Nullable
    private static ScriptHost ensureBuildingHost(ServerLevel level, BuildingInstance building,
                                                List<String> names, Map<UUID, ScriptHost> hosts) {
        ScriptHost host = hosts.get(building.id());
        if (host != null && (host.generation != generation || !names.equals(BUILT_FROM.get(host)))) {
            detach(host);
            hosts.remove(building.id());
            host = null;
        }
        if (host == null) {
            // 建筑类型配的脚本 + 默认启用的建筑脚本（core:BuildingBasics 等）同步到这座建筑的挂载列表（留下的保留参数和冷却）
            building.attachments().setScripts(level.getServer(), buildingIds(names));
            host = build(building, level, building.attachments(), ScriptType.Kind.BUILDING);
            BUILT_FROM.put(host, List.copyOf(names));
            host.lastFunctional = building.functional() && !building.demolishing();
            hosts.put(building.id(), host);
        }
        return host;
    }

    private static List<String> buildingIds(List<String> names) {
        List<String> ids = new ArrayList<>(names.stream().map(ScriptRuntime::idOf).toList());
        for (ScriptType t : types.values()) {
            if (t.kind == ScriptType.Kind.BUILDING && t.defaultOn && !ids.contains(t.id)) ids.add(t.id);
        }
        return ids;
    }

    /** 每秒检查建筑，创建或重建脚本宿主、清理已移除建筑的宿主，并触发 onWorking 或 onBroken。 */
    private static void scanBuildings(ServerLevel level) {
        ScriptAssignments assignments = ScriptAssignments.get(level.getServer());
        Map<UUID, ScriptHost> hosts = BUILDINGS.computeIfAbsent(level, l -> new HashMap<>());
        BuildingManager manager = BuildingManager.get(level);
        hosts.entrySet().removeIf(e -> {
            if (manager.get(e.getKey()) == null) {
                detach(e.getValue());
                return true;
            }
            return false;
        });
        for (BuildingInstance b : manager.all()) {
            ScriptHost h = ensureBuildingHost(level, b, assignments.scripts(b.typeId()), hosts);
            if (h == null) {
                continue;
            }
            boolean working = b.functional() && !b.demolishing();
            if (working != h.lastFunctional) {
                h.lastFunctional = working;
                ScriptHost host = h;
                call(h, working ? ScriptType.WORKING : ScriptType.BROKEN, a -> {
                    if (working) {
                        ((BuildingScript) a.script()).onWorking(level, b);
                    } else {
                        ((BuildingScript) a.script()).onBroken(level, b);
                    }
                });
            }
        }
    }

    // ---- 技能 ----

    /** 被动技能到点时：能放就马上放（无目标）。放了返回 true。 */
    /**
     * 被动技能自己触发。NPC 的：听令时不触发（除非 {@code whileObeying}，比如再生）；返回任务的是一个自主的决定，
     * 按普通优先级（{@code Urgency.NORMAL}）和手上的事比，不够急就这次不放。要别的急迫程度，技能自己在 {@code task} 里
     * {@code Autonomy.propose(npc, 急迫程度, 节点)} 并返回 null。
     */
    static boolean use(ScriptHost host, ScriptHost.SkillEntry entry) {
        if (host.owner instanceof GdynNpc npc && npc.obeying() && !entry.whileObeying) {
            return false;
        }
        if (host.owner instanceof BuildingInstance && entry.inFlight > 0) {
            return false;   // 上一次还没做完
        }
        SkillTargetHolder none = SkillTargetHolder.none(host);
        if (blockReason(host, entry, none.target) != null) {
            return false;
        }
        if (host.owner instanceof BuildingInstance b) {
            return castBuilding(host, entry, b, none.target, true, com.gaodynasty.gdynworld.api.script.Command.autonomy()) && !entry.broken;
        }
        var task = beginAny(host, entry, host.owner, none.target, true);
        if (task != null && host.owner instanceof LivingEntity e) {   // NPC、玩家、原版生物：按自主任务交给它自己的执行器
            autonomous(e, task, com.gaodynasty.gdynworld.api.script.Urgency.NORMAL.priority);
        }
        return !entry.broken;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void autonomous(LivingEntity e, com.gaodynasty.gdynworld.internal.exec.Behavior task, int priority) {
        submit(com.gaodynasty.gdynworld.internal.exec.Execs.of(e), task, e instanceof GdynNpc ? Node.of(task) : task,
                com.gaodynasty.gdynworld.api.script.Command.autonomy(), priority);
    }

    /** 把技能返回的树 {@code task}（{@code node} 是交给执行器的那一份）放进执行器；没被接受、怎么结束都释放「正在施放」。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean submit(@Nullable com.gaodynasty.gdynworld.internal.exec.Executor ex, com.gaodynasty.gdynworld.internal.exec.Behavior task,
                                  com.gaodynasty.gdynworld.internal.exec.Behavior node, com.gaodynasty.gdynworld.api.script.Command from, int priority) {
        var pending = task instanceof Committing<?> c ? c : null;
        boolean submitted = false;
        try {
            if (ex == null) return false;
            var branch = com.gaodynasty.gdynworld.internal.exec.Branch.of(node).origin(from).priority(priority);
            if (pending != null) branch.onEnd(pending::release);
            submitted = ex.submit(branch);
            return submitted;
        } finally {
            if (!submitted && pending != null) pending.release();
        }
    }

    /** 建筑放技能：马上生效的当场做完；返回节点的交给建筑自己的执行器推进（自主的按普通优先级）。没被接受返回 false。 */
    static boolean castBuilding(ScriptHost host, ScriptHost.SkillEntry entry, BuildingInstance b, com.gaodynasty.gdynworld.api.script.SkillTarget target,
                                boolean charge, com.gaodynasty.gdynworld.api.script.Command from) {
        var task = beginAny(host, entry, b, target, charge);
        return task == null || submit(b.exec(), task, task, from, from.source() == com.gaodynasty.gdynworld.api.script.Command.Source.AUTONOMY
                ? com.gaodynasty.gdynworld.api.script.Urgency.NORMAL.priority : com.gaodynasty.gdynworld.api.script.Autonomy.ORDER);
    }

    /** 无目标时的「目标」：所属者自己的位置。 */
    record SkillTargetHolder(com.gaodynasty.gdynworld.api.script.SkillTarget target) {
        static SkillTargetHolder none(ScriptHost host) {
            net.minecraft.world.phys.Vec3 at = host.owner instanceof LivingEntity e ? e.position()
                    : host.owner instanceof BuildingInstance b ? net.minecraft.world.phys.Vec3.atCenterOf(b.bounds().getCenter())
                    : net.minecraft.world.phys.Vec3.ZERO;
            return new SkillTargetHolder(com.gaodynasty.gdynworld.api.script.SkillTarget.none(at));
        }
    }

    /**
     * 现在不能放的原因（语言键），能放返回 null：坏了、冷却中、法力不够、条件不满足、目标不对。
     */
    @Nullable
    static String blockReason(ScriptHost host, ScriptHost.SkillEntry entry, com.gaodynasty.gdynworld.api.script.SkillTarget target) {
        var result = admission(host, entry, false);
        return result.isReady() ? null : result.reason().isEmpty() ? "gui.gdynworld.skill.unavailable" : result.reason();
    }

    static com.gaodynasty.gdynworld.api.script.Usable admission(ScriptHost host, ScriptHost.SkillEntry entry, boolean ignoreCooldown) {
        if (entry.broken || !host.alive) {
            return com.gaodynasty.gdynworld.api.script.Usable.disabled("gui.gdynworld.skill.broken");
        }
        Skill<Object> skill = entry.skill;
        try {
            var result = entry.spec.checkOwner(host.owner);
            if (result.isHidden()) {
                return result;
            }
            if (!ignoreCooldown && !skill.isReady()) {
                return com.gaodynasty.gdynworld.api.script.Usable.disabled("gui.gdynworld.skill.cooling");
            }
            String shortfall = costShortfall(host, skill);
            return shortfall == null ? result : com.gaodynasty.gdynworld.api.script.Usable.disabled(shortfall);
        } catch (Throwable t) {
            LOGGER.error("Skill {} failed its check and is now off for this attachment", entry.key, t);
            entry.broken = true;
            return com.gaodynasty.gdynworld.api.script.Usable.disabled("gui.gdynworld.skill.broken");
        }
    }

    /**
     * 放出来：技能返回任务的，返回包了一层的任务（成功结束时才扣冷却和法力）；否则马上执行并扣，返回 null。
     * 调用前先用 {@link #blockReason} 检查。{@code owner} 是实际放的人（根节点放进来、自己没有这个技能的人借用别人那份技能放，{@code charge = false} 不扣消耗、不进冷却）。
     */
    @Nullable
    static Node begin(ScriptHost host, ScriptHost.SkillEntry entry, Object owner, com.gaodynasty.gdynworld.api.script.SkillTarget target,
                         boolean charge) {
        @SuppressWarnings("unchecked")
        var b = (com.gaodynasty.gdynworld.internal.exec.Behavior<GdynNpc>) beginAny(host, entry, owner, target, charge);
        return b != null ? Node.of(b) : null;
    }

    /**
     * 同上，任何执行者（NPC、玩家、原版生物）：返回包了一层的行为树（成功结束才扣消耗、进冷却），马上生效的当场扣、返回 null。
     */
    @Nullable
    static com.gaodynasty.gdynworld.internal.exec.Behavior<?> beginAny(ScriptHost host, ScriptHost.SkillEntry entry, Object owner,
                                                                      com.gaodynasty.gdynworld.api.script.SkillTarget target, boolean charge) {
        Skill<Object> skill = entry.skill;
        try {
            com.gaodynasty.gdynworld.api.script.SkillTarget mine = target.withActor(owner);   // 执行者也在参数里
            com.gaodynasty.gdynworld.api.script.Damage.pushContext(skill.spec().tagSet());   // 马上生效的技能当场打出的伤害
            Object raw;
            try {
                raw = skill.task(mine);
            } finally {
                com.gaodynasty.gdynworld.api.script.Damage.popContext();
            }
            if (raw != null) {
                @SuppressWarnings("unchecked")
                var task = (com.gaodynasty.gdynworld.internal.exec.Behavior<Object>) raw;
                return new Committing<>(task, host, entry, charge);
            }
            if (charge) {
                commit(host, entry);
            }
        } catch (Throwable t) {
            LOGGER.error("Skill {} failed and is now off for this attachment", entry.key, t);
            entry.broken = true;
        }
        return null;
    }

    // Item registry is frozen during gameplay. Restrict keys to the current script generation.
    private static final java.util.Map<String, net.minecraft.world.item.Item> COST_ITEMS =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static net.minecraft.world.item.Item costItem(String key) {
        var item = COST_ITEMS.get(key);
        if (item != null) return item;
        var id = net.minecraft.resources.ResourceLocation.tryParse(key.substring(Skill.ITEM.length()));
        item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id);
        if (item != null && COST_ITEMS.size() < 4096) COST_ITEMS.put(key, item);
        return item;
    }

    /**
     * 消耗够不够：不够返回原因（语言键）。三种来源：NPC 的数据列、发动者的物品（NPC 背包 / 建筑仓储）、建筑库存。
     * 先全部检查，{@link #payCosts} 再一起扣，不会只扣一部分。
     */
    @Nullable
    static String costShortfall(ScriptHost host, Skill<?> skill) {
        for (var e : skill.spec().costs().entrySet()) {
            double have = available(host, e.getKey());
            if (Double.isNaN(have)) {
                return "gui.gdynworld.skill.cost_unavailable";   // 没装注册这一列的附属，或者这种发动者没有这种来源
            }
            if (have < e.getValue()) {
                return "gui.gdynworld.skill.cost_short";
            }
        }
        return null;
    }

    /** 发动者现在有多少（NaN = 这种发动者没有这种来源）。 */
    private static double available(ScriptHost host, String key) {
        if (key.startsWith(Skill.ITEM)) {
            var item = costItem(key);
            if (host.owner instanceof GdynNpc npc) {
                long n = 0;
                for (int i = 0; i < npc.backpack().getSlots(); i++) {
                    var s = npc.backpack().getStackInSlot(i);
                    if (s.is(item)) {
                        n += s.getCount();
                    }
                }
                return n;
            }
            if (host.owner instanceof net.minecraft.server.level.ServerPlayer p) {   // 玩家：背包（创造模式不缺）
                return p.getAbilities().instabuild ? Double.MAX_VALUE
                        : p.getInventory().clearOrCountMatchingItems(s -> s.is(item), 0, p.inventoryMenu.getCraftSlots());
            }
            return host.owner instanceof BuildingInstance b
                    ? com.gaodynasty.gdynworld.internal.economy.Stock.amount(host.level, b, com.gaodynasty.gdynworld.api.script.Res.item(item)) : Double.NaN;
        }
        if (key.startsWith(Skill.STOCK)) {
            var res = com.gaodynasty.gdynworld.api.script.Res.parse(key.substring(Skill.STOCK.length()));
            return host.owner instanceof BuildingInstance b && res != null
                    ? com.gaodynasty.gdynworld.internal.economy.Stock.amount(host.level, b, res) : Double.NaN;
        }
        if (!(host.owner instanceof GdynNpc npc)) {
            return Double.NaN;
        }
        var c = com.gaodynasty.gdynworld.internal.npc.data.NpcTable.column(key);
        return c instanceof com.gaodynasty.gdynworld.api.script.Column.Floats f ? f.get(npc)
                : c instanceof com.gaodynasty.gdynworld.api.script.Column.Ints i ? i.get(npc) : Double.NaN;
    }

    /** 一起扣（先确认都够）。 */
    static void payCosts(ScriptHost host, Skill<?> skill) {
        if (skill.spec().costs().isEmpty() || costShortfall(host, skill) != null) {
            return;
        }
        for (var e : skill.spec().costs().entrySet()) {
            String key = e.getKey();
            long whole = (long) Math.ceil(e.getValue());
            if (key.startsWith(Skill.ITEM)) {
                var item = costItem(key);
                if (host.owner instanceof GdynNpc npc) {
                    long left = whole;
                    for (int i = 0; i < npc.backpack().getSlots() && left > 0; i++) {
                        if (npc.backpack().getStackInSlot(i).is(item)) {
                            left -= npc.backpack().extractItem(i, (int) Math.min(left, Integer.MAX_VALUE), false).getCount();
                        }
                    }
                } else if (host.owner instanceof net.minecraft.server.level.ServerPlayer p) {
                    if (!p.getAbilities().instabuild) {   // 原版的扣法（创造模式不扣）
                        p.getInventory().clearOrCountMatchingItems(st -> st.is(item), (int) Math.min(whole, Integer.MAX_VALUE), p.inventoryMenu.getCraftSlots());
                    }
                } else if (host.owner instanceof BuildingInstance b) {
                    com.gaodynasty.gdynworld.internal.economy.Stock.extract(host.level, b, com.gaodynasty.gdynworld.api.script.Res.item(item), whole, false);
                }
            } else if (key.startsWith(Skill.STOCK)) {
                var res = com.gaodynasty.gdynworld.api.script.Res.parse(key.substring(Skill.STOCK.length()));
                if (host.owner instanceof BuildingInstance b && res != null) {
                    com.gaodynasty.gdynworld.internal.economy.Stock.extract(host.level, b, res, whole, false);
                }
            } else if (host.owner instanceof GdynNpc npc) {
                var c = com.gaodynasty.gdynworld.internal.npc.data.NpcTable.column(key);
                if (c instanceof com.gaodynasty.gdynworld.api.script.Column.Floats f) {
                    f.set(npc, (float) (f.get(npc) - e.getValue()));
                } else if (c instanceof com.gaodynasty.gdynworld.api.script.Column.Ints i) {
                    i.set(npc, (int) Math.round(i.get(npc) - e.getValue()));
                }
            }
        }
    }

    /** 扣消耗、开始冷却（技能真正生效时）。 */
    static void commit(ScriptHost host, ScriptHost.SkillEntry entry) {
        payCosts(host, entry.skill);
        entry.skill.startCooldown();
        com.gaodynasty.gdynworld.api.script.Skills.fireUsed(host.owner, entry.skill);
        if (host.owner instanceof net.minecraft.server.level.ServerPlayer p) {
            PlayerSkills.sync(p);   // 玩家的技能栏马上变冷却
        }
        // 「放出来了」：播技能的生效效果（默认施法者脚下两圈扩散的菱形）。纯被动的定时效果不播。
        String fx = entry.skill.spec().castFx();
        if ((!entry.skill.spec().passive() || entry.manual) && !fx.isEmpty()) {
            int color = entry.skill.spec().color() != 0 ? entry.skill.spec().color() : CastTask.DEFAULT_COLOR;
            if (host.owner instanceof GdynNpc npc) {
                com.gaodynasty.gdynworld.internal.fx.FxLibrary.playOn(npc, fx, color);
            } else if (host.owner instanceof BuildingInstance b) {
                com.gaodynasty.gdynworld.internal.fx.FxLibrary.playAt(host.level,
                        net.minecraft.world.phys.Vec3.atBottomCenterOf(b.bounds().getCenter()).with(net.minecraft.core.Direction.Axis.Y, b.bounds().maxY() + 1), fx, color);
            }
        }
    }

    // ---- 直接调用效果（调度器、任务里套任务、世界脚本；不走选择树） ----

    /**
     * 这个 NPC 的某个效果包成任务：不走选择树、不查阵营权限。{@code charge} 时照常检查冷却和消耗，成功才扣；否则都不管。
     * 没有这个效果、或者效果坏了返回 null。
     */
    @Nullable
    public static Node effectTask(GdynNpc npc, String key, com.gaodynasty.gdynworld.api.script.SkillTarget target, boolean charge) {
        ScriptHost host = hostOf(npc);
        ScriptHost.SkillEntry e = host != null ? ScriptNet.entry(host, key) : null;
        if (e == null || e.broken) {
            return null;
        }
        return new CastTask(host, e, ScriptNet.withMode(target, e, target.mode()), charge);
    }

    /** 建筑的某个效果当场放，要做一会儿的排进它的命令区。不行返回原因（语言键），放了返回 null。 */
    @Nullable
    public static String effectCast(ServerLevel level, BuildingInstance b, String key, com.gaodynasty.gdynworld.api.script.SkillTarget target,
                                    boolean charge) {
        ScriptHost host = buildingHost(level, b.id());
        ScriptHost.SkillEntry e = host != null ? ScriptNet.entry(host, key) : null;
        if (e == null) {
            return "fail.gdynworld.skill.missing";
        }
        if (charge) {
            String why = blockReason(host, e, target);
            if (why != null) {
                return why;
            }
        } else if (e.broken || !host.alive) {
            return "gui.gdynworld.skill.broken";
        }
        return castBuilding(host, e, b, ScriptNet.withMode(target, e, target.mode()), charge,
                com.gaodynasty.gdynworld.api.script.Command.script(com.gaodynasty.gdynworld.api.script.Command.Enqueue.APPEND)) ? null : "fail.gdynworld.busy";
    }

    // ---- 每刻更新 ----

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || com.gaodynasty.gdynworld.internal.npc.NpcClock.paused()) {   // OP 暂停了 NPC 时间
            return;
        }
        ActiveSet<ScriptHost> tickers = TICKERS.get(level);
        if (tickers != null && tickers.size() != 0) tickers.forEach(ScriptRuntime::tickBuilding);
        if (!BODY_WAITING.isEmpty() && generation > 0) attachBodies();
        processWakes(level);   // 区块脚本：有动静的区块
        PriorityQueue<Due> queue = QUEUE.get(level);
        if (queue != null) {
            long now = level.getGameTime();
            while (!queue.isEmpty() && queue.peek().at() <= now) {
                Due due = queue.poll();
                if (!due.host().alive || due.entry().broken) {
                    continue;
                }
                use(due.host(), due.entry());
                long next = now + Math.max(1, due.entry().skill.spec().interval());
                due.entry().nextFire = next;
                queue.add(new Due(next, due.host(), due.entry()));
            }
        }
        level.getProfiler().push("lordera:script_updates");   // 服务端性能采样
        UpdateScheduler.tick(level, types);
        level.getProfiler().pop();
        if (level.getGameTime() % BUILDING_SCAN_INTERVAL == 0) {
            scanBuildings(level);
        }
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        var prewarm = PREWARM;
        if ((prewarm == null || prewarm.isDone()) && !com.gaodynasty.gdynworld.internal.testing.TestMode.ON && server.getTickCount() % WATCH_INTERVAL == 0 && WATCH.changed()) {   // 预编译完成后再监听目录变化，避免与 prewarm 竞态
            long stamp = ScriptFiles.stamp(com.gaodynasty.gdynworld.internal.pack.Packs.SERVER_SCRIPTS, false);
            if (stamp != lastStamp) {
                ScriptImports.prepare(server, List.of(), () -> reload(server));
            }
        }
        ScriptNet.tick(server);
    }

    // ---- 玩家、原版和模组生物的脚本（NPC 用自己的存储，建宿主走同一个 build） ----

    /** 有宿主的非 NPC 实体（玩家、原版和模组生物），重载时按它重建。 */
    private static final Set<LivingEntity> LIVING_HOSTED = java.util.Collections.newSetFromMap(new WeakHashMap<>());

    /** 实体在哪一层：NPC、玩家、原版 Mob、其余活体。 */
    static ScriptType.Kind layerOf(LivingEntity e) {
        return e instanceof GdynNpc ? ScriptType.Kind.NPC : e instanceof net.minecraft.world.entity.player.Player ? ScriptType.Kind.PLAYER
                : e instanceof net.minecraft.world.entity.Mob ? ScriptType.Kind.MOB : ScriptType.Kind.LIVING;
    }

    /** 实体的挂载列表（没有就建一个空的）。 */
    public static AttachmentList listOf(LivingEntity e) {
        if (e instanceof GdynNpc npc) {
            return npc.attachments();
        }
        ScriptCarrier c = (ScriptCarrier) e;
        AttachmentList list = c.lordera$list();
        if (list == null) {
            list = new AttachmentList();
            c.lordera$setList(list);
        }
        return list;
    }

    /** 实体现在的宿主（没建、过期了是 null）。 */
    @Nullable
    public static ScriptHost hostOf(LivingEntity e) {
        if (e instanceof GdynNpc npc) {
            return hostOf(npc);
        }
        return ((ScriptCarrier) e).lordera$host() instanceof ScriptHost h && h.alive && h.generation == generation ? h : null;
    }

    /** 回调表：NPC 合上规则、维度的钩子；别的实体只有自己挂的（没挂脚本的原版生物零开销）。 */
    private static void setChains(LivingEntity e, ScriptHost host) {
        ModelSync.refresh(e, host);
        if (e instanceof GdynNpc npc) {
            npc.hooks(Hooks.table(java.util.Arrays.asList(ruleHost, DIM_HOSTS.get(host.level), host)));
        } else {
            ((ScriptCarrier) e).lordera$setHooks(Hooks.table(List.of(host)));
        }
    }

    /** 这一层有没有会自动挂上的默认脚本。 */
    private static boolean hasDefaults(ScriptType.Kind layer) {
        for (ScriptType t : types.values()) {
            if (t.defaultOn && layer.defaults(t.kind)) {
                return true;
            }
        }
        return false;
    }

    /** 玩家、原版和模组生物：需要时建宿主（列表空、这一层又没有默认脚本时不建，实体零开销）。 */
    @Nullable
    public static ScriptHost livingHost(LivingEntity e) {
        if (e instanceof GdynNpc npc) {
            tickNpc(npc);
            return hostOf(npc);
        }
        ScriptHost host = hostOf(e);
        if (host != null || !(e.level() instanceof ServerLevel level) || generation == 0 || e.isRemoved()) {
            return host;
        }
        detachLiving(e);
        ScriptType.Kind layer = layerOf(e);
        AttachmentList existing = ((ScriptCarrier) e).lordera$list();
        if ((existing == null || existing.isEmpty()) && !hasDefaults(layer)) {
            return null;
        }
        AttachmentList list = listOf(e);
        host = build(e, level, list, layer);
        ((ScriptCarrier) e).lordera$setHost(host);
        setChains(e, host);
        LIVING_HOSTED.add(e);
        return host;
    }

    /** 卸下玩家、原版和模组生物的宿主（离开世界、重载）。挂载列表留着，跟着存档。 */
    public static void detachLiving(LivingEntity e) {
        if (e instanceof GdynNpc npc) {
            detachNpc(npc);
            return;
        }
        ScriptCarrier c = (ScriptCarrier) e;
        c.lordera$setHooks(null);
        if (c.lordera$host() instanceof ScriptHost h) {
            detach(h);
        }
        c.lordera$setHost(null);
        LIVING_HOSTED.remove(e);
    }

    /** 兼容旧调用点的名字：玩家的宿主。 */
    @Nullable
    static ScriptHost playerHost(ServerPlayer player) {
        return livingHost(player);
    }

    /** 编辑器：这个实体挂着的脚本（名字）。 */
    public static List<String> scriptNames(LivingEntity e) {
        return namesOf(listOf(e).scripts());
    }

    /** 玩家技能（按挂载顺序，跳过坏了的、不上技能栏的）。 */
    static List<ScriptHost.SkillEntry> playerSkills(ServerPlayer player) {
        ScriptHost host = livingHost(player);
        List<ScriptHost.SkillEntry> out = new ArrayList<>();
        if (host != null) {
            for (ScriptHost.SkillEntry e : host.skills) {
                if (e.button && !e.broken) {
                    out.add(e);
                }
            }
        }
        return out;
    }

    @SubscribeEvent
    static void onLivingJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof LivingEntity e && !(e instanceof GdynNpc)
                && (e instanceof ServerPlayer || ((ScriptCarrier) e).lordera$list() != null)) {   // 没挂过脚本的原版生物直接跳过
            livingHost(e);
        }
    }

    @SubscribeEvent
    static void onLivingLeave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof LivingEntity e && !(e instanceof GdynNpc)) {
            detachLiving(e);
        }
    }

    /** 死亡重生、从末地回来：新的玩家对象，挂载列表（带冷却、参数）抄过去。 */
    @SubscribeEvent
    static void onPlayerClone(net.neoforged.neoforge.event.entity.player.PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer old && event.getEntity() instanceof ServerPlayer now) {
            detachLiving(old);   // 冷却存回挂载实例
            AttachmentList copy = new AttachmentList();
            copy.load(listOf(old).save());
            ((ScriptCarrier) now).lordera$setList(copy);
            var mine = old.getPersistentData().getCompound("lordera_params");   // 每个玩家一份的参数（Param.perPlayer）
            if (!mine.isEmpty()) now.getPersistentData().put("lordera_params", mine.copy());
        }
    }

    // ---- 刚体脚本 ----

    private static final Map<BodyBase, ScriptHost> BODY_HOSTS = new java.util.IdentityHashMap<>();
    /** 有脚本还没挂上的：读档时脚本还没编好，或者同伴（车门）还没读进来，等下一刻一起挂。 */
    private static final Set<BodyBase> BODY_WAITING = new LinkedHashSet<>();

    public static void bodyJoined(BodyBase body) {
        BODY_WAITING.add(body);
    }

    /** 刚体没了，或者维度要卸了。 */
    public static void bodyGone(BodyBase body) {
        BODY_WAITING.remove(body);
        ScriptHost host = BODY_HOSTS.remove(body);
        if (host != null) detach(host);
    }

    private static void attachBodies() {
        var waiting = List.copyOf(BODY_WAITING);
        BODY_WAITING.clear();
        for (BodyBase b : waiting) if (b.active() && !BODY_HOSTS.containsKey(b)) hostBody(b);
    }

    private static void hostBody(BodyBase b) {
        BODY_HOSTS.put(b, build(b, b.level(), b.scripts(), ScriptType.Kind.BODY));
    }

    /** 给刚造好的刚体挂脚本，马上挂。 */
    public static void bodyScripts(BodyBase body, List<String> ids) {
        AttachmentList list = new AttachmentList();
        for (String id : ids) list.add(body.level().getServer(), bodyType(id).id, false);
        body.scripts(list);
        BODY_WAITING.remove(body);
        hostBody(body);
    }

    /** 刚体上挂着的脚本和组件里所有这种类型的，按声明顺序。 */
    public static <T> List<T> bodyParts(BodyBase body, Class<T> want) {
        ScriptHost host = BODY_HOSTS.get(body);
        List<T> out = new ArrayList<>();
        if (host != null) for (ScriptHost.Attached a : host.attached) {
            if (want.isInstance(a.script())) out.add(want.cast(a.script()));
            for (ScriptInherit.PartRef p : a.type().parts) {
                Object part = p.of(a.script());
                if (want.isInstance(part)) out.add(want.cast(part));
            }
        }
        return out;
    }

    private static ScriptType bodyType(String id) {
        ScriptType t = type(id);
        if (t == null || t.kind != ScriptType.Kind.BODY) throw new IllegalArgumentException("No body script " + id);
        return t;
    }

    /** 拿一份临时的脚本对象问形状：先脚本自己，再每个组件（按声明顺序）。 */
    public static void planBody(String id, Consumer<Object> ask) {
        ScriptType t = bodyType(id);
        try {
            ScriptBase script = t.instantiate();
            try {
                ask.accept(script);
                for (ScriptInherit.PartRef part : t.parts) ask.accept(part.of(script));
            } finally {
                for (ScriptInherit.PartRef part : t.parts) Components.unbind(part.of(script));
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Body script " + id + " could not be created", e);
        }
    }

    // ---- 区块脚本 ----


    /** 每个维度：已加载的区块。 */
    private static final Map<ServerLevel, Set<Long>> LOADED_CHUNKS = PerLevel.map();
    /** 每个维度：区块 → 区块脚本的宿主。 */
    private static final Map<ServerLevel, Map<Long, ScriptHost>> CHUNK_HOSTS = PerLevel.map();
    /** 等着处理的叫醒、每个区块上次处理叫醒的时刻。 */
    private static final Map<ServerLevel, Set<Long>> WAKES = PerLevel.map();
    private static final Map<ServerLevel, Map<Long, Long>> LAST_WAKE = PerLevel.map();

    /** 有没有区块脚本；有没有要「区块一加载就挂上」的（写了 onLoad / onUnload / @Update）。 */
    private static boolean anyChunkScript() {
        for (ScriptType t : types.values()) {
            if (t.kind == ScriptType.Kind.CHUNK && t.defaultOn) {
                return true;
            }
        }
        return false;
    }

    private static boolean eagerChunkScripts() {
        for (ScriptType t : types.values()) {
            if (t.kind == ScriptType.Kind.CHUNK && t.defaultOn && (t.has(ScriptType.ATTACH) || t.has(ScriptType.DETACH) || !t.updates.isEmpty())) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static ScriptHost chunkHost(ServerLevel level, long chunk, boolean create) {
        Map<Long, ScriptHost> hosts = CHUNK_HOSTS.computeIfAbsent(level, l -> new HashMap<>());
        ScriptHost host = hosts.get(chunk);
        if (host != null && host.generation == generation) {
            return host;
        }
        if (!create || !anyChunkScript() || !LOADED_CHUNKS.getOrDefault(level, Set.of()).contains(chunk)) {
            return null;
        }
        String dim = level.dimension().location().toString();
        AttachmentList saved = ScriptState.get(level.getServer()).chunk(dim, chunk);
        com.gaodynasty.gdynworld.api.script.ChunkArea area = new com.gaodynasty.gdynworld.api.script.ChunkArea(level, chunk,
                saved != null ? saved : new AttachmentList());
        host = build(area, level, area.attachments(), ScriptType.Kind.CHUNK);
        hosts.put(chunk, host);
        return host;
    }

    /** 重载以后：要「一加载就挂上」的区块脚本给所有已加载的区块挂上；只写了 onWake 的等叫醒再挂。 */
    private static void rebuildChunkHosts(MinecraftServer server) {
        if (!eagerChunkScripts()) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (long chunk : List.copyOf(LOADED_CHUNKS.getOrDefault(level, Set.of()))) {
                chunkHost(level, chunk, true);
            }
        }
    }

    @SubscribeEvent
    static void onChunkLoad(net.neoforged.neoforge.event.level.ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) {
            long chunk = event.getChunk().getPos().toLong();
            LOADED_CHUNKS.computeIfAbsent(level, l -> new java.util.HashSet<>()).add(chunk);
            if (generation > 0 && eagerChunkScripts()) {
                chunkHost(level, chunk, true);
            }
        }
    }

    @SubscribeEvent
    static void onChunkUnload(net.neoforged.neoforge.event.level.ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            long chunk = event.getChunk().getPos().toLong();
            Set<Long> loaded = LOADED_CHUNKS.get(level);
            if (loaded != null) {
                loaded.remove(chunk);
            }
            Map<Long, ScriptHost> hosts = CHUNK_HOSTS.get(level);
            ScriptHost host = hosts != null ? hosts.remove(chunk) : null;
            if (host != null) {
                detach(host);
            }
            Map<Long, Long> last = LAST_WAKE.get(level);
            if (last != null) {
                last.remove(chunk);
            }
        }
    }

    /** 编辑器：这个区块现在挂着的区块脚本（名字）。 */
    public static List<String> chunkScriptNames(ServerLevel level, long chunk) {
        ScriptHost host = chunkHost(level, chunk, true);
        if (host == null) {
            return List.of();
        }
        return namesOf(((com.gaodynasty.gdynworld.api.script.ChunkArea) host.owner).attachments().scripts());
    }

    /** 编辑器保存：这个区块单独挂这些区块脚本（存档），宿主按新列表重建。 */
    public static void setChunkScripts(ServerLevel level, long chunk, List<String> ids) {
        LOADED_CHUNKS.computeIfAbsent(level, l -> new java.util.HashSet<>()).add(chunk);
        ScriptHost host = chunkHost(level, chunk, true);
        AttachmentList list = host != null ? ((com.gaodynasty.gdynworld.api.script.ChunkArea) host.owner).attachments() : new AttachmentList();
        list.setScripts(level.getServer(), ids);
        ScriptState state = ScriptState.get(level.getServer());
        state.putChunk(level.dimension().location().toString(), chunk, list);
        state.setDirty();
        if (host != null) {
            detach(host);
            CHUNK_HOSTS.get(level).remove(chunk);
        }
        Map<Long, ScriptHost> hosts = CHUNK_HOSTS.computeIfAbsent(level, l -> new HashMap<>());
        com.gaodynasty.gdynworld.api.script.ChunkArea area = new com.gaodynasty.gdynworld.api.script.ChunkArea(level, chunk, list);
        hosts.put(chunk, build(area, level, list, ScriptType.Kind.CHUNK));
    }

    /** 叫醒一个区块的区块脚本（同一个区块最多每秒处理一次）。 */
    public static void wakeChunk(ServerLevel level, long chunk) {
        if (generation > 0 && anyChunkScript()) {
            WAKES.computeIfAbsent(level, l -> new java.util.LinkedHashSet<>()).add(chunk);
        }
    }

    private static void processWakes(ServerLevel level) {
        Set<Long> pending = WAKES.get(level);
        if (pending == null || pending.isEmpty() || level.getGameTime() % 5 != 0) {
            return;
        }
        long now = level.getGameTime();
        Map<Long, Long> last = LAST_WAKE.computeIfAbsent(level, l -> new HashMap<>());
        for (long chunk : List.copyOf(pending)) {
            Long at = last.get(chunk);
            if (at != null && now - at < 20) {
                continue;   // 这个区块一秒内处理过：留着下次
            }
            pending.remove(chunk);
            last.put(chunk, now);
            ScriptHost host = chunkHost(level, chunk, true);
            if (host == null) {
                continue;
            }
            call(host, ScriptType.WAKE, a -> ((com.gaodynasty.gdynworld.api.script.ChunkScript) a.script()).onWake((com.gaodynasty.gdynworld.api.script.ChunkArea) host.owner));
        }
    }

    @SubscribeEvent
    static void onServerStarted(ServerStartedEvent event) {
        // 不在主线程等编译：预编译做完后，后台补编改过的、预加载类，主线程只挂载。挂上之前 NPC 没有脚本（宿主按 generation 惰性建）。
        MinecraftServer server = event.getServer();
        var prewarm = PREWARM;
        if (prewarm == null || prewarm.isDone()) {
            ScriptImports.prepare(server, List.of(), () -> reload(server));
        } else {
            prewarm.whenComplete((r, ex) -> server.execute(() -> {
                if (server.isRunning()) ScriptImports.prepare(server, List.of(), () -> reload(server));
            }));
        }
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent event) {
        ScriptImports.stopped(event.getServer());
        com.gaodynasty.gdynworld.internal.world.Decorations.clear();
        UpdateScheduler.clear();
        ruleHost = null;   // 下一个服务器（换存档）从头建，脚本类也全换
        DIM_HOSTS.clear();
        ENTRY_TYPES.clear();
        com.gaodynasty.gdynworld.internal.co.Signals.purge(ScriptClasses.serverOwned());
        LIBRARY.forgetLoaded();
        com.gaodynasty.gdynworld.api.script.Param.bindGlobalStore(null, null);
        TICKERS.clear();
        COST_ITEMS.clear();
        QUEUE.clear();
        BUILDINGS.clear();
        BODY_HOSTS.clear();
        BODY_WAITING.clear();
        CHUNK_HOSTS.clear();
        LOADED_CHUNKS.clear();
        LIVING_HOSTED.clear();
        WAKES.clear();
        LAST_WAKE.clear();
    }
}
