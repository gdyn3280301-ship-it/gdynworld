package com.gaodynasty.gdynworld.internal.testing;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.profile.Report;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** 跑分的服务端这半：每刻多久。有画面就和客户端那半同时量。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class TickBench {
    private static final int ROUNDS = 5;
    private static @Nullable TickBench now;
    private static long began;

    private final double[] ms;
    private final CompletableFuture<JsonObject> done = new CompletableFuture<>();
    private final @Nullable CompletableFuture<JsonObject> client;
    private int n;

    private TickBench(int ticks, @Nullable CompletableFuture<JsonObject> client) {
        ms = new double[ticks];
        this.client = client;
    }

    /** 没要跑分时马上做完，给 null。 */
    public static CompletableFuture<JsonObject> run(MinecraftServer server, Vec3 from, Vec3 to, double seconds, @Nullable Consumer<Boolean> toggle) {
        if (!Shots.benching) return CompletableFuture.completedFuture(null);
        if (now != null) throw new IllegalStateException("Another bench is still running, await it first");
        var camera = Shots.camera;
        now = camera == null ? new TickBench((int) Math.max(ROUNDS, seconds * 20), null) : new TickBench((int) (seconds * 20) + 2400, camera.bench(from, to, seconds, toggle));
        return now.done;
    }

    static void close() {
        now = null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void before(ServerTickEvent.Pre event) {
        if (now != null) began = System.nanoTime();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void after(ServerTickEvent.Post event) {
        TickBench b = now;
        if (b == null) return;
        if (began != 0 && b.n < b.ms.length) b.ms[b.n++] = (System.nanoTime() - began) / 1e6;
        if (b.client == null ? b.n < b.ms.length : !b.client.isDone()) return;
        now = null;
        began = 0;
        double[] all = Arrays.copyOf(b.ms, b.n);
        var out = b.client == null ? new JsonObject() : b.client.join();
        JsonObject tick = Report.stats(all);
        var rounds = new JsonArray();
        for (int i = 0; i < ROUNDS && all.length >= ROUNDS; i++) {
            double[] part = Arrays.copyOfRange(all, all.length * i / ROUNDS, all.length * (i + 1) / ROUNDS);
            Arrays.sort(part);
            rounds.add(Math.round(part[part.length / 2] * 1000) / 1000.0);
        }
        out.add("tick", tick);
        out.add("tickRounds", rounds);
        b.done.complete(out);
    }
}
