package bench;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.slot.dimension.DimensionSlots;
import com.gaodynasty.gdynworld.internal.chunk.ChunkConfig;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 高速跑图：正常地形、固定种子、按真实节拍。只在 {@code run.py --bench} 时真的跑。 */
public class ChunkTest extends ScriptTest {
    static final int VIEW = 10;
    static final long TICK = 50_000_000;

    /** 一个正常地形的世界，加一个能按路线飞的玩家。 */
    static final class Lab {
        static int next;
        final MinecraftServer server;
        final ServerLevel level;
        final TestPlayer player;
        final Consumer<ChunkEvent.Load> loads = this::loaded;
        int made, read;
        long deadline;
        double[] busy = new double[4000];
        int ticks;
        double longest;
        double[] front = new double[4000];

        Lab(TestSite t, long seed) {
            server = t.level().getServer();
            var stem = server.registryAccess().registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.NORMAL).value().overworld().orElseThrow();
            var key = ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("gdynworld", "arena/bench" + next++));
            var original = server.getWorldData().worldGenOptions();
            set(server.getWorldData(), "worldOptions", new WorldOptions(seed, true, false));
            try {
                level = DimensionSlots.createLevel(server, key, stem.type(), stem.generator());
            } finally {
                set(server.getWorldData(), "worldOptions", original);
            }
            level.getChunkSource().setViewDistance(VIEW);
            level.getChunkSource().setSimulationDistance(VIEW);
            NeoForge.EVENT_BUS.addListener(ChunkEvent.Load.class, loads);
            player = t.player(0, 2, 0);
            player.raw().updateOptions(new ClientInformation("en_us", VIEW, ChatVisiblity.FULL, true, 0, HumanoidArm.RIGHT, false, false));
        }

        static Field field(Class<?> c, String name) {
            for (; c != null; c = c.getSuperclass()) try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException up) { /* 上一层找 */ }
            throw new IllegalStateException(name);
        }

        static void set(Object o, String name, Object value) {
            try {
                field(o.getClass(), name).set(o, value);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        void loaded(ChunkEvent.Load e) {
            if (e.getLevel() != level) return;
            if (e.isNewChunk()) made++;
            else read++;
        }

        void enter(double x, double z) {
            var p = player.raw();
            p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            p.getAbilities().flying = true;
            p.teleportTo(level, x, 200, z, 0, 0);
            deadline = System.nanoTime();
            tickBegan = 0;
            clear();
        }

        void clear() {
            made = read = ticks = 0;
            seen = 0;
            longest = 0;
        }

        long tickBegan;
        double seen;

        /** 走完这一刻剩下的时间，和原版等下一刻时一样处理区块的活。 */
        void pace(double x, double z) {
            long now = System.nanoTime();
            double ms = tickBegan == 0 ? 0 : (now - tickBegan) / 1e6;
            if (deadline < now - 10 * TICK) deadline = now;
            deadline += TICK;
            set(server, "nextTickTimeNanos", deadline);
            longest = Math.max(longest, ms);
            while ((now = System.nanoTime()) < deadline) {
                if (server.pollTask()) {
                    double one = (System.nanoTime() - now) / 1e6;
                    ms += one;
                    longest = Math.max(longest, one);
                } else LockSupport.parkNanos(100_000);
            }
            tickBegan = System.nanoTime();
            var p = player.raw();
            p.setDeltaMovement(Vec3.ZERO);
            p.moveTo(x, 200, z);
            p.connection.resetPosition();
            level.getChunkSource().move(p);
            p.connection.chunkSender.onChunkBatchReceivedByClient(64);
            int cx = (int) Math.floor(x) >> 4, cz = (int) Math.floor(z) >> 4, n = 0;
            while (n <= VIEW && level.getChunkSource().getChunkNow(cx + n, cz) != null) n++;
            if (ticks < busy.length) {
                front[ticks] = n;
                if (ticks % 10 == 0) seen += have(cx, cz) / (double) ((2 * VIEW + 1) * (2 * VIEW + 1));
                busy[ticks++] = ms;
            }
        }

        int have(int cx, int cz) {
            int n = 0;
            for (int x = -VIEW; x <= VIEW; x++) for (int z = -VIEW; z <= VIEW; z++) if (level.getChunkSource().getChunkNow(cx + x, cz + z) != null) n++;
            return n;
        }

        String stats() {
            double[] b = Arrays.copyOf(busy, ticks), f = Arrays.copyOf(front, ticks);
            double sum = Arrays.stream(b).sum(), ahead = Arrays.stream(f).average().orElse(0);
            long blind = Arrays.stream(f).filter(v -> v < 2).count();
            Arrays.sort(b);
            return "made %.1f/s, read %.1f/s, main %.1f ms/tick, p99 %.1f, longest %.1f, ahead %.1f, blind %d%%, view %.0f%%".formatted(made * 20.0 / ticks, read * 20.0 / ticks, sum / ticks, b[(int) (ticks * 0.99)], longest, ahead, blind * 100 / ticks, seen * 100 / ((ticks + 9) / 10));
        }

        void close() {
            NeoForge.EVENT_BUS.unregister(loads);
            player.raw().teleportTo(server.overworld(), 0, 200, 0, 0, 0);
            DimensionSlots.unloadLevel(server, level, true);
        }

        /** 飞行结束时还有生成、照明和写盘任务。临时世界仍在服务器轮询列表时先排空。 */
        void finishFlight(String mode) {
            NeoForge.EVENT_BUS.unregister(loads);
            player.raw().teleportTo(server.overworld(), 0, 200, 0, 0, 0);
            var chunks = level.getChunkSource();
            long start = System.nanoTime();
            while (chunks.chunkMap.hasWork()) {
                if (System.nanoTime() - start > 60_000_000_000L) {
                    throw new IllegalStateException("ChunkTest.flight drain stalled: " + mode + " "
                            + level.dimension().location() + " " + level.gatherChunkSourceStats());
                }
                chunks.removeTicketsOnClosing();
                chunks.tick(() -> true, false);
                long until = System.nanoTime() + 1_000_000L;
                do {
                    // 此时本刻预算通常已经用完，server.pollTask 可能跳过所有区块队列。
                    boolean progress = chunks.pollTask();
                    if (!server.pollTask() && !progress) LockSupport.parkNanos(100_000L);
                } while (System.nanoTime() < until);
            }
            DimensionSlots.unloadLevel(server, level, true);
        }
    }

    private static Runnable restoreModes() {
        int tickets = ChunkConfig.IN_FLIGHT.get(), threads = ChunkConfig.THREADS.get();
        boolean parallel = ChunkConfig.PARALLEL.get(), storage = ChunkConfig.STORAGE.get();
        boolean ahead = ChunkConfig.AHEAD.get(), noise = ChunkConfig.NOISE.get();
        return () -> {
            ChunkConfig.IN_FLIGHT.set(tickets);
            ChunkConfig.THREADS.set(threads);
            ChunkConfig.PARALLEL.set(parallel);
            ChunkConfig.STORAGE.set(storage);
            ChunkConfig.AHEAD.set(ahead);
            ChunkConfig.NOISE.set(noise);
            ChunkModes.apply();
        };
    }

    /** 每种开法各开一个新世界（种子一样），填满视野后每秒 44 格往前飞。先热身，再正反各跑一遍。 */
    @Test(sizeX = 8, sizeZ = 8, timeout = 60000)
    @Coroutine
    public void flight(TestSite t) {
        if (!t.benching()) return;
        Runnable restore = restoreModes();
        own(() -> restore.run());
        String[] modes = ChunkModes.wanted("vanilla,n32+par+noise+io+ahead");
        for (int run = 0; run <= modes.length * 2; run++) {
            int m = run - 1;
            String mode = modes[run == 0 ? modes.length - 1 : m < modes.length ? m : modes.length * 2 - 1 - m];
            ChunkModes.set(mode);
            ChunkModes.apply();
            Lab lab = new Lab(t, 20261224);
            lab.enter(8, 8);
            for (int i = 0; i < 80; i++) {
                lab.pace(8, 8);
                sleep(1);
            }
            lab.clear();
            double x = 8;
            for (int i = 0; i < 240; i++) {
                lab.pace(x += 2.2, 8);
                sleep(1);
            }
            t.note(mode + (run == 0 ? " warm" : m < modes.length ? " 1" : " 2"), lab.stats());
            lab.finishFlight(mode);
            sleep(5);
        }
    }
}
