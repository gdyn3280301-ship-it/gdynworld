package space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.Random;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 很多错开的层一起在眼前时一帧多久。0 层是空场地；负数是同样多的方块直接放进世界，带 .5 的是会动的物体（一段一段分开画），拿来对照。 */
public class LayerDrawBench extends ScriptTest {
    private static final Block[] KINDS = {Blocks.OAK_PLANKS, Blocks.STONE_BRICKS, Blocks.OAK_STAIRS, Blocks.GLASS, Blocks.WHITE_WOOL, Blocks.OAK_FENCE};

    @Test(sizeX = 56, sizeZ = 56, timeout = 1200, values = {0, 256.5, 256, 1024, -1024})
    @Coroutine
    public void frame(TestSite t, double count) {
        if (t.eye() == null) return;
        int n = (int) Math.abs(count);
        Random r = new Random(5);
        // 一层 12 个方块，格子铺开互不相碰
        int wide = 24;
        for (int i = 0; i < n; i++) {
            int x = i % wide * 2 - wide, z = i / wide % wide * 2 - wide, y = i / (wide * wide) * 4;
            Vec3 at = count > 0 ? t.at(x + r.nextInt(1, 16) / 16.0, y + r.nextInt(1, 16) / 16.0, z + r.nextInt(1, 16) / 16.0) : t.at(x, y, z);
            BlockState s = KINDS[i % KINDS.length].defaultBlockState();
            if (count > 0) {
                var b = Bodies.create(this, t.level()).blocks(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(Vec3.ZERO),
                        java.util.Map.of(net.minecraft.core.BlockPos.ZERO, s, new net.minecraft.core.BlockPos(0, 1, 0), s, new net.minecraft.core.BlockPos(0, 2, 0), s)).at(at);
                if (count == n) b.still().spawn();
                else b.gravityScale(0).spawn();
            } else for (int k = 0; k < 3; k++) t.level().setBlockAndUpdate(net.minecraft.core.BlockPos.containing(at).above(k), s);
        }
        long before = System.nanoTime();
        sleep(60);
        t.note("server ms per tick while settling", String.format("%.2f", (System.nanoTime() - before) / 60e6));
        t.shot("view", t.at(0, 14, -34), t.at(0, 0, 0));
        t.eye().teleportTo(t.level(), t.at(0, 14, -34).x, t.at(0, 14, -34).y, t.at(0, 14, -34).z, 0, 25);
        sleep(30);
        double[][] f = new double[1][];
        var done = new java.util.concurrent.atomic.AtomicBoolean();
        var th = new Thread(() -> {
            f[0] = render.RenderTest.frames(4);
            done.set(true);
        });
        th.setDaemon(true);
        th.start();
        // 顺便看渲染线程在忙什么
        var where = new java.util.HashMap<String, Integer>();
        var spy = new Thread(() -> {
            Thread game = null;
            for (Thread x : Thread.getAllStackTraces().keySet()) if (x.getName().equals("Render thread")) game = x;
            while (!done.get() && game != null) {
                String own = "vanilla";
                for (var e : game.getStackTrace()) if (e.getClassName().startsWith("com.gaodynasty")) {
                    own = e.getClassName().substring(e.getClassName().lastIndexOf('.') + 1) + "." + e.getMethodName() + ":" + e.getLineNumber();
                    break;
                }
                where.merge(own, 1, Integer::sum);
                try {
                    Thread.sleep(2);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        spy.setDaemon(true);
        spy.start();
        for (int i = 0; i < 200 && !done.get(); i++) sleep(1);
        Arrays.sort(f[0]);
        double[] a = f[0];
        t.note("frame ms", String.format("median %.2f, p99 %.2f, worst %.1f, n %d", a[a.length / 2], a[(int) (a.length * 0.99)], a[a.length - 1], a.length));
        t.note("busy", where.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(12).map(Object::toString).toList());
        double tick = t.level().getServer().getAverageTickTimeNanos() / 1e6;
        t.note("server ms", String.format("%.2f", tick));
        t.note("bodies", Bodies.near(t.level(), t.at(0, 0, 0), 100).size());
    }

    /** 左边一堆直接在世界里，右边同样一堆错开半格：原版画面和光影下都该看不出两样。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 3000)
    @Coroutine
    public void looks(TestSite t) {
        if (t.eye() == null) return;
        render.CelestialTest.set("enabled", 0);
        t.level().setDayTime(3500);
        t.fill(-16, -1, -16, 16, -1, 16, Blocks.GRASS_BLOCK.defaultBlockState());
        for (int side = 0; side < 2; side++) {
            for (int x = 0; x < 4; x++) for (int y = 0; y < 3; y++) for (int z = 0; z < 4; z++) {
                BlockState s = y == 0 ? Blocks.STONE_BRICKS.defaultBlockState() : z == 3 ? Blocks.OAK_PLANKS.defaultBlockState() : x == 3 && y == 1 ? Blocks.GLASS.defaultBlockState()
                        : x == 0 && y == 1 ? Blocks.OAK_LEAVES.defaultBlockState() : x == 1 && y == 1 && z == 1 ? Blocks.LANTERN.defaultBlockState() : null;
                if (s == null) continue;
                if (side == 0) t.level().setBlockAndUpdate(t.block(x - 6, y, z), s);
                else Bodies.place(t.level(), t.at(x + 2 + 0.5, y, z + 0.5), s);
            }
        }
        sleep(60);
        Vec3 from = t.at(0.5, 6, -9), to = t.at(0.5, 1, 2);
        t.shot("vanilla day", from, to);
        render.CelestialTest.set("quality", 1);
        render.CelestialTest.set("enabled", 1);
        sleep(80);
        t.shot("shader day", from, to);
        t.level().setDayTime(18000);
        sleep(60);
        t.shot("shader night", from, to);
        render.CelestialTest.set("enabled", 0);
        t.level().setDayTime(6000);
        sleep(20);
    }
}
