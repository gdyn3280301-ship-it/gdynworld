package render;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 会动的灯、光线追踪：掉在地上的火把有光，灯有影子，墙会染色。 */
public class GlowTest extends ScriptTest {
    private static void drop(TestSite t, double x, double z, net.minecraft.world.item.Item item) {
        var e = new ItemEntity(t.level(), t.at(x, 0.2, z).x, t.at(x, 0.2, z).y, t.at(x, 0.2, z).z, new ItemStack(item), 0, 0, 0);
        e.setNeverPickUp();
        t.level().addFreshEntity(e);
    }

    /** 0 原版画面，1 光影不开光追，2 光影开光追。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 4000, values = {0, 1, 2})
    @Coroutine
    public void night(TestSite t, double mode) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        t.level().setDayTime(18000);
        t.fill(-18, -1, -18, 18, -1, 18, Blocks.GRASS_BLOCK.defaultBlockState());
        for (int i = 0; i < 4; i++) t.fill(-6 + i * 3, 0, 5, -6 + i * 3, 3, 5, Blocks.QUARTZ_BLOCK.defaultBlockState());
        t.fill(-8, 0, 9, 8, 5, 9, Blocks.WHITE_CONCRETE.defaultBlockState());
        CelestialTest.set("trace", mode == 2 ? 1 : 0);
        CelestialTest.set("enabled", mode > 0 ? 1 : 0);
        sleep(mode > 0 ? 80 : 40);
        t.shot("dark", t.at(-6, 5, -8), t.at(0, 0, 5));
        drop(t, 0, 2, Items.TORCH);
        drop(t, -7, 0, Items.SOUL_LANTERN);
        drop(t, 7, 1, Items.REDSTONE_TORCH);
        var z = t.spawn(EntityType.ZOMBIE, 4, 0, -2);
        ((net.minecraft.world.entity.Mob) z).setNoAi(true);
        z.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LANTERN));
        sleep(40);
        t.shot("dropped", t.at(-6, 5, -8), t.at(0, 0, 5));
        z.igniteForTicks(200);
        sleep(6);
        t.shot("burning", t.at(0, 3, -7), t.at(4, 1, -2));
        z.discard();
        var eye = (ServerPlayer) t.eye();
        eye.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TORCH));
        sleep(20);
        t.shot("held", t.at(-3, 1.6, -4), t.at(-3, 1, 5));
        eye.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        CelestialTest.set("enabled", 0);
        CelestialTest.set("trace", 1);
    }

    private void room(TestSite t, Block walls) {
        t.fill(-8, -1, -8, 8, 6, 8, walls.defaultBlockState());
        t.fill(-7, 0, -7, 7, 5, 7, Blocks.AIR.defaultBlockState());
        t.fill(-8, 0, -7, -8, 5, 7, Blocks.RED_CONCRETE.defaultBlockState());
        t.fill(8, 0, -7, 8, 5, 7, Blocks.LIME_CONCRETE.defaultBlockState());
        t.fill(-3, 0, 1, -1, 2, 3, Blocks.WHITE_CONCRETE.defaultBlockState());
        t.fill(3, 0, -1, 3, 4, -1, Blocks.QUARTZ_BLOCK.defaultBlockState());
    }

    /** 有天窗的白屋子、红绿两面墙；然后封上，里面点灯。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 5000, values = {0, 1})
    @Coroutine
    public void room(TestSite t, double on) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        t.level().setDayTime(4500);
        CelestialTest.rain(t, false);
        t.fill(-18, -2, -18, 18, -2, 18, Blocks.GRASS_BLOCK.defaultBlockState());
        room(t, Blocks.WHITE_CONCRETE);
        t.fill(-2, 6, -3, 5, 6, 3, Blocks.AIR.defaultBlockState());
        CelestialTest.set("trace", on);
        CelestialTest.set("enabled", 1);
        sleep(90);
        t.shot("skylight", t.at(0, 2.5, -6.5), t.at(0, 2, 6));
        t.shot("outside", t.at(-14, 9, -16), t.at(0, 2, 0));
        t.fill(-2, 6, -3, 5, 6, 3, Blocks.WHITE_CONCRETE.defaultBlockState());
        t.set(0, 0, -2, Blocks.TORCH.defaultBlockState());
        t.set(5, 5, 4, Blocks.SEA_LANTERN.defaultBlockState());
        t.set(-6, 0, 5, Blocks.SOUL_LANTERN.defaultBlockState());
        sleep(80);
        t.shot("lamps", t.at(0, 2.5, -6.5), t.at(0, 1.5, 6));
        t.shot("lamps 2", t.at(6, 4.5, -6), t.at(-4, 0, 5));
        CelestialTest.set("enabled", 0);
        CelestialTest.set("trace", 1);
    }

    @Test(sizeX = 56, sizeZ = 56, timeout = 5000)
    @Coroutine
    public void cost(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        t.level().setDayTime(3500);
        CelestialTest.rain(t, false);
        new RenderTest().build(t, false);
        CelestialTest.set("enabled", 1);
        t.note("gpu", net.minecraft.client.Minecraft.getInstance().submit(() -> com.mojang.blaze3d.platform.GlUtil.getRenderer()).join());
        profile(true);
        for (int q = 1; q < 3; q++) for (int on = 0; on < 2; on++) {
            CelestialTest.set("quality", q);
            CelestialTest.set("trace", on);
            sleep(80);
            t.shot("quality " + q + " trace " + on, t.at(-16, 13, -25), t.at(0, 2, 0));
            RenderTest.time(t, "quality " + q + " trace " + on, 3);
            passes(t, "quality " + q + " trace " + on);
        }
        profile(false);
        CelestialTest.set("enabled", 0);
        CelestialTest.set("quality", 1);
    }

    /** 关掉再开，画面要一样。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 5000)
    @Coroutine
    public void again(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        t.level().setDayTime(3500);
        CelestialTest.rain(t, false);
        new RenderTest().build(t, false);
        CelestialTest.set("trace", 1);
        CelestialTest.set("enabled", 1);
        for (int i = 0; i < 3; i++) {
            sleep(20);
            t.shot("first " + i, t.at(-16, 13, -25), t.at(0, 2, 0));
        }
        for (int n = 0; n < 2; n++) {
            if (n == 1) CelestialTest.set("quality", 2);
            CelestialTest.set("trace", 0);
            sleep(20);
            if (n == 1) RenderTest.time(t, "loose", 2);
            CelestialTest.set("trace", 1);
            for (int i = 0; i < 5; i++) {
                sleep(i < 3 ? 20 : 60);
                t.shot((n == 0 ? "second " : "third ") + i, t.at(-16, 13, -25), t.at(0, 2, 0));
            }
        }
        CelestialTest.set("quality", 1);
        CelestialTest.set("enabled", 0);
    }

    /** 镜头横着扫过灯和柱子，看拖影和漏光。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 5000)
    @Coroutine
    public void sweep(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        t.level().setDayTime(18000);
        CelestialTest.rain(t, false);
        sleep(80);   // 区块刚传过来时客户端还没启用它的光照，这时放的灯会被漏掉
        t.fill(-18, -1, -18, 18, -1, 18, Blocks.STONE.defaultBlockState());
        t.fill(-8, 0, 9, 8, 5, 9, Blocks.WHITE_CONCRETE.defaultBlockState());
        for (int i = 0; i < 4; i++) t.fill(-6 + i * 3, 0, 5, -6 + i * 3, 3, 5, Blocks.QUARTZ_BLOCK.defaultBlockState());
        t.fill(5, -2, -4, 9, -1, 0, Blocks.WATER.defaultBlockState());
        t.fill(-9, 0, -2, -9, 3, 4, Blocks.GLASS.defaultBlockState());
        t.set(0, 0, 2, Blocks.TORCH.defaultBlockState());
        t.set(7, 0, 3, Blocks.SEA_LANTERN.defaultBlockState());
        CelestialTest.set("trace", 1);
        CelestialTest.set("enabled", 1);
        SteadyTest.look(t, t.at(-6, 3, -8), t.at(-3, 1, 5));
        sleep(80);
        for (int i = 0; i <= 12; i++) {
            SteadyTest.look(t, t.at(-6 + i, 3, -8), t.at(-3 + i * 0.5, 1, 5));
            sleep(1);
            if (i % 4 == 0) t.screenShot("moving " + i);
        }
        sleep(40);
        t.shot("still", t.at(6, 3, -8), t.at(3, 1, 5));
        CelestialTest.set("quality", 0);
        sleep(40);
        t.shot("low", t.at(6, 3, -8), t.at(3, 1, 5));
        CelestialTest.set("quality", 1);
        CelestialTest.set("trace", 0);
        sleep(40);
        t.shot("untraced", t.at(6, 3, -8), t.at(3, 1, 5));
        for (int i = 1; i < 8; i += 3) {
            var p = net.minecraft.core.BlockPos.containing(t.at(i, 0, 2));
            int server = t.level().getBrightness(net.minecraft.world.level.LightLayer.BLOCK, p);
            t.expect("the client knows the torch light at " + i, net.minecraft.client.Minecraft.getInstance().submit(() -> net.minecraft.client.Minecraft.getInstance().level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, p)).join()).near(server, 0.1);
        }
        CelestialTest.set("trace", 1);
        CelestialTest.set("enabled", 0);
        sleep(20);
        t.shot("vanilla", t.at(6, 3, -8), t.at(3, 1, 5));
    }

    static void profile(boolean on) {
        net.minecraft.client.Minecraft.getInstance().submit(() -> com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setRenderProfile(on)).join();
    }

    /** 显卡每个通道的耗时，比整帧时间稳。 */
    static void passes(TestSite t, String name) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        var m = mc.submit(com.gaodynasty.gdynworld.api.render.RenderMetrics::current).join();
        double all = 0;
        var rows = new java.util.TreeMap<String, Double>();
        for (var e : m.passes().entrySet()) { all += e.getValue().averageMs(); rows.put(e.getKey(), Math.round(e.getValue().averageMs() * 100) / 100.0); }
        t.note(name + " gpu", String.format("%.2f ms, timer %s, %s", all, m.gpuTiming(), rows));
    }

    /** 夜里船上的灯：光不该穿过船底。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 5000)
    @Coroutine
    public void hull(TestSite t) {
        if (t.eye() == null) return;
        CelestialTest.set("enabled", 0);
        t.level().setDayTime(18000);
        CelestialTest.rain(t, false);
        new RenderTest().build(t, false);
        sleep(40);
        t.shot("vanilla", t.at(-9, 3, -9), t.at(0, 3, -2));
        for (int on = 0; on < 2; on++) {
            CelestialTest.set("trace", on);
            CelestialTest.set("enabled", 1);
            sleep(80);
            t.shot("trace " + on, t.at(-9, 3, -9), t.at(0, 3, -2));
        }
        CelestialTest.set("enabled", 0);
    }
}
