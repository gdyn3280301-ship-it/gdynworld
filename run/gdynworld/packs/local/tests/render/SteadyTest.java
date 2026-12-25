package render;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 镜头不动时白天的影子不许抖：连着看几十帧，相邻两帧差多少。植物摆动拍下来看。 */
public class SteadyTest extends ScriptTest {
    private static int[] last;
    private static double worst, sum;
    private static int frames;

    /** 一帧和上一帧比：变得明显的像素占几成。 */
    private static double step() {
        return Minecraft.getInstance().submit(() -> {
            RenderTarget t = Minecraft.getInstance().getMainRenderTarget();
            try (var image = Screenshot.takeScreenshot(t)) {
                int w = image.getWidth(), h = image.getHeight() * 3 / 4, n = 0, all = 0;
                int[] now = new int[(w / 3 + 1) * (h / 3 + 1)];
                for (int y = 0; y < h; y += 3) for (int x = 0; x < w; x += 3) {
                    int c = image.getPixelRGBA(x, y);
                    now[all] = (c & 255) + (c >> 8 & 255) + (c >> 16 & 255);
                    if (last != null && Math.abs(now[all] - last[all]) > 36) n++;
                    all++;
                }
                boolean first = last == null;
                last = now;
                return first ? 0 : (double) n / all;
            }
        }).join();
    }

    @Test(sizeX = 56, sizeZ = 56, timeout = 3000)
    @Coroutine
    public void shadows(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        CelestialTest.set("wind", 0);
        CelestialTest.set("clouds", 0);
        t.level().setDayTime(2500);
        CelestialTest.rain(t, false);
        new RenderTest().build(t, false);
        CelestialTest.set("enabled", 1);
        sleep(100);
        t.shot("view", t.at(-16, 13, -25), t.at(0, 2, 0));
        Vec3 at = t.at(-16, 13, -25), way = t.at(0, 2, 0).subtract(at);
        var eye = (net.minecraft.server.level.ServerPlayer) t.eye();
        eye.teleportTo(t.level(), at.x, at.y - eye.getEyeHeight(), at.z, (float) Math.toDegrees(Math.atan2(-way.x, way.z)), (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
        var cycle = t.level().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT);
        boolean was = cycle.get();
        cycle.set(true, t.level().getServer());   // 太阳要真的在走
        sleep(60);
        last = null;
        worst = sum = 0;
        frames = 0;
        for (int i = 0; i < 80; i++) {
            double d = step();
            worst = Math.max(worst, d);
            sum += d;
            frames++;
            sleep(1);
        }
        cycle.set(was, t.level().getServer());
        int low = 999, high = 0;
        for (int v : last) { low = Math.min(low, v); high = Math.max(high, v); }
        t.expect("really looking at the scene (contrast)", high - low).above(250);
        t.note("changed pixels, % per tick", sum / frames * 100);
        t.expect("worst tick, % of pixels", worst * 100).below(1.5);
        CelestialTest.set("wind", 1);
        CelestialTest.set("clouds", 1);
        CelestialTest.set("enabled", 0);
    }

    @Test(sizeX = 40, sizeZ = 40, timeout = 3000)
    @Coroutine
    public void plants(TestSite t) {
        if (t.eye() == null) return;
        t.level().setDayTime(3500);
        Block[] small = {Blocks.SHORT_GRASS, Blocks.POPPY, Blocks.SHORT_GRASS, Blocks.FERN, Blocks.DANDELION};
        for (int x = -10; x <= 10; x++) for (int z = 0; z <= 14; z++) {
            BlockPos p = BlockPos.containing(t.at(x, 0, z));
            t.level().setBlock(p.below(), (x > 3 ? Blocks.FARMLAND : Blocks.GRASS_BLOCK).defaultBlockState(), 2);
            if (x > 3) t.level().setBlock(p, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7), 2);
            else if ((x + z * 3 & 7) == 0) DoublePlantBlock.placeAt(t.level(), (z & 1) == 0 ? Blocks.TALL_GRASS.defaultBlockState() : Blocks.LILAC.defaultBlockState(), p, 2);
            else t.level().setBlock(p, small[Math.floorMod(x * 7 + z * 3, 5)].defaultBlockState(), 2);
        }
        CelestialTest.set("enabled", 1);
        sleep(80);
        t.film("sway", 4, 9, t.at(1, 1.9, -3.5), t.at(1, 0.6, 5));
        sleep(50);
        CelestialTest.set("enabled", 0);
    }

    /** 画面分成 12 × 8 块，每块平均多亮。 */
    private static double[] tiles() {
        return Minecraft.getInstance().submit(() -> {
            try (var image = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
                int w = image.getWidth(), h = image.getHeight() * 3 / 4;
                double[] sum = new double[96];
                int[] n = new int[96];
                for (int y = 0; y < h; y += 4) for (int x = 0; x < w; x += 4) {
                    int c = image.getPixelRGBA(x, y), k = y * 8 / h * 12 + x * 12 / w;
                    sum[k] += ((c & 255) + (c >> 8 & 255) + (c >> 16 & 255)) / 3.0;
                    n[k]++;
                }
                for (int k = 0; k < 96; k++) sum[k] /= n[k];
                return sum;
            }
        }).join();
    }

    public static void look(TestSite t, Vec3 at, Vec3 to) {
        var eye = (net.minecraft.server.level.ServerPlayer) t.eye();
        Vec3 way = to.subtract(at);
        eye.teleportTo(t.level(), at.x, at.y - eye.getEyeHeight(), at.z, (float) Math.toDegrees(Math.atan2(-way.x, way.z)), (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    /** 白天镜头慢慢走、太阳在走：每一小块的亮度要顺着变，不能一亮一暗。1 是开光追。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 3000, values = {0, 1})
    @Coroutine
    public void moving(TestSite t, double traced) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        CelestialTest.set("wind", 0);
        CelestialTest.set("clouds", 0);
        CelestialTest.set("trace", traced);
        t.level().setDayTime(2500);
        CelestialTest.rain(t, false);
        new RenderTest().build(t, false);
        CelestialTest.set("enabled", 1);
        var cycle = t.level().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT);
        boolean was = cycle.get();
        cycle.set(true, t.level().getServer());
        look(t, t.at(-16, 9, -25), t.at(-4, 2, 0));
        sleep(120);
        double[] a = null, b = null;
        double jump = 0, total = 0;
        int n = 0;
        for (int i = 0; i < 100; i++) {
            look(t, t.at(-16 + i * 0.12, 9, -25), t.at(-4 + i * 0.12, 2, 0));
            sleep(1);
            double[] c = tiles();
            if (a != null) for (int k = 0; k < 96; k++) {
                double d = Math.abs(c[k] - 2 * b[k] + a[k]);   // 匀速变亮变暗是 0，来回跳才大
                jump = Math.max(jump, d);
                total += d;
                n++;
            }
            a = b;
            b = c;
            if (i % 33 == 32) t.screenShot("moving " + i);
        }
        cycle.set(was, t.level().getServer());
        t.note("average flicker (0-255)", total / n);
        t.note("worst flicker of a tile (0-255)", jump);
        CelestialTest.set("wind", 1);
        CelestialTest.set("clouds", 1);
        CelestialTest.set("trace", 1);
        CelestialTest.set("enabled", 0);
    }
}
