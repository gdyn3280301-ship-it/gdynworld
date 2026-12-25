package render;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.far.FarTerrain;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 视野远景。要真的地形：{@code LORDERA_TEST_WORLD=normal python test/run.py FarTest --view}，平坦世界里跳过。 */
public class FarTest extends ScriptTest {
    static final int CX = 0, CZ = 0;

    static void client(Runnable r) {
        Minecraft.getInstance().submit(r).join();
    }

    static String stats() {
        return Minecraft.getInstance().submit(FarTerrain::stats).join();
    }

    static void go(ServerPlayer eye, ServerLevel level, double x, double y, double z) {
        eye.teleportTo(level, x, y, z, 0, 30);
    }

    /** 平地上远景和原版接得上，没有一条条的泥土色。平坦世界里跑。 */
    @Test(timeout = 4000)
    @Coroutine
    public void flat(TestSite t) {
        if (t.eye() == null || "normal".equals(System.getenv("LORDERA_TEST_WORLD"))) return;
        ServerPlayer eye = (ServerPlayer) t.eye();
        ServerLevel level = t.level().getServer().overworld();
        level.setDayTime(5000);
        int cx = (int) (System.nanoTime() / 1000 % 40) * 5000 + 20000;
        double y = level.getMinBuildHeight() + 24;
        go(eye, level, cx, y, 3000);
        client(() -> {
            GdynClientConfig.setFarTerrain(true);
            GdynClientConfig.setFarDistance(64);
        });
        sleep(500);
        t.note("far", stats());
        Vec3 at = new Vec3(cx, y, 3000);
        t.shot("flat", at, at.add(100, -18, 60));
        CelestialTest.set("enabled", 1);
        for (int wait : new int[]{2, 20, 60, 150}) {
            sleep(wait);
            t.shot("shaded " + wait, at, at.add(100, -18, 60));
        }
        CelestialTest.set("enabled", 0);
        client(() -> GdynClientConfig.setFarTerrain(false));
    }

    /** 一步没走也要有远景：先粗后细，远处被改了会更新。 */
    @Test(timeout = 12000)
    @Coroutine
    public void unexplored(TestSite t) {
        if (t.eye() == null || !"normal".equals(System.getenv("LORDERA_TEST_WORLD"))) return;
        CelestialTest.set("enabled", 0);
        ServerPlayer eye = (ServerPlayer) t.eye();
        ServerLevel level = t.level();
        level.setDayTime(5000);
        int cx = (int) (System.nanoTime() / 1000 % 40) * 5000 + 20000, cz = 3000;   // 每次换个没去过的地方
        int ground = level.getChunkSource().getGenerator().getBaseHeight(cx, cz, net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, level, level.getChunkSource().randomState());
        double y = ground + 60;
        go(eye, level, cx, y, cz);
        client(() -> {
            GdynClientConfig.setFarTerrain(true);
            GdynClientConfig.setFarDistance(96);
        });
        Vec3 high = new Vec3(cx, y, cz);
        for (int s = 1; s <= 5; s++) {
            sleep(s == 1 ? 160 : 300);
            t.note("stage " + s, stats());
            t.shot("stage " + s, high, high.add(100, -20, 30));
        }
        t.shot("north", high, high.add(20, -20, -100));
        t.shot("west", high, high.add(-100, -20, 10));
        t.shot("down", high.add(0, 60, 0), high.add(60, 0, 40));
        sleep(60);
        t.shot("down later", high.add(0, 60, 0), high.add(60, 0, 40));
        RenderTest.time(t, "frame", 3);
        client(() -> GdynClientConfig.setFarTerrain(false));
    }

    @Test(timeout = 12000)
    @Coroutine
    public void views(TestSite t) {
        if (t.eye() == null || !"normal".equals(System.getenv("LORDERA_TEST_WORLD"))) return;
        CelestialTest.set("enabled", 0);
        ServerPlayer eye = (ServerPlayer) t.eye();
        ServerLevel level = t.level();
        level.setDayTime(5000);
        client(() -> {
            GdynClientConfig.setFarTerrain(true);
            GdynClientConfig.setFarDistance(64);
        });
        // 一圈圈走开，把周围一千多格都记下来
        for (int ring = 0; ring <= 2; ring++) for (int i = -ring; i <= ring; i++) for (int j = -ring; j <= ring; j++) {
            if (Math.max(Math.abs(i), Math.abs(j)) != ring) continue;
            go(eye, level, CX + i * 230, 180, CZ + j * 230);
            sleep(110);
        }
        t.note("captured", stats());
        go(eye, level, CX, 180, CZ);
        sleep(160);
        Vec3 high = new Vec3(CX, 170, CZ);
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, CX, CZ);
        Vec3 low = new Vec3(CX, ground + 12, CZ);
        for (int on = 1; on >= 0; on--) {
            boolean v = on == 1;
            client(() -> GdynClientConfig.setFarTerrain(v));
            sleep(on == 1 ? 40 : 60);
            String n = on == 1 ? "on" : "off";
            t.shot(n + " east", high, high.add(100, -25, 30));
            t.shot(n + " north", high, high.add(20, -25, -100));
            t.shot(n + " south west", high, high.add(-80, -40, 80));
            t.shot(n + " ground", low, low.add(100, -2, 10));
            t.note(n, stats());
            RenderTest.time(t, "frame " + n, 5);
        }
        client(() -> GdynClientConfig.setFarTerrain(true));
        sleep(200);
        t.note("reopened", stats());
        CelestialTest.set("enabled", 1);
        sleep(60);
        t.shot("shaded east", high, high.add(100, -25, 30));
        t.shot("shaded south west", high, high.add(-80, -40, 80));
        t.shot("shaded ground", low, low.add(100, -2, 10));
        RenderTest.time(t, "frame shaded", 5);
        CelestialTest.set("enabled", 0);
        sleep(20);
        for (int i = 0; i < 5; i++) {
            Vec3 at = high.add(i * 23, -20, i * 6);
            go(eye, level, at.x, at.y, at.z);
            sleep(3);
            t.shot("fly " + i, at, at.add(100, -30, 30));
        }
        level.setDayTime(12800);
        sleep(20);
        t.shot("dusk", high, high.add(-100, -20, 20));
        level.setDayTime(18000);
        sleep(20);
        t.shot("night", high, high.add(100, -25, 30));
        level.setDayTime(5000);
        ServerLevel end = level.getServer().getLevel(Level.END);
        go(eye, end, 0, 90, 60);
        sleep(140);
        t.note("end", stats());
        go(eye, level, CX, 180, CZ);
        sleep(140);
        t.note("back", stats());
        t.shot("back", high, high.add(100, -25, 30));
        client(() -> GdynClientConfig.setFarTerrain(false));
    }
}
