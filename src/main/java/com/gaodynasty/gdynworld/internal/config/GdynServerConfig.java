package com.gaodynasty.gdynworld.internal.config;

import com.gaodynasty.gdynworld.api.script.ServerSettings;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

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
    private static final ModConfigSpec.BooleanValue ASYNC_PATHFINDING;
    private static final ModConfigSpec.BooleanValue PUSH_LOD;
    private static final ModConfigSpec.BooleanValue PUSH_BATCH;
    private static final ModConfigSpec.BooleanValue GPU;
    private static final ModConfigSpec.BooleanValue CHUNK_LOADING, CHUNK_RANDOM_TICKS;
    private static final ModConfigSpec.IntValue CHUNK_BUDGET, CHUNK_MARGIN;
    private static final ModConfigSpec.IntValue PUSH_CROWD;
    private static final ModConfigSpec.IntValue SLOT_SPARE;
    private static final ModConfigSpec.IntValue PACKS_PER_PLAYER;
    private static final ModConfigSpec.BooleanValue DEV_OBSERVE_MODE;
    private static final ModConfigSpec.ConfigValue<String> PHYSICS_BACKEND;
    private static final ModConfigSpec.BooleanValue PHYSICS_STRESS;
    private static final ModConfigSpec.DoubleValue WATER, AIR;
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
        ASYNC_PATHFINDING = b.comment("Find NPC ground paths on worker threads (reads copies of chunk sections). Turn off to use vanilla synchronous pathfinding.")
                .define("asyncPathfinding", true);
        PUSH_LOD = b.comment("NPCs far from players or in crowds push each other less often (vanilla entity pushing). Rigid NPCs are unaffected.")
                .define("pushLod", true);
        PUSH_BATCH = b.comment("Compute pushing between NPCs once per tick for the whole dimension, in parallel on worker threads (vanilla push formula). Off = vanilla per-entity pushing.")
                .define("pushBatch", true);
        GPU = b.comment("Optional: run batched computations on this machine's graphics card (OpenGL 4.3 compute, single player / LAN host only). Falls back to CPU threads when unavailable.")
                .define("gpu", false);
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
        PHYSICS_BACKEND = b.comment("Rigid body engine: builtin (default), sable (needs the Sable mod), valkyrienskies (not supported yet). Takes effect after the world restarts; falls back to builtin when missing.")
                .defineInList("backend", "builtin", PHYSICS_BACKENDS);
        PHYSICS_STRESS = b.comment("Blocks on rigid bodies break apart when overloaded (too long, too heavy, spinning or crashing too hard).").define("stress", true);
        PLAYER_MASS = b.comment("How heavy a player is for physics; a stone block is 1. Multiplied by the gdynworld:mass attribute.").defineInRange("playerMass", 2.0, 0.1, 100.0);
        FOOT_GRIP = b.comment("How well feet hold on to moving decks. When a deck brakes or turns harder than this, whoever stands on it slides. 0 = always carried along exactly. Remote players need to rejoin after a change.").defineInRange("footGrip", 1.0, 0.0, 10.0);
        AIR = b.comment("How thick air is for physics (drag, lift, wings); a stone block is 1. Real air would be far too thin for block sized planes. 0 = no air drag and no lift.").defineInRange("air", 0.05, 0.0, 2.0);
        WATER = b.comment("How heavy one block of water is for physics; a stone block is 1. Lighter things float, hollow hulls float until they flood. 0 = water does nothing to rigid bodies.").defineInRange("water", 0.95, 0.0, 10.0);
        b.pop();
        b.push("farTerrain");
        FAR_GENERATE = b.comment("Generate simplified terrain for players who draw far beyond the render distance, in the background. It never enters the world or the save.").define("generate", true);
        FAR_THREADS = b.comment("Low priority threads used for that").defineInRange("threads", Math.clamp(Runtime.getRuntime().availableProcessors() / 3, 1, 6), 1, 16);
        b.pop();
        b.push("balance");
        TNT_POWER = b.comment("Explosion power of vanilla TNT (vanilla is 4.0)").defineInRange("tntPower", 3.0, 0.0, 16.0);
        b.pop();
        SPEC = b.build();
    }

    private GdynServerConfig() {}

    static void registerSettings() {
        ServerSettings.registerPage(ServerSettings.CORE, Component.translatable("config.gdynworld.page.core"), 0, page -> {
            page.saveWith(server -> SPEC.save());
            integer(page, "lod.mediumChunks", LOD_MEDIUM_CHUNKS, 1, 256, 1);
            integer(page, "lod.highChunks", LOD_HIGH_CHUNKS, 2, 512, 1);
            integer(page, "lod.mediumMultiplier", LOD_MEDIUM_MULTIPLIER, 1, 64, 1);
            integer(page, "lod.highMultiplier", LOD_HIGH_MULTIPLIER, 1, 256, 1);
            bool(page, "performance.asyncPathfinding", ASYNC_PATHFINDING);
            bool(page, "performance.pushLod", PUSH_LOD);
            bool(page, "performance.pushBatch", PUSH_BATCH);
            bool(page, "performance.gpu", GPU);
            integer(page, "performance.pushCrowd", PUSH_CROWD, 2, 64, 1);
            bool(page, "chunkLoading.enabled", CHUNK_LOADING);
            integer(page, "chunkLoading.budget", CHUNK_BUDGET, 0, 65536, 16);
            integer(page, "chunkLoading.margin", CHUNK_MARGIN, 0, 8, 1);
            bool(page, "chunkLoading.randomTicks", CHUNK_RANDOM_TICKS);
            integer(page, "slots.spare", SLOT_SPARE, 0, 4096, 4);
            integer(page, "packs.perPlayer", PACKS_PER_PLAYER, 0, 64, 1);
            bool(page, "dev.observeMode", DEV_OBSERVE_MODE);
            page.enumField("gdynworld:physics.backend", section("physics.backend"), label("physics.backend"), hint("physics.backend"),
                    PHYSICS_BACKENDS, true, server -> PHYSICS_BACKEND.get(), (server, value) -> PHYSICS_BACKEND.set(value));
            bool(page, "physics.stress", PHYSICS_STRESS);
            bool(page, "farTerrain.generate", FAR_GENERATE);
            integer(page, "farTerrain.threads", FAR_THREADS, 1, 16, 1);
            page.doubleField("gdynworld:physics.playerMass", section("physics.playerMass"), label("physics.playerMass"), hint("physics.playerMass"),
                    0.1, 100, 0.5, false, server -> PLAYER_MASS.get(), (server, value) -> PLAYER_MASS.set(value));
            page.doubleField("gdynworld:physics.footGrip", section("physics.footGrip"), label("physics.footGrip"), hint("physics.footGrip"),
                    0, 10, 0.25, false, server -> FOOT_GRIP.get(), (server, value) -> FOOT_GRIP.set(value));
            page.doubleField("gdynworld:physics.air", section("physics.air"), label("physics.air"), hint("physics.air"),
                    0, 2, 0.02, false, server -> AIR.get(), (server, value) -> AIR.set(value));
            page.doubleField("gdynworld:physics.water", section("physics.water"), label("physics.water"), hint("physics.water"),
                    0, 10, 0.05, false, server -> WATER.get(), (server, value) -> WATER.set(value));
            String path = "balance.tntPower";
            page.doubleField("gdynworld:" + path, section(path), label(path), hint(path),
                    0, 16, 0.25, false, server -> TNT_POWER.get(), (server, value) -> TNT_POWER.set(value));
        });
    }

    private static void bool(ServerSettings.PageBuilder page, String path, ModConfigSpec.BooleanValue value) {
        page.boolField("gdynworld:" + path, section(path), label(path), hint(path),
                false, server -> value.get(), (server, next) -> value.set(next));
    }

    private static void integer(ServerSettings.PageBuilder page, String path, ModConfigSpec.IntValue value, int min, int max, int step) {
        page.intField("gdynworld:" + path, section(path), label(path), hint(path),
                min, max, step, false, server -> value.get(), (server, next) -> value.set(next));
    }

    private static Component section(String path) {
        return Component.translatable("config.gdynworld.server.core." + path.substring(0, path.indexOf('.')));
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

    public static boolean physicsStress() {
        return !SPEC.isLoaded() || PHYSICS_STRESS.get();
    }

    public static double playerMass() {
        return SPEC.isLoaded() ? PLAYER_MASS.get() : 2;
    }

    public static double airWeight() {
        return SPEC.isLoaded() ? AIR.get() : 0.05;
    }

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
