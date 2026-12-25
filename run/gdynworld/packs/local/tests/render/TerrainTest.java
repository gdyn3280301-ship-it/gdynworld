package render;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 地形合批：正常地形里开和关画出来要一样，再比谁快。{@code LORDERA_TEST_WORLD=normal python test/run.py TerrainTest --view} */
public class TerrainTest extends ScriptTest {
    static <T> T client(java.util.function.Supplier<T> what) { return Minecraft.getInstance().submit(what).join(); }

    static int[] pixels() {
        return client(() -> {
            try (NativeImage i = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
                return i.getPixelsRGBA();
            }
        });
    }

    /** 差得明显的像素占百分之几。 */
    static double differs(int[] a, int[] b) {
        int n = 0;
        for (int i = 0; i < a.length; i++) {
            int d = 0;
            for (int s = 0; s < 24; s += 8) d = Math.max(d, Math.abs((a[i] >> s & 255) - (b[i] >> s & 255)));
            if (d > 12) n++;
        }
        return 100.0 * n / a.length;
    }

    static void look(ServerPlayer eye, Vec3 from, double yaw, double pitch) {
        eye.connection.teleport(from.x, from.y - eye.getEyeHeight(), from.z, (float) yaw, (float) pitch);
    }

    /** 周围还没建好：{连着好了几次, 问了几次}。 */
    static boolean building(int[] c) {
        c[0] = client(() -> Minecraft.getInstance().levelRenderer.hasRenderedAllSections()) ? c[0] + 1 : 0;
        return c[0] < 6 && c[1]++ < 300;
    }

    static void batches(boolean on) {
        client(() -> {
            GdynClientConfig.setTerrainBatches(on);
            return 0;
        });
    }

    /** 密林里树冠里面的面不画，快多少、看不看得出来。 */
    @Test(timeout = 6000)
    @Coroutine
    public void leaves(TestSite t) {
        if (t.eye() == null || !"normal".equals(System.getenv("LORDERA_TEST_WORLD"))) return;
        CelestialTest.set("enabled", 0);
        ServerPlayer eye = (ServerPlayer) t.eye();
        eye.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        t.level().setDayTime(5000);
        client(() -> { Minecraft.getInstance().options.renderDistance().set(12); return 0; });
        int ground = t.level().getChunk(0, 0).getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 0, 0);
        Vec3 at = new Vec3(0.5, ground + 14, 0.5);
        look(eye, at, 0, 20);
        sleep(300);
        double[][] ms = new double[2][3];
        for (int round = 0; round < 3; round++) for (int on = 0; on < 2; on++) {
            boolean v = on == 1;
            client(() -> { com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setCullLeaves(v); return 0; });
            sleep(5);
            for (int[] c = {0, 0}; building(c); ) sleep(4);
            look(eye, at, 0, 20);
            sleep(20);
            for (int[] c = {0, 0}; building(c); ) sleep(4);
            if (round == 0) t.screenShot(v ? "culled" : "all");
            double[] f = RenderTest.frames(4);
            ms[on][round] = f[f.length / 2];
            if (round == 0) t.note(v ? "culled memory" : "all memory", client(Regions::bytes) / 1048576 + " MB");
        }
        for (double[] m : ms) Arrays.sort(m);
        t.note("all ms", ms[0][1]);
        t.note("culled ms", ms[1][1]);
    }

    @Test(timeout = 12000)
    @Coroutine
    public void normal(TestSite t) {
        if (t.eye() == null || !"normal".equals(System.getenv("LORDERA_TEST_WORLD"))) return;
        CelestialTest.set("enabled", 0);
        ServerPlayer eye = (ServerPlayer) t.eye();
        eye.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        t.level().setDayTime(5000);
        t.level().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, t.level().getServer());
        t.level().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING).set(0, t.level().getServer());
        client(() -> {
            Minecraft.getInstance().options.renderDistance().set(12);
            Minecraft.getInstance().options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
            return 0;
        });
        int ground = t.level().getChunk(500 >> 4, 500 >> 4).getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 500 & 15, 500 & 15);
        Vec3 at = new Vec3(500.5, ground + 24, 500.5);
        look(eye, at, 0, 25);
        sleep(300);
        client(() -> { Minecraft.getInstance().level.tickRateManager().setFrozen(true); return 0; });   // 水和海草不动
        double[][] ms = new double[2][3];
        int[][][] seen = new int[2][4][];
        for (int round = 0; round < 3; round++) for (int on = 0; on < 2; on++) {
            batches(on == 1);
            sleep(5);
            for (int[] c = {0, 0}; building(c); ) sleep(4);
            if (round == 0) for (int v = 0; v < 4; v++) {
                look(eye, at, v * 90, v == 3 ? 80 : 20);
                sleep(20);
                for (int[] c = {0, 0}; building(c); ) sleep(4);
                seen[on][v] = pixels();
                t.screenShot((on == 1 ? "batched " : "vanilla ") + v);
            }
            look(eye, at, 0, 20);
            sleep(20);
            for (int[] c = {0, 0}; building(c); ) sleep(4);
            double[] f = RenderTest.frames(3);
            ms[on][round] = f[f.length / 2];
            if (round == 0 && on == 1) t.note("memory", client(Regions::bytes) / 1048576 + " MB");
        }
        client(() -> { Minecraft.getInstance().level.tickRateManager().setFrozen(false); return 0; });
        for (double[] m : ms) Arrays.sort(m);
        t.note("vanilla ms", ms[0][1]);
        t.note("batched ms", ms[1][1]);
        for (int v = 0; v < 4; v++) t.expect("view " + v + " differs %", differs(seen[0][v], seen[1][v])).below(1.5);
    }

    /** 周围全部重新编译一遍要多久。 */
    @Test(timeout = 6000)
    @Coroutine
    public void rebuild(TestSite t) {
        if (t.eye() == null || !"normal".equals(System.getenv("LORDERA_TEST_WORLD"))) return;
        ServerPlayer eye = (ServerPlayer) t.eye();
        eye.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        look(eye, new Vec3(500.5, 100, 500.5), 0, 25);
        sleep(200);
        for (int on = 0; on < 2; on++) {
            batches(on == 1);
            double[] ms = new double[5];
            for (int i = 0; i < 5; i++) ms[i] = client(() -> {
                var dispatcher = Minecraft.getInstance().levelRenderer.getSectionRenderDispatcher();
                var cache = new net.minecraft.client.renderer.chunk.RenderRegionCache();
                long from = System.nanoTime();
                for (int x = 28; x < 34; x++) for (int z = 28; z < 34; z++) for (int y = -4; y < 6; y++) {
                    var s = dispatcher.new RenderSection(0, x << 4, y << 4, z << 4);
                    dispatcher.rebuildSectionSync(s, cache);
                    dispatcher.uploadAllPendingUploads();
                    s.releaseBuffers();
                }
                return (System.nanoTime() - from) / 1e6;
            });
            Arrays.sort(ms);
            t.note(on == 1 ? "batched, 360 sections ms" : "vanilla, 360 sections ms", ms[2]);
        }
    }
}
