package npc;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 自动存档分着做：最慢一刻变短，东西照样写进文件。 */
public class VanillaLoadTest extends ScriptTest {
    @Test(sizeX = 48, sizeZ = 48, timeout = 6000)
    @Coroutine
    public void autosave(TestSite t) {
        ServerLevel level = t.level();
        MinecraftServer server = level.getServer();
        for (int i = 0; i < 1500; i++) {
            var pig = t.spawn(EntityType.PIG, i % 46 - 23, 1, i / 46 - 16);
            pig.setNoAi(true);
        }
        sleep(40);
        server.saveEverything(true, true, true);
        var cell = t.block(0, 0, 0);
        t.set(0, 0, 0, Blocks.DIAMOND_BLOCK.defaultBlockState());
        sleep(220);
        long before = System.nanoTime();
        server.saveEverything(true, false, false);
        double whole = (System.nanoTime() - before) / 1e6;
        // 原版同一个区块十秒内不存第二次，按真实时间算
        long until = System.currentTimeMillis() + 10500;
        while (System.currentTimeMillis() < until) sleep(5);
        t.set(1, 0, 0, Blocks.EMERALD_BLOCK.defaultBlockState());
        t.note("background save cooldown remaining ms", cooldown(level, new ChunkPos(cell.east())));
        due(server);
        double[] spread = new double[230];
        for (int i = 0; i < spread.length; i++) {
            sleep(1);
            spread[i] = last(server);
        }
        double[] idle = new double[230];
        for (int i = 0; i < idle.length; i++) {
            sleep(1);
            idle[i] = last(server);
        }
        java.util.Arrays.sort(spread);
        java.util.Arrays.sort(idle);
        t.note("all at once ms", whole);
        t.note("ticks while spread, p50 p95 worst", String.format("%.1f %.1f %.1f", spread[115], spread[218], spread[229]));
        t.note("ticks without saving, p50 p95 worst", String.format("%.1f %.1f %.1f", idle[115], idle[218], idle[229]));
        CompoundTag saved = level.getChunkSource().chunkMap.read(new ChunkPos(cell.east())).join().orElseThrow();
        t.expect("block in the file", saved.toString().contains("minecraft:emerald_block"));
    }

    /** 八百只生物在有台阶的地上乱走。只记数，用来抓火焰图。 */
    @Test(sizeX = 48, sizeZ = 48, timeout = 1200)
    @Coroutine
    public void crowd(TestSite t) {
        for (int x = -22; x < 22; x += 4) for (int z = -22; z < 22; z += 4) t.set(x, 1, z, Blocks.STONE_SLAB.defaultBlockState());
        t.fill(-23, 1, -23, 23, 3, -23, Blocks.STONE.defaultBlockState());
        t.fill(-23, 1, 23, 23, 3, 23, Blocks.STONE.defaultBlockState());
        t.fill(-23, 1, -23, -23, 3, 23, Blocks.STONE.defaultBlockState());
        t.fill(23, 1, -23, 23, 3, 23, Blocks.STONE.defaultBlockState());
        var kinds = java.util.List.of(EntityType.PIG, EntityType.COW, EntityType.ZOMBIE, EntityType.VILLAGER);
        for (int i = 0; i < 800; i++) t.spawn(kinds.get(i % 4), i % 40 - 20, 2, i / 40 * 2 - 20).setInvulnerable(true);
        sleep(60);
        double[] ms = new double[400];
        for (int i = 0; i < ms.length; i++) {
            sleep(1);
            ms[i] = last(t.level().getServer());
        }
        java.util.Arrays.sort(ms);
        t.note("ticks, p50 p95", String.format("%.1f %.1f", ms[200], ms[380]));
    }

    /** 服务器忙、附近没人时，挑新行为的次数变少；不忙时和原版一样；已经在做的不停。 */
    @Test
    @Coroutine
    public void farMobs(TestSite t) {
        var pig = t.spawn(EntityType.PIG, 0, 1, 0);
        pig.goalSelector.removeAllGoals(g -> true);
        int[] asked = {0}, ran = {0};
        pig.goalSelector.addGoal(5, new net.minecraft.world.entity.ai.goal.Goal() {
            @Override public boolean canUse() { asked[0]++; return false; }
        });
        pig.goalSelector.addGoal(6, new net.minecraft.world.entity.ai.goal.Goal() {
            @Override public boolean canUse() { return true; }
            @Override public boolean requiresUpdateEveryTick() { return true; }
            @Override public void tick() { ran[0]++; }
        });
        sleep(2);
        load("IDLE");
        asked[0] = ran[0] = 0;
        sleep(32);
        t.expect("asked while idle", asked[0]).near(16, 1);
        t.expect("keeps going while idle", ran[0]).near(32, 1);
        load("OVERLOADED");
        asked[0] = ran[0] = 0;
        sleep(32);
        load("IDLE");
        t.expect("asked while overloaded", asked[0]).near(2, 1);
        t.expect("keeps going while overloaded", ran[0]).near(32, 1);
    }

    /** 假装服务器有多忙；两秒内不会自己降下来。 */
    private static void load(String level) {
        try {
            var f = Class.forName("com.gaodynasty.gdynworld.internal.concurrent.LoadMeter").getDeclaredField("level");
            f.setAccessible(true);
            f.set(null, com.gaodynasty.gdynworld.api.script.ServerLoad.Level.valueOf(level));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 服务器卡过以后，攒着的移动一起到：一步 25 格不拉回，一步 60 格还是拉回。 */
    @Test(sizeX = 20)
    @Coroutine
    public void fastMove(TestSite t) {
        var p = t.player(0, 1, 0).raw();
        p.connection.resetPosition();
        sleep(2);
        settle(p);
        step(p, 25);
        t.expect("25 blocks at once", p.getX() - t.at(0, 0, 0).x).near(25, 0.1);
        sleep(2);
        settle(p);
        double was = p.getX();
        step(p, 60);
        t.expect("60 blocks is pulled back", p.getX() - was).near(0, 0.1);
    }

    private static void step(net.minecraft.server.level.ServerPlayer p, double blocks) {
        p.connection.handleMovePlayer(new net.minecraft.network.protocol.game.ServerboundMovePlayerPacket.Pos(p.getX() + blocks, p.getY() + 30, p.getZ(), false));
    }

    /** 假玩家不会回「我传送完了」，替它回。 */
    private static void settle(net.minecraft.server.level.ServerPlayer p) {
        try {
            var f = p.connection.getClass().getDeclaredField("awaitingPositionFromClient");
            f.setAccessible(true);
            f.set(p.connection, null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        p.connection.resetPosition();
    }

    private static double last(MinecraftServer server) {
        return server.getTickTimesNanos()[Math.floorMod(server.getTickCount() - 1, 100)] / 1e6;
    }

    private static long cooldown(ServerLevel level, ChunkPos pos) {
        try {
            var f = net.minecraft.server.level.ChunkMap.class.getDeclaredField("chunkSaveCooldowns");
            f.setAccessible(true);
            var map = (it.unimi.dsi.fastutil.longs.Long2LongMap) f.get(level.getChunkSource().chunkMap);
            return Math.max(0L, map.get(pos.toLong()) - System.currentTimeMillis());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 下一刻就到点。 */
    private static void due(MinecraftServer server) {
        try {
            var f = MinecraftServer.class.getDeclaredField("ticksUntilAutosave");
            f.setAccessible(true);
            f.setInt(server, 1);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
