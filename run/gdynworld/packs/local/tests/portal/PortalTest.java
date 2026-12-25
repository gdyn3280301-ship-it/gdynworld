package portal;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Portals;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.script.ClientScriptParams;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.await;
import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 一扇朝 +z，一扇朝 -x：往 -z 走进去，应该往 -x 走出来。 */
public class PortalTest extends ScriptTest {
    static Portals.Portal[] pair(TestSite t) {
        for (var p : Portals.all(t.level())) p.close();
        var in = Portals.open(t.level(), t.at(-5, 0.02, -3), 0, 2, 3);
        var out = Portals.open(t.level(), t.at(7, 0.02, 3), 90, 2, 3);
        in.link(out);
        return new Portals.Portal[]{in, out};
    }

    static void close(Portals.Portal[] p) {
        p[0].close();
        p[1].close();
    }

    /** 出来以后在出口正面，速度大小没变，方向转到 -x。 */
    static void out(TestSite t, String name, Vec3 at, Vec3 v) {
        t.note(name, t.local(at) + " v " + v);
        t.expect(name + " x", t.local(at).x).between(1.5, 7.1);
        t.expect(name + " z", t.local(at).z).between(2, 4);
        t.expect(name + " heads out", v.x).below(-0.05);
        t.expect(name + " sideways", Math.abs(v.z)).below(0.05);
    }

    static void go(TestSite t, String name, Entity e) {
        e.setPos(t.at(-5, 1, -1.5));
        e.setNoGravity(true);
        e.setDeltaMovement(0, 0, -0.5);
    }

    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void thingsGoThrough(TestSite t) {
        var doors = pair(t);
        var item = new ItemEntity(t.level(), 0, 0, 0, new ItemStack(Items.APPLE));
        go(t, "item", item);
        t.level().addFreshEntity(item);
        var arrow = EntityType.ARROW.create(t.level());
        go(t, "arrow", arrow);
        t.level().addFreshEntity(arrow);
        var pig = t.spawn(EntityType.PIG, -5, 1, -1.5);
        pig.setNoAi(false);
        go(t, "pig", pig);
        sleep(8);
        out(t, "item", item.position(), item.getDeltaMovement());
        out(t, "arrow", arrow.position(), arrow.getDeltaMovement());
        t.note("pig", t.local(pig.position()));
        t.expect("pig x", t.local(pig.position()).x).between(1.5, 7.1);
        item.discard();
        arrow.discard();
        pig.discard();

        RigidBody ball = Bodies.create(this, t.level(), Colliders.box(0.6, 0.6, 0.6)).at(t.at(-5, 1.5, -1)).gravityScale(0).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        ball.velocity(new Vec3(0, 0, -6), new Vec3(0, 0, 2));
        sleep(12);
        out(t, "body", ball.center(), ball.velocity());
        t.expect("body speed", ball.velocity().length()).between(5, 6.1);
        t.expect("body spin turns", ball.spin().x).between(1.5, 2.1);
        t.note("spin", ball.spin());
        ball.close();

        // 从背面过、从旁边过都不算
        var back = new ItemEntity(t.level(), 0, 0, 0, new ItemStack(Items.APPLE));
        go(t, "back", back);
        back.setPos(t.at(-5, 1, -5));
        back.setDeltaMovement(0, 0, 0.5);
        t.level().addFreshEntity(back);
        var beside = new ItemEntity(t.level(), 0, 0, 0, new ItemStack(Items.APPLE));
        go(t, "beside", beside);
        beside.setPos(t.at(-3, 1, -1.5));
        t.level().addFreshEntity(beside);
        sleep(8);
        t.expect("from behind", t.local(back.position()).x).between(-5.1, -4.9);
        t.expect("beside", t.local(beside.position()).x).between(-3.1, -2.9);
        back.discard();
        beside.discard();
        close(doors);
    }

    static int color(TestSite t, String name, double x, double y) {
        try {
            var img = javax.imageio.ImageIO.read(t.image(name).toFile());
            return img.getRGB((int) (img.getWidth() * x), (int) (img.getHeight() * y)) & 0xFFFFFF;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** 出口前面 4 格一堵金墙，出口背后贴着一堵红墙：从入口看进去应该是金的，不能有红的。 */
    static void scene(TestSite t) {
        t.fill(1, 0, 0, 1, 4, 6, Blocks.GOLD_BLOCK.defaultBlockState());
        t.fill(8, 0, 1, 8, 4, 5, Blocks.RED_CONCRETE.defaultBlockState());
    }

    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void seeThrough(TestSite t) {
        if (t.eye() == null) {
            t.note("skipped", "needs --view");
            return;
        }
        var doors = pair(t);
        scene(t);
        t.spawn(EntityType.SHEEP, 4, 0, 3).setNoAi(true);
        sleep(30);
        t.shot("front", t.at(-5, 1.6, 2), t.at(-5, 1.6, -3));
        int c = color(t, "front", 0.5, 0.35);
        t.note("middle", Integer.toHexString(c));
        t.expect("gold red", c >> 16).above(110);
        t.expect("gold green", c >> 8 & 255).above(80);
        t.expect("gold blue", c & 255).below(60);
        t.shot("side", t.at(-2.5, 1.6, 0.5), t.at(-5, 1.6, -3));
        t.shot("back", t.at(-5, 1.6, -7), t.at(-5, 1.6, -3));
        t.shot("touching", t.at(-5, 1.6, -2.9), t.at(-5, 1.6, -4));
        t.shot("almost", t.at(-5, 1.6, -2.7), t.at(-6, 1.4, -4));
        t.shot("steep", t.at(-4.3, 2.4, -2.6), t.at(-5.3, 0.5, -3.2));
        t.shot("far", t.at(6, 6, -5), t.at(-2, 1, -1));
        close(doors);
    }

    /** 面对面的两扇：一层套一层，走进去还在两扇中间；交错的两扇：一刻里能连着穿。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void facingAndCrossing(TestSite t) {
        for (var p : Portals.all(t.level())) p.close();
        var a = Portals.open(t.level(), t.at(-4, 0.02, 0), -90, 2, 3);
        var b = Portals.open(t.level(), t.at(4, 0.02, 0), 90, 2, 3);
        a.link(b);
        t.fill(0, 0, -3, 0, 2, -3, Blocks.GOLD_BLOCK.defaultBlockState());
        t.fill(-2, 0, 2, -2, 1, 2, Blocks.DIAMOND_BLOCK.defaultBlockState());
        var ball = new ItemEntity(t.level(), 0, 0, 0, new ItemStack(Items.APPLE));
        ball.setPos(t.at(0, 1, 0));
        ball.setNoGravity(true);
        ball.setDeltaMovement(-0.9, 0, 0);
        t.level().addFreshEntity(ball);
        sleep(30);
        t.expect("still between", t.local(ball.position()).x).between(-4.1, 4.1);
        t.expect("still heading on", ball.getDeltaMovement().x).below(-0.01);
        ball.discard();
        if (t.eye() != null) {
            t.shot("corridor", t.at(1.5, 1.7, 0.4), t.at(-4, 1.5, 0));
            var views = new int[1];
            t.client(() -> views[0] = com.gaodynasty.gdynworld.internal.client.portal.PortalView.views());
            t.expect("levels", views[0]).above(2.5);
        }
        close(new Portals.Portal[]{a, b});

        var c = Portals.open(t.level(), t.at(0, 0.02, 0), 0, 3, 3);
        var d = Portals.open(t.level(), t.at(0, 0.02, 0), 90, 3, 3);
        c.link(d);
        if (t.eye() != null) {
            sleep(5);
            t.shot("crossed", t.at(-3, 1.8, 3), t.at(0, 1.4, 0));
            t.shot("crossedNear", t.at(-0.8, 1.6, 0.9), t.at(0, 1.4, 0));
        }
        // 紧挨着交线斜着走：穿一扇出来马上又对着另一扇
        var quick = new ItemEntity(t.level(), 0, 0, 0, new ItemStack(Items.APPLE));
        quick.setPos(t.at(-0.4, 1, 0.5));
        quick.setNoGravity(true);
        quick.setDeltaMovement(0.7, 0, -0.9);
        t.level().addFreshEntity(quick);
        sleep(20);
        t.note("quick", t.local(quick.position()) + " v " + quick.getDeltaMovement());
        t.expect("not lost", quick.position().distanceTo(t.at(0, 1, 0))).below(15);
        quick.discard();
        close(new Portals.Portal[]{c, d});
    }

    public static void set(String param, double value) {
        Minecraft.getInstance().submit(() -> {
            for (var d : ClientScriptParams.all()) if (d.scriptId().contains("CelestialShaders") && d.id().equals(param)) ClientScriptParams.set(d, value);
        }).join();
    }

    /** 开着天穹光影：主画面有光影，门里是原版的光，两边都不能花屏。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void withShaders(TestSite t) {
        if (t.eye() == null) return;
        long day = t.level().getDayTime();
        t.level().setDayTime(3500);
        var doors = pair(t);
        scene(t);
        set("quality", 1);
        set("enabled", 1);
        sleep(80);
        t.shot("warm", t.at(-5, 1.6, 2), t.at(-5, 1.6, -3));
        sleep(40);
        t.shot("shaders", t.at(-3, 2.2, 3), t.at(-5, 1.6, -3));
        int c = color(t, "shaders", 0.5, 0.42);
        t.note("middle", Integer.toHexString(c));
        t.expect("still gold", (c >> 16) - (c & 255)).above(50);
        set("enabled", 0);
        t.level().setDayTime(day);
        close(doors);
    }

    /** 拿着道具点两处地面，再潜行收掉；关掉服务端开关，开着的也收掉。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void item(TestSite t) {
        for (var p : Portals.all(t.level())) p.close();
        var who = t.player(0, 0, 0);
        who.mode(GameType.CREATIVE);
        who.give(com.gaodynasty.gdynworld.api.script.ScriptItem.stackOf("lordera_creation:physics_portal", 1));
        who.look(t.at(4, 0, 0));
        who.use();
        sleep(10);
        t.expect("first", Portals.all(t.level()).size()).is(1);
        who.look(t.at(-4, 0, 0));
        who.use();
        sleep(10);
        var all = Portals.all(t.level());
        t.expect("two", all.size()).is(2);
        t.expect("linked", all.get(0).other() != null);
        t.expect("faces me", all.get(0).normal().x).below(-0.9);
        who.press(com.gaodynasty.gdynworld.api.test.TestPlayer.Key.SNEAK);
        sleep(3);
        who.use();
        sleep(2);
        t.expect("closed", Portals.all(t.level()).size()).is(0);
    }

    /** 第一人称走过去，任何一帧镜头都不能在自己身体里（隔着门看见远处的自己是对的）。来回十趟，出门的那一帧落在两刻之间的哪里每趟都不一样。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void neverSeesSelf(TestSite t) {
        var me = t.eye();
        if (me == null) return;
        var doors = pair(t);
        scene(t);
        me.setGameMode(GameType.SURVIVAL);
        var seen = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.Consumer<net.neoforged.neoforge.client.event.RenderPlayerEvent.Pre> on = e -> {
            var at = e.getPoseStack().last().pose().getTranslation(new org.joml.Vector3f());   // 离镜头多远
            if (e.getEntity() == Minecraft.getInstance().player && Math.sqrt(at.x * at.x + (at.y + 1.62) * (at.y + 1.62) + at.z * at.z) < 0.9) seen.incrementAndGet();
        };
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderPlayerEvent.Pre.class, on);
        for (int i = 0; i < 10; i++) {
            Vec3 from = t.at(-5, 0, -0.6 - i * 0.02);
            me.teleportTo(t.level(), from.x, from.y, from.z, 180, 0);
            sleep(8);
            t.client(() -> Minecraft.getInstance().options.keyUp.setDown(true));
            sleep(18);
            t.client(() -> Minecraft.getInstance().options.keyUp.setDown(false));
            sleep(3);
        }
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(on);
        me.setGameMode(GameType.SPECTATOR);
        close(doors);
        t.expect("came through", t.local(me.position()).x).above(1);
        t.expect("frames with my own body", seen.get()).is(0);
    }

    /** 真的按着 W 走过去，再退回来。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void walkThrough(TestSite t) {
        var me = t.eye();
        if (me == null) {
            t.note("skipped", "needs --view");
            return;
        }
        var doors = pair(t);
        scene(t);
        me.setGameMode(GameType.SURVIVAL);
        Vec3 from = t.at(-5, 0, 0);
        me.teleportTo(t.level(), from.x, from.y, from.z, 180, 0);
        sleep(20);
        t.client(() -> Minecraft.getInstance().options.keyUp.setDown(true));
        for (int i = 0; i < 20; i++) {
            t.screenShot("walk" + (i < 10 ? "0" : "") + i);
            sleep(1);
        }
        t.client(() -> Minecraft.getInstance().options.keyUp.setDown(false));
        sleep(6);
        Vec3 at = t.local(me.position());
        t.note("after", at + " yaw " + me.getYRot());
        t.expect("came out x", at.x).between(2, 7);
        t.expect("came out z", at.z).between(2.2, 3.8);
        t.expect("facing", Math.abs(net.minecraft.util.Mth.wrapDegrees(me.getYRot() - 90))).below(2);
        var seen = new Vec3[1];
        t.client(() -> seen[0] = Minecraft.getInstance().player.position());
        t.expect("both sides agree", seen[0].distanceTo(me.position())).below(0.2);
        me.setGameMode(GameType.SPECTATOR);
        close(doors);
    }

    /** 从网络连进来的客户端走过去，延迟忽高忽低，来回十趟：服务端不拉回，两边位置一致。 */
    @Test(sizeX = 20, sizeZ = 14, guests = 1)
    @Coroutine
    public void guestWalks(TestSite t) {
        var g = t.guest();
        var doors = pair(t);
        int good = 0;
        for (int i = 0; i < 10; i++) {
            g.lag(20 + i * 15, i % 3 * 20);
            g.teleport(t.at(-5, 0, -1));
            sleep(16);
            g.look(t.at(-5, 1.6, -9));
            sleep(8);
            g.press(com.gaodynasty.gdynworld.api.test.TestPlayer.Key.FORWARD);
            sleep(14);
            g.release(com.gaodynasty.gdynworld.api.test.TestPlayer.Key.FORWARD);
            sleep(14);
            Vec3 at = t.local(g.position());
            t.note("trip " + i, at);
            // 客户端一直盯着原来那一点，出门后是斜着走的
            if (at.x > 2 && at.x < 7 && at.z > 0 && at.z < 3.8 && g.self().distanceTo(g.position()) < 0.2) good++;
        }
        t.expect("good trips", good).is(10);
        close(doors);
    }

    /** 开关看穿画面，差多少帧。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void cost(TestSite t) {
        if (!t.benching() || t.eye() == null) {
            t.note("skipped", "needs --bench --view");
            return;
        }
        var doors = pair(t);
        sleep(20);
        int was = com.gaodynasty.gdynworld.internal.config.GdynClientConfig.portalViews();
        await(t.compare("one door, 5 blocks away", t.at(-5, 1.6, 2), t.at(-5, 1.6, -3), 16,
                on -> com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setPortalViews(on ? 2 : 0)));
        await(t.compare("one door, filling the screen", t.at(-5, 1.6, -1.8), t.at(-5, 1.6, -3), 16,
                on -> com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setPortalViews(on ? 2 : 0)));
        com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setPortalViews(was);
        close(doors);
    }

    /** 地上一扇、墙上一扇，大小还不一样：掉进去的从墙里横着飞出来，猪跟着变小；从背面过不去。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void anyWay(TestSite t) {
        for (var p : Portals.all(t.level())) p.close();
        var floor = Portals.open(t.level(), t.at(-5, 0.02, 0), new Vec3(0, 1, 0), new Vec3(0, 0, -1), 2, 2);
        var wall = Portals.open(t.level(), t.at(5, 2, 0), new Vec3(-1, 0, 0), new Vec3(0, 1, 0), 1, 1);
        t.expect("floor up", floor.up().z).below(-0.99);
        floor.link(wall);
        floor.resize(true);
        var apple = new ItemEntity(t.level(), 0, 0, 0, new ItemStack(Items.APPLE));
        apple.setPos(t.at(-5, 3, 0));
        apple.setDeltaMovement(0, 0, 0);
        t.level().addFreshEntity(apple);
        var pig = t.spawn(EntityType.PIG, -5, 1.5, 0);
        float tall = pig.getBbHeight();
        sleep(20);
        t.note("apple", t.local(apple.position()) + " pig " + t.local(pig.position()) + " " + pig.getBbHeight());
        t.expect("apple left the wall", t.local(apple.position()).x).between(0, 5);
        t.expect("pig left the wall", t.local(pig.position()).x).between(0, 5.2);
        t.expect("pig is half", pig.getBbHeight() / tall).between(0.45, 0.55);
        apple.discard();
        pig.discard();
        floor.close();
        t.expect("other", wall.other() == null);
        wall.close();
    }

    /** 边开边挪、转、变形；门板扫过不动的东西也算过了门；形状外面的不算。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void moves(TestSite t) {
        var doors = pair(t);
        var still = new ItemEntity(t.level(), 0, 0, 0, new ItemStack(Items.APPLE));
        still.setPos(t.at(-5, 1, -2));
        still.setNoGravity(true);
        still.setDeltaMovement(0, 0, 0);
        t.level().addFreshEntity(still);
        doors[0].move(doors[0].center().add(0, 0, 2), 10);
        sleep(14);
        t.note("swept", t.local(still.position()));
        t.expect("swept through", t.local(still.position()).x).between(5, 7.1);
        still.discard();

        doors[0].roll(90, 5).size(3, 3, 5);
        sleep(7);
        t.expect("rolled", Math.abs(doors[0].up().x)).above(0.99);
        t.expect("bigger", doors[0].width()).between(2.99, 3.01);
        doors[0].shape(Portals.star(5, 0.4), 5);
        sleep(7);
        // 星星两只角之间的缺口：在长方形里，在轮廓外
        var gap = new ItemEntity(t.level(), 0, 0, 0, new ItemStack(Items.APPLE));
        Vec3 c = t.local(doors[0].center());
        gap.setPos(t.at(c.x + 1.2, c.y + 1.2, c.z + 1));
        gap.setNoGravity(true);
        gap.setDeltaMovement(0, 0, -0.4);
        t.level().addFreshEntity(gap);
        sleep(8);
        t.expect("missed the star", t.local(gap.position()).x).below(0);
        gap.discard();
        close(doors);
    }

    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void looks(TestSite t) {
        if (t.eye() == null) return;
        for (var p : Portals.all(t.level())) p.close();
        scene(t);
        var floor = Portals.open(t.level(), t.at(-5, 0.02, -1), new Vec3(0, 1, 0), new Vec3(0, 0, -1), 3, 3);
        var wall = Portals.open(t.level(), t.at(7, 2, 3), new Vec3(-1, 0, 0), new Vec3(0, 1, 0), 3, 3);
        floor.link(wall);
        sleep(10);
        t.shot("floor", t.at(-5, 3, 2.5), t.at(-5, 0, -1));
        int c = color(t, "floor", 0.45, 0.64);
        t.expect("gold in the floor", (c >> 16) - (c & 255)).above(60);
        floor.place(t.at(-5, 2, -2), new Vec3(0.3, 0.4, 1), new Vec3(0, 1, 0), 0).shape(Portals.polygon(48), 0);
        sleep(5);
        t.shot("tilted", t.at(-4, 2.2, 2), t.at(-5, 2, -2));
        floor.shape(Portals.star(5, 0.5), 0).size(1.5, 1.5, 0);
        sleep(5);
        t.shot("smallStar", t.at(-5, 2.4, 1), t.at(-5, 2, -2));
        int was = com.gaodynasty.gdynworld.internal.config.GdynClientConfig.portalDepth();
        com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setPortalDepth(0);
        sleep(5);
        t.shot("off", t.at(-5, 2.4, 1), t.at(-5, 2, -2));
        com.gaodynasty.gdynworld.internal.config.GdynClientConfig.setPortalDepth(was);
        floor.close();
        wall.close();
    }

    /** 掉进地上的门：镜头转过去，出来站着，位置两边一致。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void fallThrough(TestSite t) {
        var me = t.eye();
        if (me == null) return;
        for (var p : Portals.all(t.level())) p.close();
        var floor = Portals.open(t.level(), t.at(-5, 0.02, 0), new Vec3(0, 1, 0), new Vec3(0, 0, -1), 2, 2);
        var wall = Portals.open(t.level(), t.at(5, 1.5, 0), new Vec3(-1, 0, 0), new Vec3(0, 1, 0), 2, 2);
        floor.link(wall);
        me.setGameMode(GameType.SURVIVAL);
        Vec3 from = t.at(-5, 3, 0);
        me.teleportTo(t.level(), from.x, from.y, from.z, 180, 30);
        for (int i = 0; i < 16; i++) {
            t.screenShot("fall" + (i < 10 ? "0" : "") + i);
            sleep(1);
        }
        sleep(20);
        t.note("after", t.local(me.position()) + " yaw " + me.getYRot() + " pitch " + me.getXRot());
        t.expect("came out", t.local(me.position()).x).between(-1, 5);
        t.expect("on the ground", t.local(me.position()).y).between(-0.1, 0.1);
        var seen = new Vec3[1];
        t.client(() -> seen[0] = Minecraft.getInstance().player.position());
        t.expect("both sides agree", seen[0].distanceTo(me.position())).below(0.2);
        me.setGameMode(GameType.SPECTATOR);
        floor.close();
        wall.close();
    }

    private RigidBody floating(TestSite t, Vec3 at, Vec3 size) {
        return Bodies.create(this, t.level(), Colliders.box(size.x, size.y, size.z)).at(at).mass(2).gravityScale(0).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
    }

    private RigidBody beam(TestSite t, Vec3 at, Vec3 size) {
        return Bodies.create(this, t.level(), Colliders.box(size.x, size.y, size.z)).at(at).mass(2).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
    }

    /** 一根梁插在门里：两头都搭在地上，那边撞墙这边就停，那边被推这边跟着退，撤了墙整根过去。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void halfThrough(TestSite t) {
        var doors = pair(t);
        t.fill(5, 0, 1, 5, 2, 5, Blocks.GOLD_BLOCK.defaultBlockState());   // 出口前 1 格
        RigidBody beam = beam(t, t.at(-5, 0.31, -1.4), new Vec3(0.6, 0.6, 3));
        for (int i = 0; i < 50; i++) {
            beam.push(new Vec3(0, 0, -2));
            sleep(1);
        }
        Vec3 c = t.local(beam.center());
        t.note("against the far wall", c + " v " + beam.velocity());
        t.expect("stopped with one block through", c.z).between(-2.65, -2.3);
        t.expect("level", c.y).between(0.25, 0.34);
        t.expect("not turned", Math.abs(beam.pose().rotate(new Vec3(0, 0, 1)).z)).above(0.99);
        if (t.eye() != null) {
            t.shot("halfIn", t.at(-2.5, 1.8, 0.5), t.at(-5, 0.6, -3));
            t.shot("halfInBack", t.at(-3, 1.8, -6), t.at(-5, 0.6, -3));
            t.shot("halfOut", t.at(6, 2.4, 5.5), t.at(6.6, 0.3, 3));
        }
        sleep(30);
        t.expect("rests", beam.velocity().length()).below(0.05);
        t.expect("still level", t.local(beam.center()).y).between(0.25, 0.34);

        t.fill(5, 0, 1, 5, 2, 5, Blocks.AIR.defaultBlockState());
        double z = t.local(beam.center()).z;
        RigidBody ball = beam(t, t.at(4.6, 0.31, 3), new Vec3(0.6, 0.6, 0.6));
        ball.velocity(new Vec3(8, 0, 0), Vec3.ZERO);
        sleep(15);
        t.note("pushed from the far side", t.local(beam.center()) + " ball " + t.local(ball.center()));
        t.expect("pushed back", t.local(beam.center()).z - z).above(0.15);
        ball.close();

        for (int i = 0; i < 40 && t.local(beam.center()).x < 0; i++) {
            beam.push(new Vec3(0, 0, -2));
            sleep(1);
        }
        c = t.local(beam.center());
        t.note("crossed", c + " v " + beam.velocity());
        t.expect("came out", c.x).between(4, 7.1);
        t.expect("kept its speed", beam.velocity().x).below(-0.5);
        t.expect("level after", c.y).between(0.25, 0.36);
        sleep(30);
        t.expect("lies there", t.local(beam.center()).y).between(0.25, 0.36);
        beam.close();
        close(doors);
    }

    /** 地上的门连着墙上的门：一头朝下的重力、一头横着伸出来，东西掉进去飞出来；生物能站在露出来的那半上。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void halfTurned(TestSite t) {
        for (var p : Portals.all(t.level())) p.close();
        var floor = Portals.open(t.level(), t.at(-5, 0.02, 0), new Vec3(0, 1, 0), new Vec3(0, 0, -1), 2, 2);
        var wall = Portals.open(t.level(), t.at(5, 1.5, 0), new Vec3(-1, 0, 0), new Vec3(0, 1, 0), 2, 2);
        floor.link(wall);
        RigidBody box = beam(t, t.at(-5, 2.5, 0), new Vec3(0.8, 0.8, 0.8));
        sleep(30);
        t.note("fell through", t.local(box.center()) + " v " + box.velocity());
        t.expect("out of the wall", t.local(box.center()).x).between(-4, 4.5);
        t.expect("on the ground", t.local(box.center()).y).between(0.35, 0.45);
        box.close();
        floor.close();
        wall.close();

        var doors = pair(t);
        RigidBody plank = beam(t, t.at(-5, 0.31, -2.5), new Vec3(1.6, 0.6, 3));
        sleep(10);
        var pig = t.spawn(EntityType.PIG, 6.5, 1.5, 3);
        pig.setNoAi(false);
        pig.setPos(t.at(6.4, 1.5, 3));
        sleep(8);
        t.note("pig", t.local(pig.position()));
        t.expect("stands on the far half", t.local(pig.position()).y).between(0.5, 0.75);
        pig.discard();
        plank.close();
        close(doors);
    }

    /** 比门大的过不去：立在空地上的门，横着的梁卡在门框上，竖过来就能过；大门连小门按小的算；大个子生物也不送。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void tooBig(TestSite t) {
        var doors = pair(t);
        doors[0].move(doors[0].center().add(0, 1, 0), 0);
        doors[1].size(2, 2, 0);   // 进口大，出口只有 2 格宽
        sleep(2);
        RigidBody wide = floating(t, t.at(-5, 2.5, -1.5), new Vec3(2.6, 0.5, 0.5)), slim = null;
        for (int i = 0; i < 25; i++) {
            wide.velocity(new Vec3(0, 0, -5), Vec3.ZERO);
            sleep(1);
        }
        Vec3 c = t.local(wide.center());
        t.note("stuck", c + "");
        t.expect("wide one stays", c.x).between(-6, -4);
        t.expect("wide one stops at the door", c.z).between(-3.05, -2.6);
        wide.close();
        slim = floating(t, t.at(-5, 2.5, -1), new Vec3(0.5, 0.5, 2.6));
        slim.velocity(new Vec3(0, 0, -5), Vec3.ZERO);
        sleep(25);
        t.note("slim", t.local(slim.center()) + " v " + slim.velocity());
        t.expect("lengthways goes through", t.local(slim.center()).x).between(-4, 6);
        t.expect("without losing speed", slim.velocity().length()).above(4.5);
        slim.close();

        // 从门旁边过去的不受影响
        RigidBody by = floating(t, t.at(-1.5, 2.5, -1), new Vec3(0.5, 0.5, 0.5));
        by.velocity(new Vec3(0, 0, -6), Vec3.ZERO);
        sleep(15);
        t.expect("passes beside", t.local(by.center()).z).below(-4.5);
        by.close();
        close(doors);
    }

    /** 40 个小方块全骑在门面上，比起门没连着的时候每刻多花多少。 */
    @Test(sizeX = 24, sizeZ = 16)
    @Coroutine
    public void halfCost(TestSite t) {
        for (var p : Portals.all(t.level())) p.close();
        var in = Portals.open(t.level(), t.at(-5, 6, 0), new Vec3(0, 0, 1), new Vec3(0, 1, 0), 10, 10);
        var out = Portals.open(t.level(), t.at(8, 6, 0), new Vec3(-1, 0, 0), new Vec3(0, 1, 0), 10, 10);
        double[] took = new double[2];
        for (int round = 0; round < 2; round++) {
            if (round == 1) in.link(out);
            var all = new java.util.ArrayList<RigidBody>();
            for (int i = 0; i < 40; i++) {
                RigidBody b = floating(t, t.at(-5 + (i % 8 - 3.5) * 1.1, 6 + (i / 8 - 2) * 1.1, 0.1), new Vec3(0.8, 0.8, 0.8));
                b.velocity(Vec3.ZERO, new Vec3(0, 0, 0.5));   // 一直转着，不睡
                all.add(b);
            }
            sleep(20);
            long from = t.level().getServer().getTickCount();
            double sum = 0;
            for (int i = 0; i < 40; i++) {
                sum += t.level().getServer().getTickTimesNanos()[(t.level().getServer().getTickCount() - 1 + 100) % 100] / 1e6;
                sleep(1);
            }
            took[round] = sum / 40;
            for (var b : all) b.close();
            sleep(5);
        }
        t.note("ms per tick", "apart " + took[0] + " half through " + took[1]);
        t.expect("extra", took[1] - took[0]).below(8);
        in.close();
        out.close();
    }

    /** 三格木头的梁，正骑在门面上：进口这边露 2.3 格，出口那边露 0.7 格。 */
    private RigidBody straddle(TestSite t) {
        var blocks = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (int z = -1; z <= 1; z++) blocks.put(new BlockPos(0, 0, z), Blocks.OAK_PLANKS.defaultBlockState());
        return Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), blocks).at(t.at(-5, 1.52, -2.2)).gravityScale(0).spawn();
    }

    /** 没有重力、没人碰的横梁骑在门上，加一块、拆一块都不该自己动起来。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void halfStaysPut(TestSite t) {
        var doors = pair(t);
        RigidBody beam = straddle(t);
        var piece = beam.pieces().get(0);
        sleep(10);
        Vec3 at = beam.position();
        t.note("alone", beam.position().subtract(t.at(0, 0, 0)) + " v " + beam.velocity());
        t.expect("alone", beam.velocity().length()).below(0.01);
        piece.set(new BlockPos(0, 0, -2), Blocks.OAK_PLANKS.defaultBlockState());
        sleep(15);
        t.note("longer", beam.position().subtract(t.at(0, 0, 0)) + " v " + beam.velocity());
        piece.destroy(new BlockPos(0, 0, -2), false);
        sleep(15);
        t.note("shorter", beam.position().subtract(t.at(0, 0, 0)) + " v " + beam.velocity());
        t.expect("still there", beam.position().distanceTo(at)).below(0.05);
        beam.close();
        close(doors);
    }

    /** 骑在门上的物体，服务端问「这里有没有东西」：露在哪边就算在哪边。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void halfIsThere(TestSite t) {
        var doors = pair(t);
        RigidBody beam = straddle(t);
        sleep(4);
        var near = Bodies.ray(t.level(), t.at(-5, 1.52, 1), t.at(-5, 1.52, -6));
        t.expect("near ray", near == null ? 0 : near.distance()).between(1.6, 1.8);
        var far = Bodies.ray(t.level(), t.at(3, 1.52, 3), t.at(9, 1.52, 3));
        t.expect("far ray", far == null ? 0 : far.distance()).between(3.2, 3.4);
        t.expect("far normal", far == null ? 0 : far.normal().x).below(-0.9);
        t.expect("nothing behind the door", Bodies.ray(t.level(), t.at(-5, 1.52, -6), t.at(-5, 1.52, -3.1)) == null);
        var stone = Blocks.STONE.defaultBlockState();
        var any = net.minecraft.world.phys.shapes.CollisionContext.empty();
        t.expect("room behind the door", t.level().isUnobstructed(stone, t.block(-6, 1, -5), any));
        t.expect("no room where it sticks out", !t.level().isUnobstructed(stone, t.block(6, 1, 2), any));
        t.expect("no room on this side", !t.level().isUnobstructed(stone, t.block(-6, 1, -3), any));
        var piece = beam.pieces().get(0);
        t.level().destroyBlock(piece.at(new BlockPos(0, 0, -1)), true);   // 掉落物从露出来的那头掉
        // 落点有一点随机，偶尔正好在门面前；门背后那边怎么都不该有
        var drops = t.level().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(t.at(5, 0, 1.5), t.at(8, 3, 4.5)));
        var here = t.level().getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(t.at(-6.5, 0, -6), t.at(-3.5, 3, -1)));
        t.expect("one drop", drops.size() + here.size()).is(1);
        t.expect("none behind the door", here.stream().noneMatch(e -> e.getZ() < t.at(0, 0, -3).z));
        drops.forEach(Entity::discard);
        here.forEach(Entity::discard);
        beam.close();
        close(doors);
    }

    /** 真的鼠标键盘：隔着门放、挖、打，和在露出来的半截上放、挖。 */
    @Test(sizeX = 20, sizeZ = 14)
    @Coroutine
    public void handsThrough(TestSite t) {
        var me = t.eye();
        if (me == null) {
            t.note("skipped", "needs --view");
            return;
        }
        var doors = pair(t);
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        Vec3 eye = t.at(-5.4, 1.75, -1), to = t.at(-5.4, 1.75, -4);   // 脚要在地面以上，不然服务端会把人拉回去
        me.setGameMode(GameType.CREATIVE);
        t.level().setBlockAndUpdate(t.block(5, 1, 3), Blocks.STONE.defaultBlockState());
        me.setItemInHand(hand, new ItemStack(Items.FURNACE, 3));
        sleep(10);
        t.press(eye, to, false, 1);
        sleep(12);
        var put = t.level().getBlockState(t.block(6, 1, 3));
        t.expect("placed beyond the door", put.is(Blocks.FURNACE));
        if (put.is(Blocks.FURNACE)) t.expect("faces me through the door", put.getValue(net.minecraft.world.level.block.FurnaceBlock.FACING) == net.minecraft.core.Direction.EAST);
        t.screenShot("aim");
        t.press(eye, to, true, 1);
        for (int i = 0; i < 60 && !t.level().getBlockState(t.block(6, 1, 3)).isAir(); i++) sleep(1);   // 刚开游戏时客户端会卡一下
        t.expect("creative dig", t.level().getBlockState(t.block(6, 1, 3)).isAir());
        me.setGameMode(GameType.SURVIVAL);
        me.setItemInHand(hand, new ItemStack(Items.DIAMOND_PICKAXE));
        sleep(3);
        t.press(eye, to, true, 40);
        sleep(50);
        t.expect("survival dig", t.level().getBlockState(t.block(5, 1, 3)).isAir());
        me.setGameMode(GameType.CREATIVE);
        t.level().setBlockAndUpdate(t.block(5, 1, 3), Blocks.CHEST.defaultBlockState());
        sleep(5);
        t.press(eye, to, false, 1);
        sleep(12);
        t.expect("opens a chest", t.screens().stream().anyMatch(x -> x.contains("Container")));
        t.level().setBlockAndUpdate(t.block(5, 1, 3), Blocks.AIR.defaultBlockState());
        var pig = t.spawn(EntityType.PIG, 5.9, 0.7, 3.4);
        pig.setNoAi(true);
        pig.setNoGravity(true);
        sleep(8);
        t.press(eye, t.at(-5.4, 1.35, -4), true, 1);
        sleep(8);
        t.expect("hits the pig", pig.getHealth()).below(10);
        pig.discard();

        Vec3 aside = t.at(-1.5, 0.13, 5);   // 人别站在横梁里，会把它顶走
        me.teleportTo(aside.x, aside.y, aside.z);
        sleep(5);
        RigidBody beam = straddle(t);
        var piece = beam.pieces().get(0);
        me.setItemInHand(hand, new ItemStack(Items.OAK_PLANKS, 9));
        sleep(8);
        Vec3 there = t.at(3.4, 1.75, 3), end = t.at(7, 1.75, 3);
        t.press(there, end, false, 1);
        sleep(12);
        t.screenShot("half");
        t.expect("placed on the half that came out", piece.get(new BlockPos(0, 0, -2)).is(Blocks.OAK_PLANKS));
        t.press(there, end, true, 1);
        sleep(12);
        t.expect("dug it back", piece.get(new BlockPos(0, 0, -2)).isAir());
        t.expect("only that one", piece.get(new BlockPos(0, 0, -1)).is(Blocks.OAK_PLANKS));
        // 从进口这边点它的侧面
        t.press(t.at(-1.5, 1.75, -1.6), t.at(-6, 1.75, -1.6), false, 1);   // 横梁会漂一点，站远些，别挡着要放的那格
        sleep(12);
        t.expect("placed on the near side", piece.get(new BlockPos(1, 0, 1)).is(Blocks.OAK_PLANKS) || piece.get(new BlockPos(1, 0, 0)).is(Blocks.OAK_PLANKS));
        beam.close();
        close(doors);
    }
}
