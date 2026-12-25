package space;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 方块原地变成物体，要看不出来。 */
public class SeamlessTest extends ScriptTest {
    private static BufferedImage read(TestSite t, String name) {
        try {
            return javax.imageio.ImageIO.read(t.image(name).toFile());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** 平均亮了多少，和差得明显的像素占多少。 */
    static double[] differ(TestSite t, String a, String b) {
        var one = read(t, a);
        var two = read(t, b);
        long sum = 0;
        int off = 0, n = 0;
        for (int y = 0; y < one.getHeight(); y++) for (int x = 0; x < one.getWidth(); x++, n++) {
            int c = one.getRGB(x, y), d = two.getRGB(x, y), s = 0, most = 0;
            for (int k = 0; k < 24; k += 8) {
                int v = (d >> k & 255) - (c >> k & 255);
                s += v;
                most = Math.max(most, Math.abs(v));
            }
            sum += s;
            if (most > 12) off++;
        }
        return new double[]{sum / 3.0 / n, 100.0 * off / n};
    }

    static final Block[] KINDS = {Blocks.GRASS_BLOCK, Blocks.STONE, Blocks.OAK_PLANKS, Blocks.DIRT, Blocks.SAND, Blocks.GLASS, Blocks.OAK_LEAVES, Blocks.STONE_BRICK_STAIRS, Blocks.WHITE_CONCRETE};

    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void looksTheSame(TestSite t) {
        if (t.eye() == null) return;
        long day = t.level().getDayTime();
        t.level().setDayTime(6000);
        t.fill(-8, -1, -8, 8, -1, 8, Blocks.GRASS_BLOCK.defaultBlockState());
        List<BlockPos> cells = new ArrayList<>();
        // 一排各种方块，贴着一面墙，下面是草地；旁边一小堆
        t.fill(-5, 0, -2, 5, 2, -2, Blocks.STONE.defaultBlockState());
        for (int i = 0; i < KINDS.length; i++) {
            t.set(i - 4, 0, -1, KINDS[i].defaultBlockState());
            cells.add(t.block(i - 4, 0, -1));
        }
        for (int x = 0; x < 3; x++) for (int y = 0; y < 3 - x; y++) for (int z = 0; z < 2; z++) {
            t.set(x - 1, y, z + 2, Blocks.STONE.defaultBlockState());
            cells.add(t.block(x - 1, y, z + 2));
        }
        // 地面里的一块
        cells.add(t.block(4, -1, 2));
        Vec3 from = t.at(3.5, 4.5, 8), to = t.at(0, 0, 0);
        sleep(30);
        t.shot("warm", from, to);
        sleep(20);
        t.shot("before", from, to);
        t.shot("again", from, to);
        List<RigidBody> made = Bodies.lift(this, t.level(), cells, b -> b.keep("test:seamless").gravityScale(0));
        List<Vec3> was = made.stream().map(RigidBody::position).toList();
        for (int i = 0; i < 12; i++) {
            sleep(1);
            if (i < 3 || i == 11) for (int k = 0; k < made.size(); k++) t.note("body " + k + " tick " + i, made.get(k).position().subtract(was.get(k)) + " turn " + made.get(k).pose().rotation() + " spin " + made.get(k).spin());
        }
        for (int k = 0; k < made.size(); k++) t.expect("body " + k + " stays put", made.get(k).position().distanceTo(was.get(k))).below(0.01);
        t.shot("after", from, to);
        var one = read(t, "before");
        var two = read(t, "after");
        var out = new BufferedImage(one.getWidth(), one.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < one.getHeight(); y++) for (int x = 0; x < one.getWidth(); x++) {
            int v = 0;
            for (int k = 0; k < 24; k += 8) v |= Math.min(255, 8 * Math.abs((one.getRGB(x, y) >> k & 255) - (two.getRGB(x, y) >> k & 255))) << k;
            out.setRGB(x, y, v);
        }
        try {
            javax.imageio.ImageIO.write(out, "png", t.image("diff").toFile());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        double[] still = differ(t, "before", "again"), d = differ(t, "before", "after");
        t.note("noise", still[0] + " / " + still[1] + "%");
        t.note("bodies", made.size());
        t.expect("brighter by", Math.abs(d[0])).below(0.3);
        t.expect("pixels that differ %", d[1]).below(0.5);
        made.forEach(RigidBody::close);
        t.level().setDayTime(day);
    }

    /** 每帧读这几个点的亮度。 */
    private static final class Watch {
        final List<int[]> frames = new java.util.concurrent.CopyOnWriteArrayList<>();
        final double[][] at;
        final java.util.function.Consumer<net.neoforged.neoforge.client.event.RenderLevelStageEvent> on = this::frame;

        Watch(double[][] at) {
            this.at = at;
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderLevelStageEvent.class, on);
        }

        void frame(net.neoforged.neoforge.client.event.RenderLevelStageEvent e) {
            if (e.getStage() != net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
            var target = net.minecraft.client.Minecraft.getInstance().getMainRenderTarget();
            int[] out = new int[at.length];
            var b = java.nio.ByteBuffer.allocateDirect(64);
            for (int i = 0; i < out.length; i++) {
                com.mojang.blaze3d.systems.RenderSystem.readPixels((int) (target.width * at[i][0]), (int) (target.height * (1 - at[i][1])), 4, 4, 6408, 5121, b);
                for (int k = 0; k < 64; k++) if (k % 4 != 3) out[i] += b.get(k) & 255;
                out[i] /= 48;
            }
            frames.add(out);
        }

        void close() {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(on);
        }

        /** 相邻两帧最多差多少，和整段里最多差多少。 */
        int[] worst(int i) {
            int step = 0, low = 255, high = 0;
            for (int f = 0; f < frames.size(); f++) {
                int v = frames.get(f)[i];
                if (f > 0) step = Math.max(step, Math.abs(v - frames.get(f - 1)[i]));
                low = Math.min(low, v);
                high = Math.max(high, v);
            }
            return new int[]{step, high - low};
        }
    }

    /** 拿起来的那几帧里，方块上和脚边的地面上都不闪。然后慢慢往上拉，明暗是一点点变的。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void noFlash(TestSite t) {
        if (t.eye() == null) return;
        long day = t.level().getDayTime();
        t.level().setDayTime(6000);
        t.fill(-8, -1, -8, 8, -1, 8, Blocks.WHITE_CONCRETE.defaultBlockState());
        t.fill(-1, 0, 0, 1, 0, 0, Blocks.WHITE_CONCRETE.defaultBlockState());
        var eye = t.eye();
        var place = t.at(0, 2.5, 5);
        eye.connection.teleport(place.x, place.y - eye.getEyeHeight(), place.z, 180, 22);
        eye.getAbilities().flying = true;
        eye.onUpdateAbilities();
        t.client(() -> net.minecraft.client.Minecraft.getInstance().options.hideGui = true);
        sleep(40);
        t.screenShot("place");
        var w = new Watch(new double[][]{{0.5, 0.42}, {0.42, 0.5}, {0.5, 0.58}, {0.5, 0.66}});
        sleep(5);
        RigidBody b = Bodies.lift(this, t.level(), List.of(t.block(-1, 0, 0), t.block(0, 0, 0), t.block(1, 0, 0)), x -> x.keep("test:flash").gravityScale(0)).getFirst();
        sleep(20);
        w.close();
        for (int i = 0; i < 4; i++) t.note("lift " + i, w.frames.size() + " frames, " + java.util.Arrays.toString(w.frames.getFirst()) + " step/range " + java.util.Arrays.toString(w.worst(i)));
        for (int i = 0; i < 4; i++) t.expect("no flash at " + i, w.worst(i)[1]).below(5);
        t.screenShot("lifted");
        w = new Watch(new double[][]{{0.5, 0.42}, {0.42, 0.5}, {0.5, 0.58}, {0.5, 0.66}});
        b.velocity(new Vec3(0, 0.15, 0), Vec3.ZERO);
        sleep(16);
        w.close();
        t.screenShot("pulled");
        for (int i = 0; i < 4; i++) t.note("pull " + i, w.frames.size() + " frames, step/range " + java.util.Arrays.toString(w.worst(i)));
        b.close();
        t.client(() -> net.minecraft.client.Minecraft.getInstance().options.hideGui = false);
        t.level().setDayTime(day);
    }

    /** 一刻里变两百块，每块各是一个。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void manyAtOnce(TestSite t) {
        List<BlockPos> cells = new ArrayList<>();
        t.fill(-16, -1, -16, 16, -1, 16, Blocks.STONE.defaultBlockState());
        for (int i = 0; i < 200; i++) {
            int x = i % 15 * 2 - 14, z = i / 15 * 2 - 14;
            t.set(x, 0, z, KINDS[i % 5].defaultBlockState());
            cells.add(t.block(x, 0, z));
        }
        sleep(20);
        var server = t.level().getServer();
        List<RigidBody> made = new ArrayList<>();
        double[] tick = new double[4], cost = new double[2];
        for (int round = 0; round < 2; round++) {   // 第一轮是热身
            if (round == 1) {
                made.forEach(RigidBody::close);
                made.clear();
                for (int i = 0; i < 200; i++) t.set(i % 15 * 2 - 14, 0, i / 15 * 2 - 14, KINDS[i % 5].defaultBlockState());
                sleep(20);
            }
            long s = System.nanoTime();
            made.addAll(Bodies.lift(this, t.level(), cells, b -> b.keep("test:many").gravityScale(0)));
            cost[round] = (System.nanoTime() - s) / 1e6;
            for (int i = 0; i < 4; i++) {
                sleep(1);
                tick[i] = server.getTickTimesNanos()[(server.getTickCount() - 1 + 100) % 100] / 1e6;
            }
        }
        t.note("lift ms", cost[0] + " then " + cost[1]);
        t.note("ticks after ms", java.util.Arrays.toString(tick));
        t.expect("bodies", made.size()).is(200);
        made.forEach(RigidBody::close);
    }
}
