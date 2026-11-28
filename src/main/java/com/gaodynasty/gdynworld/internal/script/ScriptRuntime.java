package com.gaodynasty.gdynworld.internal.script;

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
 * Runs scripts: loads them, attaches them to NPCs and buildings, calls their hooks and fires their
 * passive skills.
 * <p>
 * Cost model: nothing is polled per script. Hooks are arrays of exactly the attachments that
 * override them; per-tick work exists only for hosts with an {@code onTick} override; passive
 * skills sit in a time-ordered queue and are touched only when due. A host with only empty scripts
 * is never visited again after it is built.
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ScriptRuntime {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int BUILDING_SCAN_INTERVAL = 20;
    private static final int WATCH_INTERVAL = 40;

    private static Map<String, ScriptType> types = Map.of();
    private static Map<Path, List<String>> errors = Map.of();
    private static int generation;
    private static long lastStamp;

    private record Due(long at, ScriptHost host, ScriptHost.SkillEntry entry) {}

    private static final Map<ServerLevel, Set<ScriptHost>> TICKERS = new WeakHashMap<>();
    private static final Map<ServerLevel, PriorityQueue<Due>> QUEUE = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<UUID, ScriptHost>> BUILDINGS = new WeakHashMap<>();
    /** What each building host was built from (to notice changed assignments). */
    private static final Map<ScriptHost, List<String>> BUILT_FROM = new WeakHashMap<>();

    private ScriptRuntime() {}

    // ---- loading ----

    public static Map<String, ScriptType> types() {
        return types;
    }

    public static Map<Path, List<String>> errors() {
        return errors;
    }

    /** Compiles everything in the scripts folder and swaps it in; every attachment is rebuilt. */
    public static synchronized void reload(MinecraftServer server) {
        Path root = ScriptFiles.root();
        Map<String, ScriptType> loaded = new LinkedHashMap<>();
        Map<Path, List<String>> problems = new LinkedHashMap<>();
        try {
            ScriptFiles.ensure(root);
            List<Path> sources;
            try (var walk = Files.walk(root)) {
                sources = walk.filter(p -> p.toString().endsWith(".java") && !ScriptFiles.isIgnored(root, p)).sorted().toList();
            }
            ScriptCompiler.Result result = ScriptCompiler.compile(sources, root, ScriptRuntime.class.getClassLoader());
            problems.putAll(result.errors());
            Set<String> broken = new java.util.HashSet<>();
            for (Path bad : result.errors().keySet()) {
                broken.add(bad.getFileName().toString().replace(".java", ""));
            }
            ScriptClassLoader loader = new ScriptClassLoader(result.classes(), ScriptRuntime.class.getClassLoader());
            for (String className : result.classes().keySet()) {
                String simple = className.substring(className.lastIndexOf('.') + 1);
                if (className.contains("$") || broken.contains(simple)) {
                    continue;
                }
                try {
                    ScriptType type = ScriptType.of(loader.loadClass(className));
                    if (type == null) {
                        continue;
                    }
                    if (loaded.containsKey(type.name)) {
                        problems.computeIfAbsent(root.resolve(className.replace('.', '/') + ".java"), p -> new ArrayList<>())
                                .add("duplicate script name " + type.name);
                        continue;
                    }
                    loaded.put(type.name, type);
                } catch (Throwable t) {
                    problems.computeIfAbsent(root.resolve(className.replace('.', '/') + ".java"), p -> new ArrayList<>())
                            .add(t.toString());
                }
            }
            lastStamp = ScriptFiles.stamp(root);
        } catch (Exception e) {
            LOGGER.error("Loading scripts failed", e);
            problems.computeIfAbsent(root, p -> new ArrayList<>()).add(e.toString());
        }
        types = Map.copyOf(loaded);
        errors = Map.copyOf(problems);
        generation++;
        detachAll(server);
        ScriptLang.load(root);
        ScriptNet.broadcast(server);
        report(server);
    }

    private static void report(MinecraftServer server) {
        LOGGER.info("Loaded {} script(s) from {}", types.size(), ScriptFiles.root());
        errors.forEach((file, list) -> list.forEach(msg -> LOGGER.warn("Script {}: {}", ScriptFiles.root().relativize(file), msg)));
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.hasPermissions(2)) {
                continue;
            }
            player.sendSystemMessage(Component.translatable("message.gdynworld.scripts_loaded", types.size()));
            errors.forEach((file, list) -> list.stream().limit(3).forEach(msg -> player.sendSystemMessage(
                    Component.translatable("message.gdynworld.script_error", ScriptFiles.root().relativize(file).toString(), msg)
                            .withStyle(net.minecraft.ChatFormatting.RED))));
        }
    }

    private static void detachAll(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            for (GdynNpc npc : level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(GdynNpc.class), e -> true)) {
                detachNpc(npc);
            }
            Map<UUID, ScriptHost> hosts = BUILDINGS.remove(level);
            if (hosts != null) {
                hosts.values().forEach(h -> detach(h));
            }
            TICKERS.remove(level);
            QUEUE.remove(level);
        }
    }

    // ---- attaching ----

    private static ScriptHost build(Object owner, ServerLevel level, List<String> names, ScriptType.Kind kind) {
        ScriptHost host = new ScriptHost(owner, level, generation);
        for (String name : names) {
            ScriptType type = types.get(name);
            if (type == null || type.kind != kind) {
                continue;
            }
            try {
                ScriptBase script = type.type.getDeclaredConstructor().newInstance();
                ScriptHost.Attached attached = new ScriptHost.Attached(type, script);
                host.attached.add(attached);
                for (ScriptType.EffectDef def : type.effects) {
                    Skill<Object> skill = makeSkill(script, def);
                    skill.applyDefaults(def.effect());
                    skill.attachClock(level::getGameTime);
                    host.skills.add(new ScriptHost.SkillEntry(type.name + "." + def.id(), attached, skill));
                }
            } catch (Throwable t) {
                LOGGER.warn("Script {} could not be attached", name, t);
            }
        }
        host.index();
        if (host.has(ScriptType.TICK)) {
            TICKERS.computeIfAbsent(level, l -> new LinkedHashSet<>()).add(host);
        }
        long now = level.getGameTime();
        for (ScriptHost.SkillEntry entry : host.skills) {
            if (entry.skill.isPassive()) {
                QUEUE.computeIfAbsent(level, l -> new PriorityQueue<>(java.util.Comparator.comparingLong(Due::at)))
                        .add(new Due(now + entry.skill.intervalTicks(), host, entry));
            }
        }
        call(host, ScriptType.ATTACH, a -> attachHook(a, host));
        return host;
    }

    @SuppressWarnings("unchecked")
    private static Skill<Object> makeSkill(ScriptBase script, ScriptType.EffectDef def) throws ReflectiveOperationException {
        if (def.method() != null) {
            return new ScriptHost.MethodSkill(script, def.method(), def.when(), def.effect());
        }
        Object made = def.needsOuter() ? def.skillConstructor().newInstance(script) : def.skillConstructor().newInstance();
        Skill<Object> skill = (Skill<Object>) made;
        script.registerSkill(skill);
        return skill;
    }

    private static void attachHook(ScriptHost.Attached a, ScriptHost host) {
        if (host.owner instanceof GdynNpc npc && a.script() instanceof NpcScript s) {
            s.onAttach(npc);
        } else if (host.owner instanceof BuildingInstance b && a.script() instanceof BuildingScript s) {
            s.onAttach(host.level, b);
        }
    }

    private static void detach(ScriptHost host) {
        if (!host.alive) {
            return;
        }
        host.alive = false;
        Set<ScriptHost> tickers = TICKERS.get(host.level);
        if (tickers != null) {
            tickers.remove(host);
        }
        call(host, ScriptType.DETACH, a -> {
            if (host.owner instanceof GdynNpc npc && a.script() instanceof NpcScript s) {
                s.onDetach(npc);
            } else if (host.owner instanceof BuildingInstance b && a.script() instanceof BuildingScript s) {
                s.onDetach(host.level, b);
            }
        });
    }

    /** Calls a hook on the attachments that override it; one that throws is switched off. */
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

    // ---- NPCs ----

    @Nullable
    static ScriptHost hostOf(GdynNpc npc) {
        return npc.scriptHost instanceof ScriptHost h && h.alive ? h : null;
    }

    /** Called from the NPC's server tick: (re)builds its host when needed. Cheap when nothing changed. */
    public static void tickNpc(GdynNpc npc) {
        Object current = npc.scriptHost;
        if (current == null) {
            if (!npc.scripts().isEmpty() && npc.level() instanceof ServerLevel level) {
                npc.scriptHost = build(npc, level, npc.scripts(), ScriptType.Kind.NPC);
            }
        } else if (((ScriptHost) current).generation != generation || !((ScriptHost) current).alive) {
            detachNpc(npc);
        }
    }

    /** Its scripts changed, it unloads, or it moves into a building. */
    public static void detachNpc(GdynNpc npc) {
        if (npc.scriptHost instanceof ScriptHost h) {
            detach(h);
        }
        npc.scriptHost = null;
    }

    @SubscribeEvent
    static void onHurt(LivingDamageEvent.Post event) {
        if (event.getEntity() instanceof GdynNpc npc) {
            ScriptHost h = hostOf(npc);
            if (h != null && h.has(ScriptType.HURT)) {
                call(h, ScriptType.HURT, a -> ((NpcScript) a.script()).onHurt(npc, event.getSource(), event.getNewDamage()));
            }
        }
    }

    @SubscribeEvent
    static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof GdynNpc npc) {
            ScriptHost h = hostOf(npc);
            if (h != null && h.has(ScriptType.DEATH)) {
                call(h, ScriptType.DEATH, a -> ((NpcScript) a.script()).onDeath(npc, event.getSource()));
            }
        }
        if (event.getSource().getEntity() instanceof GdynNpc killer) {
            ScriptHost h = hostOf(killer);
            LivingEntity victim = event.getEntity();
            if (h != null && h.has(ScriptType.KILL)) {
                call(h, ScriptType.KILL, a -> ((NpcScript) a.script()).onKill(killer, victim));
            }
        }
    }

    // ---- buildings ----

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

    @Nullable
    static ScriptHost buildingHost(ServerLevel level, UUID id) {
        Map<UUID, ScriptHost> hosts = BUILDINGS.get(level);
        return hosts != null ? hosts.get(id) : null;
    }

    /** Every second: attach/rebuild building hosts, drop gone ones, fire onWorking / onBroken. */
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
            List<String> names = assignments.scripts(b.typeId());
            ScriptHost h = hosts.get(b.id());
            if (h != null && (h.generation != generation || !names.equals(BUILT_FROM.get(h)))) {
                detach(h);
                hosts.remove(b.id());
                h = null;
            }
            if (h == null) {
                if (names.isEmpty()) {
                    continue;
                }
                h = build(b, level, names, ScriptType.Kind.BUILDING);
                BUILT_FROM.put(h, List.copyOf(names));
                h.lastFunctional = b.functional() && !b.demolishing();
                hosts.put(b.id(), h);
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

    // ---- skills ----

    /** Uses a skill if it is ready, its condition holds and there is mana. Returns true if it fired. */
    static boolean use(ScriptHost host, ScriptHost.SkillEntry entry) {
        if (entry.broken || !host.alive) {
            return false;
        }
        Skill<Object> skill = entry.skill;
        try {
            if (!skill.isReady() || !skill.canCast(host.owner)) {
                return false;
            }
            if (skill.manaCost() > 0) {
                if (!(host.owner instanceof GdynNpc npc) || npc.mana() < skill.manaCost()) {
                    return false;
                }
                npc.useMana(skill.manaCost());
            }
            skill.cast(host.owner);
            skill.startCooldown();
            return true;
        } catch (Throwable t) {
            LOGGER.error("Skill {} failed and is now off for this attachment", entry.key, t);
            entry.broken = true;
            return false;
        }
    }

    /** State of a skill for the UI: whether it can be used now and, if not, why. */
    static boolean usable(ScriptHost host, ScriptHost.SkillEntry entry) {
        try {
            return !entry.broken && entry.skill.canCast(host.owner)
                    && (entry.skill.manaCost() == 0 || host.owner instanceof GdynNpc npc && npc.mana() >= entry.skill.manaCost());
        } catch (Throwable t) {
            entry.broken = true;
            return false;
        }
    }

    @Nullable
    static String reason(ScriptHost host, ScriptHost.SkillEntry entry) {
        try {
            if (entry.skill.manaCost() > 0 && host.owner instanceof GdynNpc npc && npc.mana() < entry.skill.manaCost()) {
                return "gui.gdynworld.skill.no_mana";
            }
            return entry.skill.reason(host.owner);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---- ticking ----

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Set<ScriptHost> tickers = TICKERS.get(level);
        if (tickers != null && !tickers.isEmpty()) {
            for (ScriptHost h : tickers.toArray(new ScriptHost[0])) {
                call(h, ScriptType.TICK, a -> {
                    if (h.owner instanceof GdynNpc npc && a.script() instanceof NpcScript s) {
                        s.onTick(npc);
                    } else if (h.owner instanceof BuildingInstance b && a.script() instanceof BuildingScript s) {
                        s.onTick(level, b);
                    }
                });
            }
        }
        PriorityQueue<Due> queue = QUEUE.get(level);
        if (queue != null) {
            long now = level.getGameTime();
            while (!queue.isEmpty() && queue.peek().at() <= now) {
                Due due = queue.poll();
                if (!due.host().alive || due.entry().broken) {
                    continue;
                }
                use(due.host(), due.entry());
                queue.add(new Due(now + Math.max(1, due.entry().skill.intervalTicks()), due.host(), due.entry()));
            }
        }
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
                reload(server); // a script or lang file changed: hot reload
            }
        }
        ScriptNet.tick(server);
    }

    @SubscribeEvent
    static void onServerStarted(ServerStartedEvent event) {
        reload(event.getServer());
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent event) {
        TICKERS.clear();
        QUEUE.clear();
        BUILDINGS.clear();
    }
}
