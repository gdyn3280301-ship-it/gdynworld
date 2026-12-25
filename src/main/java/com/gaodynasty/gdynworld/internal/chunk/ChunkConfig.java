package com.gaodynasty.gdynworld.internal.chunk;

import com.gaodynasty.gdynworld.GdynWorld;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** 区块加载和生成的各个开关。全关就是原版。每刻把设置抄到普通字段里，生成线程直接读。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ChunkConfig {
    /** 原版写死的数：玩家周围同时放几个区块进场。 */
    public static final int VANILLA_IN_FLIGHT = 4;

    public static ModConfigSpec.IntValue IN_FLIGHT, THREADS;
    public static ModConfigSpec.BooleanValue PARALLEL, STORAGE, AHEAD, NOISE, FAR_WAITS;

    static int inFlight = VANILLA_IN_FLIGHT, threads;
    static boolean parallel, storage, ahead, noise, farWaits;

    private ChunkConfig() {}

    public static void define(ModConfigSpec.Builder b) {
        b.push("chunks");
        IN_FLIGHT = b.comment("How many chunks around players are let in at the same time. Vanilla is 4, which leaves most CPU cores idle").defineInRange("inFlight", 16, VANILLA_IN_FLIGHT, 256);
        PARALLEL = b.comment("Run the generation steps vanilla does one at a time (surface, caves, decoration) on several threads. Chunks that could touch each other never run together").define("parallel", false);
        THREADS = b.comment("Threads for generating terrain. 0 = decide from the CPU, leaving some cores for drawing in single player").defineInRange("threads", 0, 0, 64);
        STORAGE = b.comment("Pack and unpack saved chunks in the background instead of on the server thread. The files stay the same").define("asyncStorage", true);
        AHEAD = b.comment("Load the chunks in front of fast moving players first").define("ahead", true);
        NOISE = b.comment("Do not repeat interpolation steps that give the same result. Terrain stays exactly the same").define("fastNoise", true);
        FAR_WAITS = b.comment("Far terrain waits while chunks near players are still loading").define("farWaits", true);
        b.pop();
    }

    @SubscribeEvent
    static void starting(ServerAboutToStartEvent event) {
        refresh();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void tick(ServerTickEvent.Pre event) {
        refresh();
    }

    public static void refresh() {
        inFlight = IN_FLIGHT.get();
        parallel = PARALLEL.get();
        threads = THREADS.get();
        storage = STORAGE.get();
        ahead = AHEAD.get();
        noise = NOISE.get();
        farWaits = FAR_WAITS.get();
    }

    public static int inFlight() {
        return inFlight;
    }

    public static boolean noise() {
        return noise;
    }

    public static boolean storage() {
        return storage;
    }

    public static boolean farWaits() {
        return farWaits;
    }
}
