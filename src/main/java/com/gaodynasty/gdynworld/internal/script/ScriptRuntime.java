package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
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
    private static final Logger LOGGER = LogUtils.getLogger();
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
    private static final Map<ServerLevel, ScriptHost> DIM_HOSTS = new WeakHashMap<>();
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

    private record Due(long at, ScriptHost host, ScriptHost.SkillEntry entry) {}

    private static final Map<ServerLevel, Set<ScriptHost>> TICKERS = new WeakHashMap<>();
    private static final Map<ServerLevel, PriorityQueue<Due>> QUEUE = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<UUID, ScriptHost>> BUILDINGS = new WeakHashMap<>();
    /** 记录构建建筑脚本宿主时使用的脚本列表，以检测建筑类型的配置变化。 */
    private static final Map<ScriptHost, List<String>> BUILT_FROM = new WeakHashMap<>();

    private ScriptRuntime() {}

    // ---- 加载 ----

    public static Map<String, ScriptType> types() {
        return types;
    }

    public static Map<Path, List<String>> errors() {
        return errors;
    }

    private static final ScriptLibrary LIBRARY = new ScriptLibrary();

    static ScriptLibrary library() {
        return LIBRARY;
    }

    /**
     * 重载脚本：增量编译（只重编改了的和受影响的），换一代类加载器，重建所有挂载（状态存在挂载实例里，不丢）。
     * 编译失败的脚本继续用上一份能用的版本。
     */
    /** 游戏启动时在后台线程预编译（服务端脚本目录在游戏目录下，启动时就知道）。进世界时 {@link #reload} 只增量编改过的。 */
    public static void prewarm() {
        Thread t = new Thread(() -> {
            synchronized (ScriptRuntime.class) {
                try {
                    Path root = ScriptFiles.root();
                    ScriptFiles.ensure(root);
                    long start = System.currentTimeMillis();
                    LIBRARY.reload(root, ScriptRuntime.class.getClassLoader());
                    LOGGER.info("Pre-compiled scripts in the background in {} ms", System.currentTimeMillis() - start);
                } catch (Throwable ex) {
                    LOGGER.warn("Background script pre-compile failed; scripts compile when the world loads", ex);
                }
            }
        }, "Lord Era script prewarm");
        t.setDaemon(true);
        t.start();
    }

    public static synchronized void reload(MinecraftServer server) {
        com.gaodynasty.gdynworld.internal.fx.FxLibrary.clearCustom(); // 脚本定义的效果清掉，脚本挂上时会重新定义
        Path root = ScriptFiles.root();
        Map<String, ScriptType> loaded = new LinkedHashMap<>();
        Map<Path, List<String>> problems = new LinkedHashMap<>();
        try {
            ScriptFiles.ensure(root);
            Set<String> rebuilt = LIBRARY.reload(root, ScriptRuntime.class.getClassLoader());
            ScriptClassLoader loader = LIBRARY.newGeneration(ScriptRuntime.class.getClassLoader());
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
                    ScriptType type = ScriptType.of(main, e.id, e.origin);
                    if (type == null) {
                        LOGGER.warn("Script {}: main class {} is not a script (classes: {}, base loader same: {})", e.id, e.mainClass(),
                                e.classes.keySet(), com.gaodynasty.gdynworld.api.script.ScriptBase.class.isAssignableFrom(main));
                        continue;
                    }
                    if (loaded.containsKey(type.name)) {
                        problems.computeIfAbsent(Path.of(e.fileName), p -> new ArrayList<>()).add("duplicate script name " + type.name);
                        continue;
                    }
                    loaded.put(type.name, type);
                } catch (Throwable t) {
                    LOGGER.warn("Script {} could not be loaded", e.id, t);
                    problems.computeIfAbsent(Path.of(e.fileName), p -> new ArrayList<>()).add(t.toString());
                }
            }
            LOGGER.info("Scripts: {} recompiled, {} total", rebuilt.size(), LIBRARY.entries().size());
            lastStamp = ScriptFiles.stamp(root);
        } catch (Exception e) {
            LOGGER.error("Loading scripts failed", e);
            problems.computeIfAbsent(root, p -> new ArrayList<>()).add(e.toString());
        }
        types = Map.copyOf(loaded);
        errors = Map.copyOf(problems);
        generation++;
        detachAll(server);
        buildGlobalHosts(server);
        rebuildChunkHosts(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            playerHost(p);   // 玩家脚本
        }
        ScriptLang.load(LIBRARY.langDirs());
        ScriptNet.broadcast(server);
        report(server);
    }

    /** 报错时显示的文件名：外置的相对脚本目录，内置的就是「来源/路径」。 */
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
            player.sendSystemMessage(Component.translatable("message.gdynworld.scripts_loaded", types.size()));
            errors.forEach((file, list) -> list.stream().limit(3).forEach(msg -> player.sendSystemMessage(
                    Component.translatable("message.gdynworld.script_error", shown(file), msg)
                            .withStyle(net.minecraft.ChatFormatting.RED))));
        }
    }

    private static void detachAll(MinecraftServer server) {
        if (ruleHost != null) {
            detach(ruleHost);
            ruleHost = null;
        }
        DIM_HOSTS.values().forEach(ScriptRuntime::detach);
        DIM_HOSTS.clear();
        for (ServerLevel level : server.getAllLevels()) {
            for (GdynNpc npc : level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(GdynNpc.class), e -> true)) {
                detachNpc(npc);
            }
            Map<UUID, ScriptHost> hosts = BUILDINGS.remove(level);
            if (hosts != null) {
                hosts.values().forEach(h -> detach(h));
            }
            for (ServerPlayer p : level.players()) {
                detachPlayer(p, false);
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
        ScriptState state = ScriptState.get(server);
        ruleHost = build(server, server.overworld(), state.rule, ScriptType.Kind.RULE);
        for (ServerLevel level : server.getAllLevels()) {
            DIM_HOSTS.put(level, build(level, level, state.dimension(level.dimension().location().toString()), ScriptType.Kind.DIMENSION));
        }
    }

    /**
     * 建一个宿主：先把没处理过的默认脚本挂上（记下，关掉以后不再自动挂），再按挂载列表一份份建对象，恢复参数和冷却。
     */
    private static ScriptHost build(Object owner, ServerLevel level, AttachmentList list, ScriptType.Kind kind) {
        for (ScriptType t : types.values()) {
            if (t.kind == kind && t.defaultOn) {
                list.applyDefault(level.getServer(), t.id);
            }
        }
        ScriptHost host = new ScriptHost(owner, level, generation);
        for (AttachmentList.Rec rec : list.recs()) {
            ScriptType type = type(rec.script);
            if (!rec.on || type == null || type.kind != kind) {
                continue;
            }
            attachOne(host, level, rec, type);
        }
        host.index();
        indexSkills(host, true);
        // 改写生效的范围：规则 → 维度 → 自己
        java.util.List<ScriptHost> scope = new ArrayList<>();
        if (kind != ScriptType.Kind.RULE && ruleHost != null) scope.add(ruleHost);
        if ((kind == ScriptType.Kind.NPC || kind == ScriptType.Kind.BUILDING) && DIM_HOSTS.get(level) != null) scope.add(DIM_HOSTS.get(level));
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
            TICKERS.computeIfAbsent(level, l -> new LinkedHashSet<>()).add(host);
        }
        long now = level.getGameTime();
        for (ScriptHost.SkillEntry entry : host.skills) {
            if (entry.skill.isPassive()) {
                entry.nextFire = now + entry.skill.intervalTicks();
                QUEUE.computeIfAbsent(level, l -> new PriorityQueue<>(java.util.Comparator.comparingLong(Due::at)))
                        .add(new Due(entry.nextFire, host, entry));
            }
        }
        call(host, ScriptType.ATTACH, a -> attachHook(a, host));
        return host;
    }

    // ---- 技能 ↔ 拥有者 双向索引 ----
    // 拥有者 → 技能：宿主自己的技能表；技能 → 拥有者：这张表。挂载、卸载、重载（宿主建好 / 卸下）时按实际挂载一起增删。

    private static final Map<String, Set<UUID>> SKILL_OWNERS = new java.util.HashMap<>();

    @Nullable
    static UUID ownerId(Object owner) {
        return owner instanceof GdynNpc npc ? npc.getUUID() : owner instanceof BuildingInstance b ? b.id() : null;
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
        if (def.method() != null) {
            return new ScriptHost.MethodSkill(script, def.method(), def.when());
        }
        Object made = def.needsOuter() ? def.skillConstructor().newInstance(script) : def.skillConstructor().newInstance();
        Skill<Object> skill = (Skill<Object>) made;
        script.registerSkill(skill);
        return skill;
    }

    /** 挂一份脚本：建对象、恢复参数和冷却、建技能。返回挂上的那份，失败返回 null。 */
    @Nullable
    private static ScriptHost.Attached attachOne(ScriptHost host, ServerLevel level, AttachmentList.Rec rec, ScriptType type) {
        try {
            ScriptBase script = type.type.getDeclaredConstructor().newInstance();
            ScriptHost.Attached attached = new ScriptHost.Attached(type, script, rec);
            host.attached.add(attached);
            scheduleExpiry(host, rec);   // 限时挂载：读档、重建时接着计时
            ScriptParams.restore(attached); // 存档里调过的参数
            for (ScriptType.EffectDef def : type.effects) {
                Skill<Object> skill = makeSkill(script, def);
                skill.applyDefaults(def.effect());
                skill.attachClock(() -> com.gaodynasty.gdynworld.internal.npc.NpcClock.now(level));   // NPC 时钟：OP 暂停时冷却也停
                String key = type.multi ? rec.id + ":" + def.id() : type.name + "." + def.id();   // 多开的按挂载 ID 区分
                skill.attachScheduler((at, r) -> TimeWheel.schedule(level, level.getGameTime() + (at - com.gaodynasty.gdynworld.internal.npc.NpcClock.now(level)), r));   // 计时冷却按时间轮到点
                skill.loadCooldown(rec.state.getCompound("cd." + def.id()));   // 冷却跨重载、存档
                ScriptHost.SkillEntry entry = new ScriptHost.SkillEntry(key, attached, skill);
                entry.defId = def.id();
                entry.manual = def.effect().manual();
                entry.urgency = def.effect().urgency().priority;
                entry.whileObeying = def.effect().whileObeying();
                entry.button = def.effect().button() && !def.effect().interact();   // 交互在右键菜单里，不上技能栏
                entry.auto = def.effect().auto();
                entry.tags = def.effect().tags();
                entry.order = def.effect().order();
                entry.isDefault = def.effect().isDefault();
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

    /** 限时挂载的截止刻存在挂载实例的状态里。 */
    static final String UNTIL_KEY = "lordera:until";

    private record Expiry(long at, UUID npc, long rec) {}

    private static final Map<ServerLevel, PriorityQueue<Expiry>> EXPIRIES = new WeakHashMap<>();

    /** 有截止刻的挂载：登记到期检查（同一份多次登记无妨，到期时按最新截止刻判断）。 */
    private static void scheduleExpiry(ScriptHost host, AttachmentList.Rec rec) {
        if (host.owner instanceof GdynNpc npc && rec.state.contains(UNTIL_KEY)) {
            EXPIRIES.computeIfAbsent(host.level, l -> new PriorityQueue<>(java.util.Comparator.comparingLong(Expiry::at)))
                    .add(new Expiry(rec.state.getLong(UNTIL_KEY), npc.getUUID(), rec.id));
        }
    }

    /**
     * 启用 NPC 的一份挂载：只建这一份的脚本对象和技能，按编号重新绑这个 NPC 的回调链，只调用这一份的 onAttach。
     * 同一个 NPC 的其他脚本对象、冷却、进行中的任务都不动。已经开着就什么都不做。
     */
    public static boolean enableInstance(GdynNpc npc, AttachmentList.Rec rec) {
        rec.on = true;
        ScriptHost host = hostOf(npc);
        if (host == null) {
            return true;   // 还没建宿主：建的时候自然挂上
        }
        for (ScriptHost.Attached a : host.attached) {
            if (a.rec() == rec) {
                return true;
            }
        }
        ScriptType type = type(rec.script);
        if (type == null || type.kind != ScriptType.Kind.NPC) {
            return false;
        }
        ScriptHost.Attached a = attachOne(host, host.level, rec, type);
        if (a == null) {
            return false;
        }
        rebind(npc, host);
        UpdateScheduler.register(host);
        long now = host.level.getGameTime();
        for (ScriptHost.SkillEntry entry : host.skills) {
            if (entry.from == a && entry.skill.isPassive()) {
                entry.nextFire = now + entry.skill.intervalTicks();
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
    public static boolean disableInstance(GdynNpc npc, AttachmentList.Rec rec) {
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
        if (a.type().has(ScriptType.DETACH) && a.script() instanceof NpcScript s) {
            try {
                s.onDetach(npc);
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
    public static void applyScripts(GdynNpc npc, List<String> scriptIds) {
        var server = npc.getServer();
        if (server == null) {
            return;
        }
        AttachmentList list = npc.attachments();
        for (AttachmentList.Rec rec : List.copyOf(list.recs())) {
            if (!scriptIds.contains(rec.script)) {
                disableInstance(npc, rec);
                list.remove(rec.id);
            }
        }
        for (String id : scriptIds) {
            AttachmentList.Rec rec = list.find(id);
            if (rec == null) {
                rec = list.add(server, id, false);
            }
            if (!rec.on || hostOf(npc) == null || hostOf(npc).attached.stream().noneMatch(a -> a.rec() == list.find(id))) {
                enableInstance(npc, rec);
            }
        }
        list.reorder(scriptIds);
        ScriptHost host = hostOf(npc);
        if (host != null) {
            host.attached.sort(java.util.Comparator.comparingInt(a -> list.recs().indexOf(a.rec())));
            rebind(npc, host);
        }
    }

    /** 按现在挂着的实例重新绑这个 NPC 的回调：原版回调表、改写点函数池、钩子索引。 */
    private static void rebind(GdynNpc npc, ScriptHost host) {
        host.index();
        indexSkills(host, true);
        for (ScriptHost.Attached a : host.attached) {
            if (a.script() instanceof com.gaodynasty.gdynworld.api.script.ScriptBase b) {
                b.bindEngineHost(host);
            }
        }
        host.bindSites();
        npc.hookChains = Hooks.table(java.util.Arrays.asList(ruleHost, DIM_HOSTS.get(host.level), host));
    }

    /**
     * 限时启用一个脚本：没挂就挂一份，开着就只刷新截止刻（较早登记的到期检查不会提前关掉它）。到期按实例关掉并摘掉这份挂载。
     */
    public static AttachmentList.Rec enableFor(GdynNpc npc, String scriptId, int ticks) {
        var level = (ServerLevel) npc.level();
        AttachmentList.Rec rec = npc.attachments().find(scriptId);
        if (rec == null) {
            rec = npc.attachments().add(level.getServer(), scriptId, false);
            rec.on = false;
        }
        rec.state.putLong(UNTIL_KEY, level.getGameTime() + Math.max(1, ticks));
        rec.state.putBoolean("lordera:temporary", true);
        boolean wasOn = rec.on && hostOf(npc) != null && hostOf(npc).attached.stream().anyMatch(x -> x.rec() == npc.attachments().find(scriptId));
        enableInstance(npc, rec);
        if (wasOn && hostOf(npc) != null) {
            scheduleExpiry(hostOf(npc), rec);   // 刷新：按新的截止刻再登记一次
        }
        return rec;
    }

    /** 每刻：到期的限时挂载。 */
    private static void tickExpiries(ServerLevel level) {
        PriorityQueue<Expiry> q = EXPIRIES.get(level);
        if (q == null) {
            return;
        }
        long now = level.getGameTime();
        while (!q.isEmpty() && q.peek().at() <= now) {
            Expiry e = q.poll();
            if (!(level.getEntity(e.npc()) instanceof GdynNpc npc)) {
                continue;   // 不在了：下次建宿主时按存着的截止刻重新登记
            }
            AttachmentList.Rec rec = null;
            for (AttachmentList.Rec r : npc.attachments().recs()) {
                if (r.id == e.rec()) {
                    rec = r;
                }
            }
            if (rec == null || !rec.state.contains(UNTIL_KEY) || rec.state.getLong(UNTIL_KEY) > now) {
                continue;   // 续过期了（有更晚的登记）或者已经摘了
            }
            disableInstance(npc, rec);
            if (rec.state.getBoolean("lordera:temporary")) {
                npc.attachments().remove(rec.id);
            } else {
                rec.state.remove(UNTIL_KEY);
            }
        }
    }

    private static void attachHook(ScriptHost.Attached a, ScriptHost host) {
        if (host.owner instanceof GdynNpc npc && a.script() instanceof NpcScript s) {
            s.onAttach(npc);
        } else if (host.owner instanceof BuildingInstance b && a.script() instanceof BuildingScript s) {
            s.onAttach(host.level, b);
        } else if (host.owner instanceof MinecraftServer server && a.script() instanceof com.gaodynasty.gdynworld.api.script.RuleScript s) {
            s.onAttach(server);
        } else if (host.owner instanceof ServerLevel level && a.script() instanceof com.gaodynasty.gdynworld.api.script.DimensionScript s) {
            s.onAttach(level);
        } else if (host.owner instanceof com.gaodynasty.gdynworld.api.script.ChunkArea chunk && a.script() instanceof com.gaodynasty.gdynworld.api.script.ChunkScript s) {
            s.onLoad(chunk);
        } else if (host.owner instanceof net.minecraft.server.level.ServerPlayer player && a.script() instanceof com.gaodynasty.gdynworld.api.script.PlayerScript s) {
            s.onAttach(player);
        }
    }

    private static void detach(ScriptHost host) {
        if (!host.alive) {
            return;
        }
        host.alive = false;
        indexSkills(host, false);
        UpdateScheduler.unregister(host);
        Set<ScriptHost> tickers = TICKERS.get(host.level);
        if (tickers != null) {
            tickers.remove(host);
        }
        for (ScriptHost.SkillEntry e : host.skills) {
            e.from.rec().state.put("cd." + e.defId, e.skill.saveCooldown()); // 冷却存回挂载实例
            e.skill.attributes().release();   // 技能属性的槽位放回去
        }
        call(host, ScriptType.DETACH, a -> {
            if (host.owner instanceof GdynNpc npc && a.script() instanceof NpcScript s) {
                s.onDetach(npc);
            } else if (host.owner instanceof BuildingInstance b && a.script() instanceof BuildingScript s) {
                s.onDetach(host.level, b);
            } else if (host.owner instanceof MinecraftServer server && a.script() instanceof com.gaodynasty.gdynworld.api.script.RuleScript s) {
                s.onDetach(server);
            } else if (host.owner instanceof ServerLevel level && a.script() instanceof com.gaodynasty.gdynworld.api.script.DimensionScript s) {
                s.onDetach(level);
            } else if (host.owner instanceof com.gaodynasty.gdynworld.api.script.ChunkArea chunk && a.script() instanceof com.gaodynasty.gdynworld.api.script.ChunkScript s) {
                s.onUnload(chunk);
            } else if (host.owner instanceof net.minecraft.server.level.ServerPlayer player && a.script() instanceof com.gaodynasty.gdynworld.api.script.PlayerScript s) {
                s.onDetach(player);
            }
        });
        for (ScriptHost.Attached a : host.attached) {
            ScriptParams.release(a);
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
                npc.hookChains = Hooks.table(java.util.Arrays.asList(ruleHost, DIM_HOSTS.get(level), (ScriptHost) npc.scriptHost));
            }
        } else if (((ScriptHost) current).generation != generation || !((ScriptHost) current).alive) {
            detachNpc(npc);
        } else if ((npc.tickCount + npc.getId()) % 20 == 0) {
            autoCast(npc, (ScriptHost) current);   // 自动施放：每秒一次，按 NPC 错开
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
            if (e.skill.interacts() && !e.broken && seen.add(e.key)) {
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
            int color = e.skill.color();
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

    /** 建筑脚本的需求。 */
    public static void buildingNeeds(ServerLevel level, BuildingInstance b, com.gaodynasty.gdynworld.api.script.Needs out) {
        ScriptHost h = buildingHost(level, b.id());
        if (h != null) {
            for (ScriptHost.Attached a : h.attached) {
                try {
                    ((BuildingScript) a.script()).needs(b, out);
                } catch (Throwable t) {
                    // 脚本自己的问题：这一份不算
                }
            }
        }
    }

    /** 建筑脚本的供给。 */
    public static void buildingOffers(ServerLevel level, BuildingInstance b, com.gaodynasty.gdynworld.api.script.Offers out) {
        ScriptHost h = buildingHost(level, b.id());
        if (h != null) {
            for (ScriptHost.Attached a : h.attached) {
                try {
                    ((BuildingScript) a.script()).provides(b, out);
                } catch (Throwable t) {
                    // 同上
                }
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

    /** NPC 脚本能提供的劳动。 */
    public static void npcOffers(GdynNpc npc, com.gaodynasty.gdynworld.api.script.Offers out) {
        ScriptHost h = hostOf(npc);
        if (h != null) {
            for (ScriptHost.Attached a : h.attached) {
                try {
                    ((NpcScript) a.script()).provides(npc, out);
                } catch (Throwable t) {
                    // 脚本自己的问题：这一份不算
                }
            }
        }
    }

    /** NPC 脚本的需求。 */
    public static void npcNeeds(GdynNpc npc, com.gaodynasty.gdynworld.api.script.Needs out) {
        ScriptHost h = hostOf(npc);
        if (h != null) {
            for (ScriptHost.Attached a : h.attached) {
                try {
                    ((NpcScript) a.script()).needs(npc, out);
                } catch (Throwable t) {
                    // 同上
                }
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

    /** 玩家下令前：规则脚本按优先级依次改命令。 */
    public static com.gaodynasty.gdynworld.api.script.Command prepareCommand(com.gaodynasty.gdynworld.api.script.Command c) {
        if (ruleHost == null) {
            return c;
        }
        for (ScriptHost.Attached a : ruleHost.attached) {
            try {
                c = ((com.gaodynasty.gdynworld.api.script.RuleScript) a.script()).prepareCommand(c);
            } catch (Throwable t) {
                LOGGER.error("Rule script {} failed in prepareCommand", a.type().name, t);
            }
        }
        return c;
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

    /** 发布寻路事件：规则脚本先、这个维度的维度脚本后，按优先级依次改。 */
    public static void firePath(com.gaodynasty.gdynworld.api.script.PathRequest request) {
        if (ruleHost != null) {
            for (ScriptHost.Attached a : ruleHost.attached) {
                try {
                    ((com.gaodynasty.gdynworld.api.script.RuleScript) a.script()).onPath(request);
                } catch (Throwable t) {
                    LOGGER.error("Rule script {} failed in onPath", a.type().name, t);
                }
            }
        }
        ScriptHost dim = request.npc().level() instanceof ServerLevel l ? DIM_HOSTS.get(l) : null;
        if (dim != null) {
            for (ScriptHost.Attached a : dim.attached) {
                try {
                    ((com.gaodynasty.gdynworld.api.script.DimensionScript) a.script()).onPath(request);
                } catch (Throwable t) {
                    LOGGER.error("Dimension script {} failed in onPath", a.type().name, t);
                }
            }
        }
    }

    /** NPC 的脚本接不接这种调度的活（有一个说不接就不接）。 */
    public static boolean acceptsJob(GdynNpc npc, com.gaodynasty.gdynworld.api.script.Res res,
                                     com.gaodynasty.gdynworld.api.script.Channel channel) {
        ScriptHost h = hostOf(npc);
        if (h != null) {
            for (ScriptHost.Attached a : h.attached) {
                try {
                    if (!((NpcScript) a.script()).acceptsJob(npc, res, channel)) {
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
            List<String> ids = new ArrayList<>(names.stream().map(ScriptRuntime::idOf).toList());
            for (ScriptType t : types.values()) {
                if (t.kind == ScriptType.Kind.BUILDING && t.defaultOn && !ids.contains(t.id)) ids.add(t.id);
            }
            building.attachments().setScripts(level.getServer(), ids);
            host = build(building, level, building.attachments(), ScriptType.Kind.BUILDING);
            BUILT_FROM.put(host, List.copyOf(names));
            host.lastFunctional = building.functional() && !building.demolishing();
            hosts.put(building.id(), host);
        }
        return host;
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
     * 按技能的 {@code urgency} 和手上的事比（{@link com.gaodynasty.gdynworld.api.script.Autonomy}），不够急就这次不放。
     */
    static boolean use(ScriptHost host, ScriptHost.SkillEntry entry) {
        if (host.owner instanceof GdynNpc npc && npc.obeying() && !entry.whileObeying) {
            return false;
        }
        SkillTargetHolder none = SkillTargetHolder.none(host);
        if (blockReason(host, entry, none.target) != null) {
            return false;
        }
        NpcTask task = begin(host, entry, none.target);
        if (task != null && host.owner instanceof GdynNpc npc) {
            npc.runAutonomous(task, entry.urgency, com.gaodynasty.gdynworld.api.script.Autonomy.Dispatch.AUTO);
        }
        return !entry.broken;
    }

    /**
     * 自动施放（每秒一次，错开）：只看 {@code @Effect(auto = true)} 的技能，满足资格、目标（无目标或 autoTarget 给了）、
     * 冷却和消耗的，按 {@code utility} 挑最高的；然后走同一套施法任务（走到距离内、再查一遍、放、扣），按技能的 urgency 和手上的事比。
     */
    private static void autoCast(GdynNpc npc, ScriptHost host) {
        if (npc.obeying()) {
            return;
        }
        ScriptHost.SkillEntry best = null;
        com.gaodynasty.gdynworld.api.script.SkillTarget bestTarget = null;
        double bestUtility = 0;
        for (ScriptHost.SkillEntry e : host.skills) {
            if (!e.auto || e.broken || e.skill.isPassive() || e.automaticTask != null) {
                continue;
            }
            try {
                var t = e.skill.targetType() == com.gaodynasty.gdynworld.api.script.TargetType.NONE
                        ? com.gaodynasty.gdynworld.api.script.SkillTarget.none(npc.position()) : e.skill.autoTarget(npc);
                if (t == null || blockReason(host, e, t) != null) {
                    continue;
                }
                double u = e.skill.utility(npc);
                if (u > bestUtility) {
                    best = e;
                    bestTarget = t;
                    bestUtility = u;
                }
            } catch (Throwable t) {
                LOGGER.error("Skill {} failed while being scored for auto cast", e.key, t);
                e.broken = true;
            }
        }
        if (best == null) {
            return;
        }
        try {
            var dispatch = best.skill.autoDispatch(npc, bestTarget);
            CastTask task = new CastTask(host, best, bestTarget);
            best.automaticTask = task;
            if (!npc.runAutonomous(task, best.urgency, dispatch)) {
                best.automaticTask = null;
            }
        } catch (RuntimeException e) {
            best.automaticTask = null;
            best.broken = true;
            LOGGER.error("Skill {} failed while submitting its automatic task", best.key, e);
        }
    }

    /** 无目标时的「目标」：所属者自己的位置。 */
    record SkillTargetHolder(com.gaodynasty.gdynworld.api.script.SkillTarget target) {
        static SkillTargetHolder none(ScriptHost host) {
            net.minecraft.world.phys.Vec3 at = host.owner instanceof GdynNpc npc ? npc.position()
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
     * 调用前先用 {@link #blockReason} 检查。
     */
    @Nullable
    static NpcTask begin(ScriptHost host, ScriptHost.SkillEntry entry, com.gaodynasty.gdynworld.api.script.SkillTarget target) {
        return begin(host, entry, host.owner, target, true);
    }

    /**
     * 同上，{@code owner} 是实际放的人（根节点放进来、自己没有这个技能的人借用别人那份技能放，{@code charge = false} 不扣消耗、不进冷却）。
     */
    @Nullable
    static NpcTask begin(ScriptHost host, ScriptHost.SkillEntry entry, Object owner, com.gaodynasty.gdynworld.api.script.SkillTarget target,
                         boolean charge) {
        Skill<Object> skill = entry.skill;
        try {
            NpcTask task = skill.task(target.withActor(owner));   // 执行者也在参数里
            if (task != null) {
                return new CastTask.Committing(task, host, entry, charge);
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

    /**
     * 消耗够不够：不够返回原因（语言键）。三种来源：NPC 的数据列、发动者的物品（NPC 背包 / 建筑仓储）、建筑库存。
     * 先全部检查，{@link #payCosts} 再一起扣，不会只扣一部分。
     */
    @Nullable
    static String costShortfall(ScriptHost host, Skill<?> skill) {
        for (var e : skill.costs().entrySet()) {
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
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.tryParse(key.substring(Skill.ITEM.length())));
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
        if (skill.costs().isEmpty() || costShortfall(host, skill) != null) {
            return;
        }
        for (var e : skill.costs().entrySet()) {
            String key = e.getKey();
            long whole = (long) Math.ceil(e.getValue());
            if (key.startsWith(Skill.ITEM)) {
                var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.tryParse(key.substring(Skill.ITEM.length())));
                if (host.owner instanceof GdynNpc npc) {
                    long left = whole;
                    for (int i = 0; i < npc.backpack().getSlots() && left > 0; i++) {
                        if (npc.backpack().getStackInSlot(i).is(item)) {
                            left -= npc.backpack().extractItem(i, (int) Math.min(left, Integer.MAX_VALUE), false).getCount();
                        }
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
        // 「放出来了」：播技能的生效效果（默认施法者脚下两圈扩散的菱形）。纯被动的定时效果不播。
        String fx = entry.skill.castFx();
        if ((!entry.skill.isPassive() || entry.manual) && !fx.isEmpty()) {
            int color = entry.skill.color() != 0 ? entry.skill.color() : CastTask.DEFAULT_COLOR;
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
    public static NpcTask effectTask(GdynNpc npc, String key, com.gaodynasty.gdynworld.api.script.SkillTarget target, boolean charge) {
        ScriptHost host = hostOf(npc);
        ScriptHost.SkillEntry e = host != null ? ScriptNet.entry(host, key) : null;
        if (e == null || e.broken) {
            return null;
        }
        return new CastTask(host, e, ScriptNet.withMode(target, e, target.mode()), charge);
    }

    /** 建筑的某个效果当场放。不行返回原因（语言键），放了返回 null。 */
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
        begin(host, e, b, ScriptNet.withMode(target, e, target.mode()), charge);
        return null;
    }

    // ---- 每刻更新 ----

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || com.gaodynasty.gdynworld.internal.npc.NpcClock.paused()) {   // OP 暂停了 NPC 时间
            return;
        }
        Set<ScriptHost> tickers = TICKERS.get(level);
        if (tickers != null && !tickers.isEmpty()) {
            for (ScriptHost h : tickers.toArray(new ScriptHost[0])) {
                call(h, ScriptType.TICK, a -> {
                    if (h.owner instanceof BuildingInstance b && a.script() instanceof BuildingScript s) { // NPC 的每刻用 @After("tick")
                        s.onTick(level, b);
                    }
                });
            }
        }
        tickExpiries(level);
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
                long next = now + Math.max(1, due.entry().skill.intervalTicks());
                due.entry().nextFire = next;
                queue.add(new Due(next, due.host(), due.entry()));
            }
        }
        level.getProfiler().push("lordera:script_updates");   // 服务端性能采样
        UpdateScheduler.tick(level, types);
        level.getProfiler().pop();
        com.gaodynasty.gdynworld.api.script.Gdyn.runLater(level);
        if (level.getGameTime() % BUILDING_SCAN_INTERVAL == 0) {
            scanBuildings(level);
        }
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % WATCH_INTERVAL == 0) {
            long stamp = ScriptFiles.stamp(ScriptFiles.root());
            if (stamp != lastStamp) {
                reload(server); // 脚本或语言文件变化时热重载。
            }
        }
        ScriptNet.tick(server);
    }

    // ---- 玩家脚本 ----

    private static final String PLAYER_KEY = "lordera:scripts";
    /** 在线玩家 → 玩家脚本的宿主、挂载列表。 */
    private static final Map<UUID, ScriptHost> PLAYER_HOSTS = new HashMap<>();
    private static final Map<UUID, AttachmentList> PLAYER_LISTS = new HashMap<>();

    private static AttachmentList playerList(ServerPlayer player) {
        return PLAYER_LISTS.computeIfAbsent(player.getUUID(), k -> {
            AttachmentList list = new AttachmentList();
            list.load(player.getPersistentData().getCompound(PLAYER_KEY));
            return list;
        });
    }

    private static void savePlayerList(ServerPlayer player) {
        AttachmentList list = PLAYER_LISTS.get(player.getUUID());
        if (list != null) {
            player.getPersistentData().put(PLAYER_KEY, list.save());
        }
    }

    /** 这个玩家的玩家脚本宿主（没有就建；没有任何玩家脚本时是 null）。 */
    @Nullable
    static ScriptHost playerHost(ServerPlayer player) {
        ScriptHost host = PLAYER_HOSTS.get(player.getUUID());
        if (host != null && host.alive && host.owner == player && host.generation == generation) {
            return host;
        }
        if (host != null) {
            detach(host);
        }
        boolean any = false;
        for (ScriptType t : types.values()) {
            if (t.kind == ScriptType.Kind.PLAYER) {
                any = true;
                break;
            }
        }
        AttachmentList list = playerList(player);
        if (!any && list.isEmpty()) {
            PLAYER_HOSTS.remove(player.getUUID());
            return null;
        }
        host = build(player, player.serverLevel(), list, ScriptType.Kind.PLAYER);
        PLAYER_HOSTS.put(player.getUUID(), host);
        savePlayerList(player);
        return host;
    }

    private static void detachPlayer(ServerPlayer player, boolean forget) {
        ScriptHost host = PLAYER_HOSTS.remove(player.getUUID());
        if (host != null) {
            detach(host);
        }
        savePlayerList(player);
        if (forget) {
            PLAYER_LISTS.remove(player.getUUID());
        }
    }

    /** 编辑器：这个玩家挂着的玩家脚本（名字）。 */
    public static List<String> playerScriptNames(ServerPlayer player) {
        return namesOf(playerList(player).scripts());
    }

    /** 编辑器保存：这个玩家挂这些玩家脚本，宿主按新列表重建。 */
    public static void setPlayerScripts(ServerPlayer player, List<String> ids) {
        playerList(player).setScripts(player.server, ids);
        ScriptHost old = PLAYER_HOSTS.remove(player.getUUID());
        if (old != null) {
            detach(old);
        }
        playerHost(player);
    }

    /** 玩家技能（按挂载顺序，跳过坏了的、不上技能栏的）。 */
    static List<ScriptHost.SkillEntry> playerSkills(ServerPlayer player) {
        ScriptHost host = playerHost(player);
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
    static void onPlayerLogin(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && generation > 0) {
            playerHost(p);
        }
    }

    @SubscribeEvent
    static void onPlayerLogout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            detachPlayer(p, true);
        }
    }

    @SubscribeEvent
    static void onPlayerSave(net.neoforged.neoforge.event.entity.player.PlayerEvent.SaveToFile event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            savePlayerList(p);
        }
    }

    /** 换维度：宿主按新维度重建（定时回调按维度调度）。 */
    @SubscribeEvent
    static void onPlayerDimension(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && generation > 0) {
            ScriptHost host = PLAYER_HOSTS.remove(p.getUUID());
            if (host != null) {
                detach(host);
            }
            playerHost(p);
        }
    }

    /** 死亡重生、从末地回来：新的玩家对象，挂载列表抄过去，宿主重建。 */
    @SubscribeEvent
    static void onPlayerClone(net.neoforged.neoforge.event.entity.player.PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer old && event.getEntity() instanceof ServerPlayer now) {
            savePlayerList(old);
            now.getPersistentData().put(PLAYER_KEY, old.getPersistentData().getCompound(PLAYER_KEY).copy());
            ScriptHost host = PLAYER_HOSTS.remove(old.getUUID());
            if (host != null) {
                detach(host);
            }
            PLAYER_LISTS.remove(old.getUUID());
        }
    }

    @SubscribeEvent
    static void onPlayerRespawn(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && generation > 0) {
            playerHost(p);
        }
    }

    // ---- 区块脚本 ----


    /** 每个维度：已加载的区块。 */
    private static final Map<ServerLevel, Set<Long>> LOADED_CHUNKS = new java.util.WeakHashMap<>();
    /** 每个维度：区块 → 区块脚本的宿主。 */
    private static final Map<ServerLevel, Map<Long, ScriptHost>> CHUNK_HOSTS = new java.util.WeakHashMap<>();
    /** 等着处理的叫醒、每个区块上次处理叫醒的时刻。 */
    private static final Map<ServerLevel, Set<Long>> WAKES = new java.util.WeakHashMap<>();
    private static final Map<ServerLevel, Map<Long, Long>> LAST_WAKE = new java.util.WeakHashMap<>();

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

        reload(event.getServer());
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent event) {
        UpdateScheduler.clear();
        com.gaodynasty.gdynworld.api.script.Gdyn.clearLater();
        TICKERS.clear();
        QUEUE.clear();
        BUILDINGS.clear();
        CHUNK_HOSTS.clear();
        LOADED_CHUNKS.clear();
        PLAYER_HOSTS.clear();
        PLAYER_LISTS.clear();
        WAKES.clear();
        LAST_WAKE.clear();
    }
}
