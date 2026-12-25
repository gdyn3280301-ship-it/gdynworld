package render;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.script.ClientScriptParams;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 内置光影「天穹」：几个时间、三档各拍一圈，量帧耗时，关掉以后要和没开过一样。 */
public class CelestialTest extends ScriptTest {
    public static void set(String param, double value) {
        Minecraft.getInstance().submit(() -> {
            for (var d : ClientScriptParams.all()) if (d.scriptId().contains("CelestialShaders") && d.id().equals(param)) ClientScriptParams.set(d, value);
        }).join();
    }

    public static void rain(TestSite t, boolean on) {
        t.level().setWeatherParameters(on ? 0 : 100000, on ? 100000 : 0, on, false);
    }

    @Test(sizeX = 56, sizeZ = 56, timeout = 8000)
    @Coroutine
    public void looks(TestSite t) {
        if (t.eye() == null) return;
        set("enabled", 0);   // 上次中途退出时可能还开着
        t.level().setDayTime(3500);
        rain(t, false);
        sleep(30);   // 时间每 20 刻才同步一次
        set("quality", 2);
        new RenderTest().build(t, true);
        sleep(60);
        t.shot("vanilla before", t.at(-16, 13, -25), t.at(0, 2, 0));
        set("enabled", 1);
        sleep(80);
        t.shot("day wide", t.at(-16, 13, -25), t.at(0, 2, 0));
        t.shot("day ship", t.at(-9, 8, -9), t.at(0, 5, 0));
        t.shot("day water", t.at(5, 2.5, -9), t.at(14, -1, 6));
        t.shot("day glass", t.at(-13, 2.5, -2), t.at(-16, 1, -11));
        t.shot("day low", t.at(-28, 2, 24), t.at(4, 5, -4));
        t.shot("day sky", t.at(0, 3, -20), t.at(30, 20, 10));
        t.shot("under water", t.at(14, -2.2, 6), t.at(12, -2.5, -4));
        t.level().setDayTime(12300);
        sleep(30);
        t.shot("dusk wide", t.at(16, 7, 20), t.at(-10, 5, -6));
        t.shot("dusk water", t.at(22, 2, 1), t.at(5, 1, 0));
        t.level().setDayTime(18000);
        sleep(30);
        t.shot("night wide", t.at(-16, 13, -25), t.at(0, 2, 0));
        ((ServerPlayer) t.eye()).setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TORCH));
        sleep(10);
        t.shot("night torch", t.at(-9, 3, -9), t.at(0, 1, -2));
        ((ServerPlayer) t.eye()).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        t.level().setDayTime(4000);
        rain(t, true);
        sleep(130);
        t.shot("rain", t.at(-16, 9, -25), t.at(0, 2, 0));
        rain(t, false);
        t.level().setDayTime(3500);
        sleep(130);
        for (int q = 0; q < 2; q++) {
            set("quality", q);
            sleep(20);
            t.shot("quality " + q, t.at(-16, 13, -25), t.at(0, 2, 0));
        }
        set("enabled", 0);
        sleep(80);
        t.shot("vanilla after", t.at(-16, 13, -25), t.at(0, 2, 0));
        set("quality", 1);
    }

    /** 太阳贴着地平线：平地上脚边不该有一圈暗的。 */
    @Test(sizeX = 180, sizeZ = 180, timeout = 4000)
    @Coroutine
    public void lowSun(TestSite t) {
        if (t.eye() == null) return;
        t.fill(-88, 0, -88, 88, 0, 88, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
        t.fill(6, 1, 0, 7, 4, 1, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        rain(t, false);
        set("quality", 1);
        set("enabled", 1);
        t.shot("load", t.at(0, 8, -80), t.at(-30, 0, -10));
        sleep(120);   // 等这一大片地画出来
        for (int time : new int[]{12000, 12650, 12800, 13000, 13300}) {
            t.level().setDayTime(time);
            sleep(50);
            t.shot("low " + time, t.at(0, 8, -80), t.at(-30, 0, -10));
        }
        set("enabled", 0);
    }

    private static String voxels(String field) {
        return Minecraft.getInstance().submit(() -> {
            try {
                for (var d : ClientScriptParams.all()) if (d.scriptId().contains("CelestialShaders")) {
                    Object o = d.script();
                    var v = o.getClass().getDeclaredField("voxels");
                    v.setAccessible(true);
                    Object x = v.get(o);
                    var g = x.getClass().getDeclaredField(field);
                    g.setAccessible(true);
                    return String.valueOf(g.get(x));
                }
                return "none";
            } catch (Exception e) {
                return e.toString();
            }
        }).join();
    }

    /** 软阴影、染色玻璃投下来的颜色、雨后的地。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 8000)
    @Coroutine
    public void surfaces(TestSite t) {
        if (t.eye() == null) return;
        var stone = net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState();
        t.fill(-18, -1, -18, 18, -1, 18, stone);
        t.fill(-8, 0, 0, -8, 9, 0, stone);
        t.fill(-5, 6, -3, -1, 6, 3, stone);
        t.fill(2, 0, 2, 12, 0, 2, stone);
        t.fill(2, 7, 2, 12, 7, 2, stone);
        var glass = new net.minecraft.world.level.block.Block[]{net.minecraft.world.level.block.Blocks.RED_STAINED_GLASS, net.minecraft.world.level.block.Blocks.YELLOW_STAINED_GLASS,
                net.minecraft.world.level.block.Blocks.LIME_STAINED_GLASS, net.minecraft.world.level.block.Blocks.BLUE_STAINED_GLASS, net.minecraft.world.level.block.Blocks.PURPLE_STAINED_GLASS};
        for (int i = 0; i < 5; i++) t.fill(2 + i * 2, 1, 2, 3 + i * 2, 6, 2, glass[i].defaultBlockState());
        t.fill(12, 0, 2, 12, 7, 2, stone);
        rain(t, false);
        t.level().setDayTime(3000);
        for (int q = 1; q < 3; q++) {
            set("quality", q);
            set("enabled", 1);
            sleep(90);
            for (var d : java.util.List.of("stained", "lamps")) t.note(d + q, voxels(d));
            t.shot("soft " + q, t.at(-12, 4, -9), t.at(-6, 0, 2));
            t.shot("stained " + q, t.at(4, 6, -12), t.at(6, 0, 0));
            RenderTest.time(t, "q" + q, 3);
        }
        set("quality", 1);
        rain(t, true);
        sleep(140);
        t.shot("wet", t.at(-2, 3, -14), t.at(2, 1, 0));
        rain(t, false);
        set("enabled", 0);
    }

    /** 一百多盏灯的夜里：远近的灯都照得到，量每帧耗时。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 8000)
    @Coroutine
    public void lamps(TestSite t) {
        if (t.eye() == null) return;
        t.shot("empty", t.at(-10, 3, -12), t.at(0, 0, 2));   // 等区块到齐，不然原版会漏光照
        sleep(40);
        t.fill(-26, -1, -26, 26, -1, 26, net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState());
        var kinds = new net.minecraft.world.level.block.Block[]{net.minecraft.world.level.block.Blocks.TORCH, net.minecraft.world.level.block.Blocks.SOUL_TORCH, net.minecraft.world.level.block.Blocks.REDSTONE_TORCH};
        for (int i = 0; i < 169; i++) {
            int x = i % 13 * 4 - 24, z = i / 13 * 4 - 24;
            t.set(x, 0, z, kinds[(x / 4 + z / 4 & 0xff) % 3].defaultBlockState());
            if (i % 4 == 0) t.fill(x + 2, 0, z + 2, x + 2, 1, z + 2, net.minecraft.world.level.block.Blocks.QUARTZ_BLOCK.defaultBlockState());
        }
        rain(t, false);
        t.level().setDayTime(18000);
        set("quality", 1);
        set("enabled", 1);
        sleep(140);
        t.shot("near", t.at(-10, 3, -12), t.at(0, 0, 2));
        t.shot("wide", t.at(-26, 14, -26), t.at(0, 0, 0));
        RenderTest.time(t, "169 lamps", 4);
        String lamps = voxels("lamps");
        t.note("lamps", lamps.length() + " " + lamps.substring(0, Math.min(400, lamps.length())));
        set("trace", 0);
        sleep(40);
        t.shot("untraced", t.at(-10, 3, -12), t.at(0, 0, 2));
        set("trace", 1);
        set("enabled", 0);
        sleep(20);
        t.shot("vanilla", t.at(-10, 3, -12), t.at(0, 0, 2));
        var spot = t.block(0, 0, 1);
        t.note("light server, client", t.level().getBrightness(net.minecraft.world.level.LightLayer.BLOCK, spot) + ", "
                + Minecraft.getInstance().submit(() -> Minecraft.getInstance().level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, spot)).join()
                + " sky " + t.level().getBrightness(net.minecraft.world.level.LightLayer.SKY, spot) + " on " + t.level().getBlockState(spot.north()));
    }

    /** 世界缩小画再放大：看清不清楚、快多少，原版和光影都试。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 8000)
    @Coroutine
    public void resolution(TestSite t) {
        if (t.eye() == null) return;
        var scene = new RenderTest().build(t, false);
        scene.mob().setGlowingTag(true);
        rain(t, false);
        t.level().setDayTime(3000);
        for (int on = 0; on < 2; on++) {
            set("enabled", on);
            sleep(on == 1 ? 160 : 60);
            for (int percent : new int[]{100, 75, 50}) {
                scale(percent);
                sleep(30);
                t.shot((on == 1 ? "shaded " : "plain ") + percent, scene.mob().position().add(-5, 2.5, -6), scene.mob().position().add(0, 1, 0));
                RenderTest.time(t, (on == 1 ? "shaded " : "plain ") + percent, 3);
            }
            scale(100);
        }
        set("enabled", 0);
    }

    /** 渲染线程的时间花在哪：每 2 毫秒看一眼栈，记最里面一层自己的和它最外面几层。 */
    static String sample(int ms) {
        Thread render = Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals("Render thread")).findFirst().orElseThrow();
        var leaf = new java.util.HashMap<String, Integer>();
        int n = 0;
        for (long end = System.currentTimeMillis() + ms; System.currentTimeMillis() < end; n++) {
            var seen = new java.util.HashSet<String>();
            for (var e : render.getStackTrace()) {
                String c = e.getClassName();
                String key = c.substring(c.lastIndexOf('.') + 1) + "." + e.getMethodName();
                if (seen.add(key)) leaf.merge(key, 1, Integer::sum);
            }
            try { Thread.sleep(2); } catch (InterruptedException x) { break; }
        }
        int all = n;
        return leaf.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(70).map(e -> e.getKey() + " " + e.getValue() * 100 / all).toList().toString();
    }

    /** 开着抗锯齿，横着飞过去的船和跑动的生物后面不能拖影。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 3000)
    @Coroutine
    public void ghosts(TestSite t) {
        if (t.eye() == null) return;
        t.floor(net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState());
        t.level().setDayTime(4000);
        set("quality", 1);
        set("enabled", 1);
        for (int on = 1; on >= 0; on--) {
            set("smooth", on);
            t.shot("wait " + on, t.at(0, 4, -12), t.at(0, 2, 4));
            sleep(60);
            var ship = com.gaodynasty.gdynworld.api.physics.Bodies.create(this, t.level()).blocks(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), RenderTest.ship())
                    .at(t.at(-16, 4, 6)).gravityScale(0).spawn();
            ship.velocity(new Vec3(10, 0, 0), Vec3.ZERO);
            var pig = net.minecraft.world.entity.EntityType.PIG.create(t.level());
            pig.setPos(t.at(-6, 0, -2));
            t.level().addFreshEntity(pig);
            for (int i = 0; i < 24; i++) {
                pig.setDeltaMovement(0.35, 0, 0);
                sleep(1);
            }
            t.shot("moving " + on, t.at(0, 4, -12), t.at(0, 2, 4));
            pig.discard();
            ship.close();
        }
        set("smooth", 1);
        set("enabled", 0);
    }

    /** 偶尔一帧特别慢时，渲染线程在干什么。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 8000)
    @Coroutine
    public void spikes(TestSite t) {
        if (t.eye() == null) return;
        new RenderTest().build(t, false);
        t.level().setDayTime(3000);
        set("quality", 1);
        set("enabled", 1);
        t.shot("view", t.at(-10, 5, -14), t.at(0, 1, 0));
        sleep(100);
        var out = new java.util.concurrent.atomic.AtomicReference<String>();
        Thread.ofPlatform().daemon().start(() -> out.set(slow(25000)));
        for (int i = 0; i < 1500 && out.get() == null; i++) sleep(1);
        t.note("slow frames", out.get());
        set("enabled", 0);
    }

    static String slow(int ms) {
        Thread render = Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().equals("Render thread")).findFirst().orElseThrow();
        var frame = new java.util.concurrent.atomic.AtomicLong(System.nanoTime());
        var found = new java.util.HashMap<String, Integer>();
        var mc = Minecraft.getInstance();
        long end = System.currentTimeMillis() + ms, seen = 0;
        long gc = java.lang.management.ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(g -> g.getCollectionTime()).sum();
        int n = 0;
        long last = 0;
        while (System.currentTimeMillis() < end) {
            if (mc.getFrameTimeNs() != seen) {
                seen = mc.getFrameTimeNs();
                frame.set(System.nanoTime());
            }
            long f = frame.get();
            if (System.nanoTime() - f > 40_000_000L) {
                if (f != last) n++;
                last = f;
                var b = new StringBuilder();
                int k = 0;
                for (var e : render.getStackTrace()) if (k++ < 14) b.append(e.getClassName().substring(e.getClassName().lastIndexOf('.') + 1)).append('.').append(e.getMethodName()).append(" < ");
                found.merge(b.toString(), 1, Integer::sum);
            }
            try { Thread.sleep(3); } catch (InterruptedException x) { break; }
        }
        gc = java.lang.management.ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(g -> g.getCollectionTime()).sum() - gc;
        return n + " slow, gc " + gc + " ms\n" + found.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(8).map(e -> e.getValue() + "x " + e.getKey()).collect(java.util.stream.Collectors.joining("\n"));
    }

    static void scale(int percent) {
        Minecraft.getInstance().submit(() -> com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setRenderScale(percent)).join();
    }

    /** 每一样各占多少：高档全开，再一样一样关。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 8000)
    @Coroutine
    public void costs(TestSite t) {
        if (t.eye() == null) return;
        new RenderTest().build(t, false);
        rain(t, false);
        t.level().setDayTime(3000);
        set("quality", 2);
        set("enabled", 1);
        scale(50);   // 看不随像素数变的那部分
        sleep(200);
        t.shot("view", t.at(-16, 13, -25), t.at(0, 2, 0));
        RenderTest.time(t, "all", 4);
        Minecraft.getInstance().submit(() -> com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setRenderProfile(true)).join();
        sleep(60);
        t.note("gpu", Minecraft.getInstance().submit(() -> String.valueOf(com.gaodynasty.gdynworld.api.render.RenderMetrics.current().passes().entrySet().stream()
                .sorted((a, b) -> Double.compare(b.getValue().averageMs(), a.getValue().averageMs())).map(e -> e.getKey() + String.format(" %.2f", e.getValue().averageMs())).toList())).join());
        Minecraft.getInstance().submit(() -> com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setRenderProfile(false)).join();
        var hot = new java.util.concurrent.atomic.AtomicReference<String>();
        Thread.ofVirtual().start(() -> hot.set(sample(3000)));
        sleep(100);
        t.note("cpu", hot.get());
        for (String p : new String[]{"clouds", "trace", "shadows", "rays", "reflections", "smooth", "ao", "bloom"}) {
            set(p, 0);
            sleep(60);
            RenderTest.time(t, "no " + p, 4);
            set(p, 1);
            sleep(60);
        }
        RenderTest.time(t, "all again", 4);
        scale(100);
        RenderTest.time(t, "full size", 4);
        set("enabled", 0);
        set("quality", 1);
    }

    /** 一天里几个时候的天和云。 */
    @Test(sizeX = 24, sizeZ = 24, timeout = 8000)
    @Coroutine
    public void sky(TestSite t) {
        if (t.eye() == null) return;
        rain(t, false);
        set("quality", 2);
        set("enabled", 1);
        for (int time : new int[]{1500, 6000, 11200, 12400, 13100, 14000, 18000, 23200}) {
            t.level().setDayTime(time);
            sleep(40);
            double side = time > 6000 && time < 18000 ? -1 : 1;
            t.shot("sun " + time, t.at(0, 30, 0), t.at(40 * side, 40, 12));
            if (time == 6000 || time == 1500) t.shot("away " + time, t.at(0, 30, 0), t.at(-40 * side, 55, 30));
        }
        t.level().setDayTime(3500);
        sleep(40);
        t.shot("down", t.at(0, 90, 0), t.at(60, 0, 60));
        t.shot("above", t.at(0, 420, 0), t.at(200, 230, 200));
        set("enabled", 0);
        set("quality", 1);
    }

    @Test(sizeX = 56, sizeZ = 56, timeout = 8000)
    @Coroutine
    public void worlds(TestSite t) {
        if (t.eye() == null) return;
        set("enabled", 0);   // 上次中途退出时可能还开着
        var eye = (ServerPlayer) t.eye();
        set("enabled", 1);
        for (var key : java.util.List.of(Level.NETHER, Level.END)) {
            var level = t.level().getServer().getLevel(key);
            eye.teleportTo(level, 20, 80, 20, 0, 20);
            sleep(260);   // 刚生成时服务端会补跑落下的刻，等短了区块还没画
            t.shot(key.location().getPath(), new Vec3(20, 80, 20), new Vec3(0, 64, 60));
        }
        eye.teleportTo(t.level(), t.at(0, 8, 0).x, t.at(0, 8, 0).y, t.at(0, 8, 0).z, 0, 20);
        sleep(60);
        set("enabled", 0);
    }

    @Test(sizeX = 56, sizeZ = 56, timeout = 8000)
    @Coroutine
    public void speed(TestSite t) {
        if (t.eye() == null) return;
        set("enabled", 0);   // 上次中途退出时可能还开着
        t.level().setDayTime(3500);
        rain(t, false);
        new RenderTest().build(t, false);
        sleep(60);
        t.shot("view", t.at(-16, 13, -25), t.at(0, 2, 0));
        RenderTest.time(t, "vanilla", 4);
        for (int q = 0; q < 3; q++) {
            set("quality", q);
            set("enabled", 1);
            sleep(q == 0 ? 80 : 20);
            t.shot("shaded " + q, t.at(-16, 13, -25), t.at(0, 2, 0));
            RenderTest.time(t, "shaded " + q, 4);
        }
        set("enabled", 0);
        set("quality", 1);
    }

    /** 旁边有东西在动时，地形自己的影子不跟着没掉、乱跑：以前物体一转，墙的影子没了、地上甩出一大片错的。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 4000)
    @Coroutine
    public void terrainShadow(TestSite t) {
        if (t.eye() == null) return;
        set("enabled", 0);
        rain(t, false);
        t.level().setDayTime(3500);
        t.fill(-16, -1, -16, 16, -1, 16, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
        t.fill(0, 0, -3, 1, 7, 3, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        set("quality", 1);
        set("enabled", 1);
        sleep(80);
        Vec3 from = t.at(-4, 15, -15), to = t.at(-4, 0, -1);
        t.shot("warm up", from, to);   // 刚进世界时地形可能还没画出来
        sleep(60);
        t.shot("alone", from, to);
        var b = com.gaodynasty.gdynworld.api.physics.Bodies.create(this, t.level()).blocks(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(Vec3.ZERO),
                java.util.Map.of(net.minecraft.core.BlockPos.ZERO, net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState())).at(t.at(10, 3, 10)).gravityScale(0).spawn();
        b.velocity(new Vec3(0, 0, -1), new Vec3(1, 2, 0));
        sleep(20);
        t.shot("with a body", from, to);
        t.expect("the ground looks the same with a body around", changed(t, "alone", "with a body")).below(0.01);
        set("enabled", 0);
    }

    /** 黑墙黑地，方块接缝里不该漏出亮的天。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 4000)
    @Coroutine
    public void seams(TestSite t) {
        if (t.eye() == null) return;
        set("enabled", 0);
        rain(t, false);
        t.level().setDayTime(3500);
        t.fill(-24, -1, -24, 24, -1, 24, net.minecraft.world.level.block.Blocks.BLACK_CONCRETE.defaultBlockState());
        t.fill(-24, 0, 10, 24, 20, 24, net.minecraft.world.level.block.Blocks.BLACK_CONCRETE.defaultBlockState());
        for (int i = 0; i < 9; i++) t.fill(-20, 0, i, 20, i, i, net.minecraft.world.level.block.Blocks.BLACK_CONCRETE.defaultBlockState());
        sleep(80);
        int[] off = new int[1], on = new int[1];
        for (int k = 0; k < 2; k++) {
            if (k == 1) {
                set("quality", 1);
                set("enabled", 1);
                sleep(80);
            }
            for (int i = 0; i < 10; i++) {
                String name = (k == 0 ? "plain " : "celestial ") + i;
                t.shot(name, t.at(-15.37 + i * 3.21, 4.3 + i * 1.13, -14.7 + i * 0.61), t.at(-9 + i * 2.3, 3.1, 9));
                (k == 0 ? off : on)[0] += specks(t, name);
            }
        }
        t.note("specks", off[0] + " plain, " + on[0] + " celestial");
        t.expect("bright specks between blocks", on[0]).below(3);
        // 封死的白屋子，横跨区段边界：里面的墙角不该漏进阳光
        t.fill(-24, 0, -24, 24, 24, 24, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        t.fill(-9, -1, -9, 9, 7, 9, net.minecraft.world.level.block.Blocks.WHITE_CONCRETE.defaultBlockState());
        t.fill(-8, 0, -8, 8, 6, 8, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        int leaks = 0;
        for (int time : new int[]{800, 3500, 10500}) {
            t.level().setDayTime(time);
            sleep(70);
            for (int i = 0; i < 3; i++) {
                String name = "room " + time + " " + i;
                t.shot(name, t.at(-5 + i * 4.3, 2.5, -6.2 + i * 1.7), t.at(i == 1 ? -9 : 9, i * 3, 9 - i * 9));
                leaks += specks(t, name);
            }
        }
        set("enabled", 0);
        t.expect("sun leaking into a closed room", leaks).below(3);
    }

    /** 比左右（或上下）两边都亮一大截的孤立像素。 */
    private static int specks(TestSite t, String name) {
        try {
            var p = javax.imageio.ImageIO.read(t.image(name).toFile());
            int n = 0;
            for (int y = 2; y < p.getHeight() - 2; y++) for (int x = 2; x < p.getWidth() - 2; x++) {
                int c = light(p.getRGB(x, y));
                if (c - Math.max(light(p.getRGB(x - 2, y)), light(p.getRGB(x + 2, y))) <= 25 && c - Math.max(light(p.getRGB(x, y - 2)), light(p.getRGB(x, y + 2))) <= 25) continue;
                int bright = 0;   // 大片亮的地方的尖角不算
                for (int v = Math.max(0, y - 4); v <= Math.min(p.getHeight() - 1, y + 4); v++) for (int u = Math.max(0, x - 4); u <= Math.min(p.getWidth() - 1, x + 4); u++) if (light(p.getRGB(u, v)) > c - 15) bright++;
                if (bright <= 18) n++;
            }
            return n;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static int light(int c) {
        return ((c >> 16 & 255) + (c >> 8 & 255) + (c & 255)) / 3;
    }

    /** 两张图里明显变了的像素占多少，0～1。 */
    private static double changed(TestSite t, String a, String b) {
        try {
            var one = javax.imageio.ImageIO.read(t.image(a).toFile());
            var two = javax.imageio.ImageIO.read(t.image(b).toFile());
            int n = 0, all = 0;
            for (int y = 0; y < one.getHeight(); y += 2) for (int x = 0; x < one.getWidth(); x += 2, all++) {
                int c = one.getRGB(x, y), d = two.getRGB(x, y);
                if (Math.abs((c >> 16 & 255) + (c >> 8 & 255) + (c & 255) - (d >> 16 & 255) - (d >> 8 & 255) - (d & 255)) > 90) n++;
            }
            return n / (double) all;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
