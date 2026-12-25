package com.gaodynasty.gdynworld.internal.far;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.chunk.ChunkConfig;
import com.gaodynasty.gdynworld.internal.chunk.ChunkSteps;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 服务端的远景：玩家要哪块就在低优先级线程上做哪块（去过的读存档，没去过的 {@link FarGenerator} 现算），
 * 玩家看不见的远处被改了就把那个区块重新发过去。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class FarServer {
    /** 每人同时排着的块数，多要的直接退回。 */
    public static final int PER_PLAYER = 8;
    private static final int REACH = 256 * 16 + 1024, FLUSH = 100, PUSHES = 24;

    private static final class Viewer {
        final AtomicInteger waiting = new AtomicInteger();
        long last;
        final AtomicLong tiles = new AtomicLong();
    }

    private static final Map<UUID, Viewer> VIEWERS = new HashMap<>();
    private static final Map<ServerLevel, FarGenerator> GENERATORS = com.gaodynasty.gdynworld.api.script.PerLevel.map();
    private static final Map<ServerLevel, LongLinkedOpenHashSet> DIRTY = com.gaodynasty.gdynworld.api.script.PerLevel.map();
    private static ThreadPoolExecutor pool;
    private static int ticks;
    private static final AtomicLong nanos = new AtomicLong(), made = new AtomicLong(), readBack = new AtomicLong();

    private FarServer() {}

    private static ThreadPoolExecutor pool() {
        int n = GdynServerConfig.farThreads();
        if (pool == null) {
            pool = new ThreadPoolExecutor(n, n, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
                var t = new Thread(r, "Lordera far generation");
                t.setPriority(Thread.MIN_PRIORITY);
                t.setDaemon(true);
                return t;
            });
            pool.allowCoreThreadTimeOut(true);
        } else if (pool.getCorePoolSize() != n) {
            pool.setMaximumPoolSize(Math.max(n, pool.getCorePoolSize()));
            pool.setCorePoolSize(n);
            pool.setMaximumPoolSize(n);
        }
        return pool;
    }

    static void ask(ServerPlayer player, FarNet.Ask p) {
        ServerLevel level = player.serverLevel();
        boolean fine = p.level() == 0;
        double size = (double) FarData.SIZE * (1 << p.level());
        if (!GdynServerConfig.farGenerate() || !level.dimension().location().equals(p.dimension()) || !fine && p.level() != 3
                || Math.max(Math.abs((p.x() + 0.5) * size - player.getX()), Math.abs((p.z() + 0.5) * size - player.getZ())) > REACH || level.dimensionType().hasCeiling()) {
            refuse(player, p);
            return;
        }
        Viewer v = VIEWERS.computeIfAbsent(player.getUUID(), u -> new Viewer());
        v.last = level.getServer().getTickCount();
        if (v.waiting.get() >= PER_PLAYER) {
            refuse(player, p);
            return;
        }
        var g = GENERATORS.computeIfAbsent(level, FarGenerator::new);
        if (!fine && !g.canRough()) {
            refuse(player, p);
            return;
        }
        v.waiting.incrementAndGet();
        pool().execute(() -> {
            byte[] data = null;
            long start = System.nanoTime();
            try {
                // 近处的还没好就先让一让，读盘和处理器都是同一份
                for (int i = 0; i < 60 && ChunkConfig.farWaits() && ChunkSteps.nearBusy(level); i++) java.util.concurrent.locks.LockSupport.parkNanos(50_000_000);
                if (player.hasDisconnected() || player.serverLevel() != level) return;
                var out = new FarData();
                if (fine) fine(level, g, p, out);
                else g.rough(p.x(), p.z(), p.level(), out);
                data = out.write();
            } catch (Throwable t) {
                LogUtils.getLogger().error("Far terrain {} {} level {} could not be generated", p.x(), p.z(), p.level(), t);
            } finally {
                nanos.addAndGet(System.nanoTime() - start);
                v.waiting.decrementAndGet();
                if (!player.hasDisconnected()) {
                    if (data == null) refuse(player, p);
                    else PacketDistributor.sendToPlayer(player, new FarNet.Reply(p.dimension(), p.level(), p.x(), p.z(), FarNet.WANTED, data));
                }
            }
            v.tiles.incrementAndGet();
        });
    }

    private static void refuse(ServerPlayer player, FarNet.Ask p) {
        PacketDistributor.sendToPlayer(player, new FarNet.Reply(p.dimension(), p.level(), p.x(), p.z(), FarNet.REFUSED, new byte[0]));
    }

    /** 存档里有的照存档，剩下的生成。 */
    private static void fine(ServerLevel level, FarGenerator g, FarNet.Ask p, FarData out) {
        int left = p.mask();
        for (int i = 0; i < 16; i++) if ((left >> i & 1) != 0) {
            int x = (p.x() << 2) + (i & 3), z = (p.z() << 2) + (i >> 2);
            if (FarZone.far(x, z)) {   // 船上方块住的地方
                left &= ~(1 << i);
                continue;
            }
            var tag = level.getChunkSource().chunkMap.read(new ChunkPos(x, z)).join();
            if (tag.isEmpty() || tag.get().getInt("DataVersion") != SharedConstants.getCurrentVersion().getDataVersion().getVersion()) continue;
            var c = FarChunk.read(level, x, z, tag.get());
            if (c == null) continue;
            c.into(out);
            left &= ~(1 << i);
            readBack.incrementAndGet();
        }
        if (left != 0) {
            g.fine(p.x(), p.z(), left, out);
            made.addAndGet(Integer.bitCount(left));
        }
    }

    // ---- 远处被改了 ----

    public static void blockChanged(ServerLevel level, BlockPos pos) {
        if (VIEWERS.isEmpty() || Thread.currentThread() != level.getServer().getRunningThread() || FarZone.far(pos.getX() >> 4, pos.getZ() >> 4)) return;
        DIRTY.computeIfAbsent(level, l -> new LongLinkedOpenHashSet()).add(ChunkPos.asLong(pos));
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post event) {
        if (++ticks % FLUSH != 0 || VIEWERS.isEmpty()) return;
        int now = event.getServer().getTickCount();
        VIEWERS.values().removeIf(v -> now - v.last > 20 * 60 * 20);
        for (var e : DIRTY.entrySet()) {
            ServerLevel level = e.getKey();
            var dirty = e.getValue();
            for (int n = 0; n < PUSHES && !dirty.isEmpty(); ) {
                long key = dirty.removeFirstLong();
                int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                var to = new java.util.ArrayList<ServerPlayer>();
                for (ServerPlayer p : level.players())
                    if (VIEWERS.containsKey(p.getUUID()) && p.chunkPosition().getChessboardDistance(x, z) * 16 < REACH && !p.getChunkTrackingView().contains(x, z)) to.add(p);
                if (to.isEmpty()) continue;
                n++;
                var copy = FarChunk.copy(level, chunk);
                pool().execute(() -> {
                    var out = new FarData();
                    copy.into(out);
                    var reply = new FarNet.Reply(level.dimension().location(), 0, x >> 2, z >> 2, FarNet.CHANGED, out.write());
                    for (ServerPlayer p : to) if (!p.hasDisconnected()) PacketDistributor.sendToPlayer(p, reply);
                });
            }
        }
        DIRTY.values().removeIf(LongLinkedOpenHashSet::isEmpty);
    }

    @SubscribeEvent
    static void left(PlayerEvent.PlayerLoggedOutEvent event) {
        VIEWERS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    static void stopping(ServerStoppingEvent event) {
        if (pool != null) pool.shutdownNow();
        pool = null;
        VIEWERS.clear();
        GENERATORS.clear();
        DIRTY.clear();
    }

    public static String stats() {
        var split = new StringBuilder();
        for (var g : GENERATORS.values()) for (int i = 0; i < 4; i++) split.append(i == 0 ? "biomes " : i == 1 ? ", terrain " : i == 2 ? ", decoration " : ", scan ").append(g.spent.get(i) / 100_000_000 / 10.0);
        return split + " s; generated %d chunks, read %d from the save, %.1f s of thread time, %d waiting".formatted(made.get(), readBack.get(), nanos.get() / 1e9, pool == null ? 0 : pool.getQueue().size() + pool.getActiveCount());
    }
}
