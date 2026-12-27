package com.gaodynasty.gdynworld.internal.config;

import com.gaodynasty.gdynworld.api.script.ServerSettings;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

import com.gaodynasty.gdynworld.internal.chunk.ChunkConfig;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 服务端设置（存档的 serverconfig/gdynworld-server.toml）：逻辑 LOD 的距离阈值和降频倍率。
 */
public final class GdynServerConfig {
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.IntValue LOD_MEDIUM_CHUNKS;
    private static final ModConfigSpec.IntValue LOD_HIGH_CHUNKS;
    private static final ModConfigSpec.IntValue LOD_MEDIUM_MULTIPLIER;
    private static final ModConfigSpec.IntValue LOD_HIGH_MULTIPLIER;
    private static final ModConfigSpec.DoubleValue TNT_POWER;
    private static final ModConfigSpec.BooleanValue FAR_GENERATE;
    private static final ModConfigSpec.IntValue FAR_THREADS;
    private static final ModConfigSpec.BooleanValue SCRIPT_DECORATION;
    private static final ModConfigSpec.BooleanValue ASYNC_PATHFINDING;
    private static final ModConfigSpec.BooleanValue PUSH_LOD;
    private static final ModConfigSpec.BooleanValue PUSH_BATCH;
    private static final ModConfigSpec.BooleanValue GPU;
    private static final ModConfigSpec.BooleanValue CHUNK_LOADING, CHUNK_RANDOM_TICKS;
    private static final ModConfigSpec.IntValue CHUNK_BUDGET, CHUNK_MARGIN;
    private static final ModConfigSpec.IntValue TARGET_BUDGET;
    private static final ModConfigSpec.IntValue PUSH_CROWD;
    private static final ModConfigSpec.IntValue SLOT_SPARE;
    private static final ModConfigSpec.IntValue PACKS_PER_PLAYER;
    private static final ModConfigSpec.BooleanValue DEV_OBSERVE_MODE;
    private static final ModConfigSpec.ConfigValue<String> PHYSICS_BACKEND;
    private static final java.util.Map<PhysicsRule, ModConfigSpec.BooleanValue> RULES = new java.util.EnumMap<>(PhysicsRule.class);
    private static final java.util.List<String> PRESETS = java.util.List.of("leisure", "standard", "realistic", "custom");
    private static final ModConfigSpec.DoubleValue WATER, AIR, SLAM, TENSION;
    private static final ModConfigSpec.DoubleValue PLAYER_MASS;
    private static final ModConfigSpec.DoubleValue FOOT_GRIP;
    /** 瓦尔基里还没接，选它会退回内置并提示。旧配置里没有这一项时会拿 null 来查，不能用 List.of。 */
    private static final java.util.List<String> PHYSICS_BACKENDS = java.util.Arrays.asList("builtin", "sable", "valkyrienskies");

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("lod");
        LOD_MEDIUM_CHUNKS = b.comment("Chunk Manhattan distance to the nearest player from which logic counts as MEDIUM (may run slower)")
                .defineInRange("mediumChunks", 8, 1, 256);
        LOD_HIGH_CHUNKS = b.comment("Chunk Manhattan distance from which logic counts as HIGH (may pause when allowed)")
                .defineInRange("highChunks", 16, 2, 512);
        LOD_MEDIUM_MULTIPLIER = b.comment("@Update interval multiplier at MEDIUM").defineInRange("mediumMultiplier", 2, 1, 64);
        LOD_HIGH_MULTIPLIER = b.comment("@Update interval multiplier at HIGH (for updates that slow down but do not pause)")
                .defineInRange("highMultiplier", 4, 1, 256);
        b.pop();
        b.push("performance");
        SCRIPT_DECORATION = b.define("scriptDecoration", true);
        ASYNC_PATHFINDING = b.comment("Find NPC ground paths on worker threads (reads copies of chunk sections). Turn off to use vanilla synchronous pathfinding.")
                .define("asyncPathfinding", true);
        PUSH_LOD = b.comment("NPCs far from players or in crowds push each other less often (vanilla entity pushing). Rigid NPCs are unaffected.")
                .define("pushLod", true);
        PUSH_BATCH = b.comment("Compute pushing between NPCs once per tick for the whole dimension, in parallel on worker threads (vanilla push formula). Off = vanilla per-entity pushing.")
                .define("pushBatch", true);
        GPU = b.comment("Optional: run batched computations on this machine's graphics card (OpenGL 4.3 compute, single player / LAN host only). Falls back to CPU threads when unavailable.")
                .define("gpu", false);
        TARGET_BUDGET = b.defineInRange("targetSearchBudget",24,0,512);
        PUSH_CROWD = b.comment("How many entities an NPC must be touching before its pushing slows down").defineInRange("pushCrowd", 6, 2, 64);
        b.pop();
        b.push("chunkLoading");
        CHUNK_LOADING = b.comment("Keep chunks loaded around NPCs that are working (orders, jobs, combat) so they keep going when players are far away").define("enabled", true);
        CHUNK_BUDGET = b.comment("Most chunk tickets the NPCs of one owner may hold (ownerless NPCs share one budget)").defineInRange("budget", 256, 0, 65536);
        CHUNK_MARGIN = b.comment("Within this many blocks of a chunk edge, the neighbouring chunk is loaded too").defineInRange("margin", 4, 0, 8);
        CHUNK_RANDOM_TICKS = b.comment("Loaded chunks also get random ticks (crop growth etc.), like chunks near a player").define("randomTicks", false);
        b.pop();
        b.push("slots");
        SLOT_SPARE = b.comment("Free slots kept in every slot pool (script items, blocks, effects...): when a world uses more, the next start registers used + this many. Pools never shrink by themselves; sizes are in config/gdynworld-slots.json")
                .defineInRange("spare", 16, 0, 4096);
        b.pop();
        b.push("packs");
        PACKS_PER_PLAYER = b.comment("How many script packs a player who is not an operator may create with /lordera packs create (they become the owner). 0 = only operators create packs. Owners can upload Java scripts that run on the server, so only allow this for players you trust.")
                .defineInRange("perPlayer", 0, 0, 64);
        b.pop();
        b.push("dev");
        DEV_OBSERVE_MODE = b.comment("When enabled, developer chat reports sent via DevReports API (e.g. sync/MCP pushes and compile errors) are copied to all online operators in chat. Logs remain private.")
                .define("observeMode", false);
        b.pop();
        b.push("physics");
        ADAPTIVE_SOLVER = b.define("adaptiveSolver", true);
        PHYSICS_BACKEND = b.comment("Rigid body engine: builtin (default), sable (needs the Sable mod), valkyrienskies (not supported yet). Takes effect after the world restarts; falls back to builtin when missing.")
                .defineInList("backend", "builtin", PHYSICS_BACKENDS);
        PLAYER_MASS = b.comment("How heavy a player is for physics; a stone block is 1. Multiplied by the gdynworld:mass attribute.").defineInRange("playerMass", 2.0, 0.1, 100.0);
        FOOT_GRIP = b.comment("How well feet hold on to moving decks. When a deck brakes or turns harder than this, whoever stands on it slides. 0 = always carried along exactly. Remote players need to rejoin after a change.").defineInRange("footGrip", 1.0, 0.0, 10.0);
        AIR = b.comment("How thick air is for physics (drag, lift, wings); a stone block is 1. Real air would be far too thin for block sized planes. 0 = no air drag and no lift.").defineInRange("air", 0.05, 0.0, 2.0);
        SLAM = b.defineInRange("waterSlam", 0.0, 0.0, 4.0);
        TENSION = b.defineInRange("surfaceTension", 0.0, 0.0, 5.0);
        WATER = b.comment("How heavy one block of water is for physics; a stone block is 1. Lighter things float, hollow hulls float until they flood. 0 = water does nothing to rigid bodies.").defineInRange("water", 0.95, 0.0, 10.0);
        b.pop();
        b.push("realism");
        for (PhysicsRule r : PhysicsRule.values()) RULES.put(r, b.comment("Realism switch, see the server settings screen for what it does. Presets turn it on from tier " + r.tier + " (0 leisure, 1 standard, 2 realistic, 9 never).").define(r.key(), false));
        b.pop();
        b.push("farTerrain");
        FAR_GENERATE = b.comment("Generate simplified terrain for players who draw far beyond the render distance, in the background. It never enters the world or the save.").define("generate", true);
        FAR_THREADS = b.comment("Low priority threads used for that").defineInRange("threads", Math.clamp(Runtime.getRuntime().availableProcessors() / 3, 1, 6), 1, 16);
        b.pop();
        ChunkConfig.define(b);
        b.push("portals");
        PORTALS = b.comment("Portals work. Turning this off closes every open one.").define("enabled", true);
        PORTALS_MOST = b.comment("How many portals may be open in one dimension").defineInRange("most", 32, 0, 256);
        b.pop();
        b.push("vanilla");
        LAZY_COLLISION_SHAPES = b.define("lazyCollisionShapes", true);
        ROTOR_AERO = b.define("rotorAero", false);
        FLUID_SEARCH = b.define("fluidSearch", true);
        SNAPSHOT_PATHS = b.define("snapshotPaths", true);
        FAST_COMPRESSION = b.define("fastCompression", false);
        EARLY_SPAWN = b.define("earlySpawn", false);
        LAST_CRAFT = b.define("lastCraft", false);
        YIELDING_TERRAIN = b.define("yieldingTerrain", true);
        SAVE_SPREAD = b.comment("Spread the periodic autosave over many ticks instead of saving everything in one").define("saveSpread", true);
        FAR_MOBS = b.comment("While the server is busy, vanilla mobs far from players choose what to do next less often").define("farMobs", true);
        FAST_REDSTONE = b.comment("Work out a whole net of redstone wire at once. Same strengths as vanilla, but other blocks may be told in a different order").define("fastRedstone", true);
        MERGE_HEAPS = b.comment("Big heaps of experience orbs and dropped items merge from two blocks away. Totals never change").define("mergeHeaps", true);
        CATCH_UP = b.comment("After the server stutters, at most this many missed ticks are made up for in a rush; the rest are dropped. Vanilla makes up for about 20").defineInRange("catchUp", 5, 1, 20);
        TIMEOUT = b.comment("Seconds without an answer before a player counts as gone. Vanilla: 15 for the heartbeat, 30 for logging in").defineInRange("timeout", 90, 30, 600);
        FASTEST_MOVE = b.comment("Players moving more blocks than this in one tick are pulled back. Never stricter than vanilla (10)").defineInRange("fastestMove", 40, 10, 200);
        b.pop();
        b.push("combat");
        LAG_COMPENSATION = b.comment("Guns and beams hit what the shooter saw on screen, not where it has moved since").define("lagCompensation", true);
        LAG_COMPENSATION_MOST = b.comment("At most this many ticks back").defineInRange("lagCompensationMost", 8, 1, 15);
        b.pop();
        b.push("balance");
        TNT_POWER = b.comment("Explosion power of vanilla TNT (vanilla is 4.0)").defineInRange("tntPower", 3.0, 0.0, 16.0);
        b.pop();
        SPEC = b.build();
    }

    private static final ModConfigSpec.BooleanValue PORTALS;
    private static final ModConfigSpec.IntValue PORTALS_MOST;

    private static final ModConfigSpec.BooleanValue SAVE_SPREAD, YIELDING_TERRAIN, LAST_CRAFT, EARLY_SPAWN, ADAPTIVE_SOLVER, FLUID_SEARCH, SNAPSHOT_PATHS, FAST_COMPRESSION, ROTOR_AERO, LAZY_COLLISION_SHAPES, FAR_MOBS, FAST_REDSTONE, MERGE_HEAPS;
    private static final ModConfigSpec.IntValue FASTEST_MOVE, CATCH_UP, TIMEOUT;
    private static final ModConfigSpec.BooleanValue LAG_COMPENSATION;
    private static final ModConfigSpec.IntValue LAG_COMPENSATION_MOST;

    private GdynServerConfig() {}

    public static boolean lazyCollisionShapes() { return SPEC.isLoaded() && LAZY_COLLISION_SHAPES.get(); }
    public static boolean rotorAero() { return SPEC.isLoaded() && ROTOR_AERO.get(); }
    public static boolean adaptiveSolver() { return SPEC.isLoaded() && ADAPTIVE_SOLVER.get(); }
    public static boolean fluidSearch() { return SPEC.isLoaded() && FLUID_SEARCH.get(); }
    public static boolean snapshotPaths() { return SPEC.isLoaded() && SNAPSHOT_PATHS.get(); }
    public static boolean fastCompression() { return SPEC.isLoaded() && FAST_COMPRESSION.get(); }
    public static boolean earlySpawn() { return SPEC.isLoaded() && EARLY_SPAWN.get(); }
    public static boolean lastCraft() { return SPEC.isLoaded() && LAST_CRAFT.get(); }
    public static boolean yieldingTerrain() { return SPEC.isLoaded() && YIELDING_TERRAIN.get(); }
    public static boolean saveSpread() { return SPEC.isLoaded() && SAVE_SPREAD.get(); }

    public static boolean farMobs() { return SPEC.isLoaded() && FAR_MOBS.get(); }

    public static boolean fastRedstone() { return SPEC.isLoaded() && FAST_REDSTONE.get(); }

    /** 只给测试对照用，不写进文件。 */
    public static void setFastRedstone(boolean on) { FAST_REDSTONE.set(on); }

    public static boolean mergeHeaps() { return SPEC.isLoaded() && MERGE_HEAPS.get(); }

    /** 只给测试对照用，不写进文件。 */
    public static void setMergeHeaps(boolean on) { MERGE_HEAPS.set(on); }

    public static int catchUp() { return get(CATCH_UP, 5); }

    /** 只给测试对照用，不写进文件。 */
    public static void setCatchUp(int ticks) { CATCH_UP.set(ticks); }

    /** 秒。客户端没有服务端设置时用默认值。 */
    public static int timeout() { return get(TIMEOUT, 90); }

    public static int fastestMove() { return get(FASTEST_MOVE, 40); }

    public static boolean lagCompensation() { return !SPEC.isLoaded() || LAG_COMPENSATION.get(); }

    public static int lagCompensationMost() { return get(LAG_COMPENSATION_MOST, 8); }

    public static boolean portals() { return !SPEC.isLoaded() || PORTALS.get(); }

    public static int portalsMost() { return get(PORTALS_MOST, 32); }

    static void registerSettings() {
        page("realism", 0, page -> {
            choice(page, "realism", "realism.preset", PRESETS, false, GdynServerConfig::preset, GdynServerConfig::preset);
            rules(page, "structure", PhysicsRule.STRESS, PhysicsRule.TENSION);
            rules(page, "impact", PhysicsRule.DAMAGE, PhysicsRule.IMPACT, PhysicsRule.TERRAIN, PhysicsRule.WEAR, PhysicsRule.FALLING_TREES, PhysicsRule.RICOCHET, PhysicsRule.SCARS, PhysicsRule.KNOCKDOWN);
            rules(page, "heat", PhysicsRule.HEAT, PhysicsRule.FIRE);
            rules(page, "air", PhysicsRule.ROOMS, PhysicsRule.SUCTION, PhysicsRule.AERO);
            rules(page, "fields", PhysicsRule.MAGNETS, PhysicsRule.GRAVITY);
            for (PhysicsRule r : PhysicsRule.values()) if (!page.has("gdynworld:realism." + r.key())) rules(page, "other", r);
        });
        page("physics", 1, page -> {
            bool(page, "medium", "physics.adaptiveSolver", ADAPTIVE_SOLVER);
            decimal(page, "player", "physics.playerMass", PLAYER_MASS, 0.1, 100, 0.5);
            decimal(page, "player", "physics.footGrip", FOOT_GRIP, 0, 10, 0.25);
            decimal(page, "medium", "physics.air", AIR, 0, 2, 0.02);
            decimal(page, "medium", "physics.waterSlam", SLAM, 0, 4, 0.1);
            decimal(page, "medium", "physics.surfaceTension", TENSION, 0, 5, 0.05);
            decimal(page, "medium", "physics.water", WATER, 0, 10, 0.05);
            decimal(page, "blast", "balance.tntPower", TNT_POWER, 0, 16, 0.25);
            choice(page, "engine", "physics.backend", PHYSICS_BACKENDS, true, PHYSICS_BACKEND, PHYSICS_BACKEND::set);
        });
        page("performance", 2, page -> {
            bool(page, "chunkLoading", "performance.scriptDecoration", SCRIPT_DECORATION);
            bool(page, "chunkLoading", "chunkLoading.enabled", CHUNK_LOADING);
            integer(page, "chunkLoading", "chunkLoading.budget", CHUNK_BUDGET, 0, 65536, 16);
            integer(page, "chunkLoading", "chunkLoading.margin", CHUNK_MARGIN, 0, 8, 1);
            bool(page, "chunkLoading", "chunkLoading.randomTicks", CHUNK_RANDOM_TICKS);
            integer(page, "lod", "lod.mediumChunks", LOD_MEDIUM_CHUNKS, 1, 256, 1);
            integer(page, "lod", "lod.mediumMultiplier", LOD_MEDIUM_MULTIPLIER, 1, 64, 1);
            integer(page, "lod", "lod.highChunks", LOD_HIGH_CHUNKS, 2, 512, 1);
            integer(page, "lod", "lod.highMultiplier", LOD_HIGH_MULTIPLIER, 1, 256, 1);
            bool(page, "npc", "performance.asyncPathfinding", ASYNC_PATHFINDING);
            bool(page, "npc", "performance.pushBatch", PUSH_BATCH);
            bool(page, "npc", "performance.pushLod", PUSH_LOD);
            integer(page,"npc","performance.targetSearchBudget",TARGET_BUDGET,0,512,1);
            integer(page, "npc", "performance.pushCrowd", PUSH_CROWD, 2, 64, 1);
            integer(page, "chunks", "chunks.inFlight", ChunkConfig.IN_FLIGHT, ChunkConfig.VANILLA_IN_FLIGHT, 256, 4);
            bool(page, "chunks", "chunks.ahead", ChunkConfig.AHEAD);
            bool(page, "chunks", "chunks.asyncStorage", ChunkConfig.STORAGE);
            bool(page, "chunks", "chunks.fastNoise", ChunkConfig.NOISE);
            bool(page, "chunks", "chunks.parallel", ChunkConfig.PARALLEL);
            integer(page, "chunks", "chunks.threads", ChunkConfig.THREADS, 0, 64, 1);
            bool(page, "chunks", "chunks.farWaits", ChunkConfig.FAR_WAITS);
            bool(page, "farTerrain", "farTerrain.generate", FAR_GENERATE);
            integer(page, "farTerrain", "farTerrain.threads", FAR_THREADS, 1, 16, 1);
            bool(page, "portals", "portals.enabled", PORTALS);
            integer(page, "portals", "portals.most", PORTALS_MOST, 0, 256, 2);
            bool(page, "vanilla", "vanilla.lazyCollisionShapes", LAZY_COLLISION_SHAPES);
            bool(page, "vanilla", "vanilla.rotorAero", ROTOR_AERO);
            bool(page, "vanilla", "vanilla.fluidSearch", FLUID_SEARCH);
            bool(page, "vanilla", "vanilla.snapshotPaths", SNAPSHOT_PATHS);
            bool(page, "vanilla", "vanilla.fastCompression", FAST_COMPRESSION);
            bool(page, "vanilla", "vanilla.earlySpawn", EARLY_SPAWN);
            bool(page, "vanilla", "vanilla.lastCraft", LAST_CRAFT);
            bool(page, "vanilla", "vanilla.yieldingTerrain", YIELDING_TERRAIN);
        bool(page, "vanilla", "vanilla.saveSpread", SAVE_SPREAD);
            bool(page, "vanilla", "vanilla.farMobs", FAR_MOBS);
            bool(page, "vanilla", "vanilla.fastRedstone", FAST_REDSTONE);
            bool(page, "vanilla", "vanilla.mergeHeaps", MERGE_HEAPS);
            integer(page, "vanilla", "vanilla.catchUp", CATCH_UP, 1, 20, 1);
            integer(page, "vanilla", "vanilla.timeout", TIMEOUT, 30, 600, 30);
            integer(page, "vanilla", "vanilla.fastestMove", FASTEST_MOVE, 10, 200, 5);
            bool(page, "combat", "combat.lagCompensation", LAG_COMPENSATION);
            integer(page, "combat", "combat.lagCompensationMost", LAG_COMPENSATION_MOST, 1, 15, 1);
            bool(page, "gpu", "performance.gpu", GPU);
        });
        page("manage", 3, page -> {
            integer(page, "packs", "packs.perPlayer", PACKS_PER_PLAYER, 0, 64, 1);
            integer(page, "slots", "slots.spare", SLOT_SPARE, 0, 4096, 4);
            bool(page, "dev", "dev.observeMode", DEV_OBSERVE_MODE);
        });
    }

    private static void page(String name, int order, Consumer<ServerSettings.PageBuilder> fields) {
        ServerSettings.registerPage("gdynworld:" + name, Component.translatable("config.gdynworld.server.page." + name), order, page -> {
            page.saveWith(server -> SPEC.save());
            fields.accept(page);
        });
    }

    private static void rules(ServerSettings.PageBuilder page, String section, PhysicsRule... rules) {
        for (PhysicsRule r : rules) bool(page, section, "realism." + r.key(), RULES.get(r));
    }

    private static void bool(ServerSettings.PageBuilder page, String section, String path, ModConfigSpec.BooleanValue value) {
        page.boolField("gdynworld:" + path, section(section), label(path), hint(path),
                false, server -> value.get(), (server, next) -> value.set(next));
    }

    private static void integer(ServerSettings.PageBuilder page, String section, String path, ModConfigSpec.IntValue value, int min, int max, int step) {
        page.intField("gdynworld:" + path, section(section), label(path), hint(path),
                min, max, step, false, server -> value.get(), (server, next) -> value.set(next));
    }

    private static void decimal(ServerSettings.PageBuilder page, String section, String path, ModConfigSpec.DoubleValue value, double min, double max, double step) {
        page.doubleField("gdynworld:" + path, section(section), label(path), hint(path),
                min, max, step, false, server -> value.get(), (server, next) -> value.set(next));
    }

    private static void choice(ServerSettings.PageBuilder page, String section, String path, List<String> options, boolean restart,
                               Supplier<String> get, Consumer<String> set) {
        page.enumField("gdynworld:" + path, section(section), label(path), hint(path),
                options, restart, server -> get.get(), (server, next) -> set.accept(next));
    }

    private static Component section(String name) {
        return Component.translatable("config.gdynworld.server.section." + name);
    }

    private static Component label(String path) {
        return Component.translatable("config.gdynworld.server.core." + path);
    }

    private static Component hint(String path) {
        return Component.translatable("config.gdynworld.server.core." + path + ".hint");
    }

    private static int get(ModConfigSpec.IntValue v, int fallback) {
        return SPEC.isLoaded() ? v.get() : fallback;
    }

    public static int lodMediumChunks() {
        return get(LOD_MEDIUM_CHUNKS, 8);
    }

    public static int lodHighChunks() {
        return Math.max(lodMediumChunks() + 1, get(LOD_HIGH_CHUNKS, 16));
    }

    public static int lodMediumMultiplier() {
        return get(LOD_MEDIUM_MULTIPLIER, 2);
    }

    /** 用 {@link PhysicsRule#on}。测试进程里结构受力一直开着，别的要自己打开。 */
    public static boolean rule(PhysicsRule r) {
        if (r == PhysicsRule.STRESS && com.gaodynasty.gdynworld.internal.testing.TestMode.ON) return true;
        return SPEC.isLoaded() && RULES.get(r).get();
    }

    private static String preset() {
        for (int t = 0; t < 3; t++) {
            boolean same = true;
            for (PhysicsRule r : PhysicsRule.values()) if (r.tier < 9) same &= RULES.get(r).get() == r.tier <= t;
            if (same) return PRESETS.get(t);
        }
        return "custom";
    }

    private static void preset(String name) {
        int t = PRESETS.indexOf(name);
        if (t < 3) for (PhysicsRule r : PhysicsRule.values()) if (r.tier < 9) RULES.get(r).set(r.tier <= t);
    }

    public static double playerMass() {
        return SPEC.isLoaded() ? PLAYER_MASS.get() : 2;
    }

    public static double airWeight() {
        return SPEC.isLoaded() ? AIR.get() : 0.05;
    }

    public static double waterSlam() { return SPEC.isLoaded() ? SLAM.get() : 0; }
    public static double surfaceTension() { return SPEC.isLoaded() ? TENSION.get() : 0; }

    public static double waterWeight() {
        return SPEC.isLoaded() ? WATER.get() : 0.95;
    }

    public static double footGrip() {
        return SPEC.isLoaded() ? FOOT_GRIP.get() : 1;
    }

    public static String physicsBackend() {
        return SPEC.isLoaded() ? PHYSICS_BACKEND.get() : "builtin";
    }

    public static boolean farGenerate() {
        return SPEC.isLoaded() && FAR_GENERATE.get();
    }

    public static int farThreads() {
        return SPEC.isLoaded() ? FAR_THREADS.get() : 1;
    }

    public static double tntPower() {
        return SPEC.isLoaded() ? TNT_POWER.get() : 3.0;
    }

    public static boolean asyncPathfinding() {
        return !SPEC.isLoaded() || ASYNC_PATHFINDING.get();
    }

    public static boolean pushLod() {
        return !SPEC.isLoaded() || PUSH_LOD.get();
    }

    public static boolean scriptDecoration() { return SPEC.isLoaded() && SCRIPT_DECORATION.get(); }

    public static boolean chunkLoading() {
        return !SPEC.isLoaded() || CHUNK_LOADING.get();
    }

    public static int chunkBudget() {
        return get(CHUNK_BUDGET, 256);
    }

    public static int chunkMargin() {
        return get(CHUNK_MARGIN, 4);
    }

    public static boolean chunkRandomTicks() {
        return SPEC.isLoaded() && CHUNK_RANDOM_TICKS.get();
    }

    public static boolean gpu() {
        return SPEC.isLoaded() && GPU.get();
    }

    public static boolean pushBatch() {
        return !SPEC.isLoaded() || PUSH_BATCH.get();
    }

    public static int targetSearchBudget() { return get(TARGET_BUDGET,24); }
    public static int pushCrowd() {
        return get(PUSH_CROWD, 6);
    }

    /** 每个空位池在已用之外留几个空的（下次启动按 已用 + 它 注册）。 */
    public static int packsPerPlayer() {
        return PACKS_PER_PLAYER.get();
    }

    /** 服务端「开发观测模式」：开启后通过 DevReports API 发送的对话框报告会抄送给所有在线 OP。 */
    public static boolean devObserveMode() {
        return SPEC.isLoaded() && DEV_OBSERVE_MODE.get();
    }

    public static int slotSpare() {
        return get(SLOT_SPARE, 16);
    }

    public static int lodHighMultiplier() {
        return get(LOD_HIGH_MULTIPLIER, 4);
    }
}
