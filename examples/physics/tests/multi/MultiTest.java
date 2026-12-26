package multi;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestGuest;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestPlayer.Key;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;
import static com.gaodynasty.gdynworld.api.script.Co.waitUntil;

/** 联机：一个真的远程客户端，网络有延迟。只在 --guest 时跑。 */
public class MultiTest extends ScriptTest {
    private RigidBody deck(TestSite t, double z) {
        Map<BlockPos, BlockState> cells = new HashMap<>();
        for (int x = -2; x <= 2; x++) for (int k = -6; k <= 6; k++) cells.put(new BlockPos(x, 0, k), Blocks.OAK_PLANKS.defaultBlockState());
        return Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, 0, -0.5)), cells).at(t.at(0, 6, z)).gravityScale(0).keep("test:multi").spawn();
    }

    private static double off(Colliders.Pose deck, Vec3 who, Vec3 spot) {
        return deck == null || who == null ? 99 : deck.local(who).distanceTo(spot);
    }

    /** 站在开着的船上：自己看自己、服务端看他、他看船上的别人，都应该站在原来那一格。 */
    @Test(guests = 1, sizeX = 16, sizeZ = 224, timeout = 900, values = {4, 20})
    @Coroutine
    public void rides(TestSite t, double speed) {
        TestGuest g = t.guest();
        RigidBody deck = deck(t, -95);
        waitUntil(() -> g.pose(deck) != null);
        g.teleport(deck.position().add(0, 1.02, -3));
        waitUntil(g::here);   // 那一片的区块到齐了才算数
        TestPlayer other = t.player(0, 7.02, -95 + 3);
        g.lag(60, 20);
        for (int i = 0; i < 40; i++) {
            deck.velocity(Vec3.ZERO, Vec3.ZERO);   // 没有重力，人会把它踩下去
            sleep(1);
        }
        Vec3 mine = deck.pose().local(g.position()), his = deck.pose().local(other.position());
        t.expect("stands on it", Math.abs(mine.y - 1)).below(0.1);
        int fixed = g.seen().corrected();
        double self = 0, server = 0, seen = 0;
        int run = (int) (170 / speed * 20);
        run = Math.min(run, 240);
        for (int i = 0; i < run; i++) {
            double v = Math.min(speed, i * 0.3);
            deck.velocity(new Vec3(0, 0, v), Vec3.ZERO);
            sleep(1);
            if (g.raw().hasDisconnected()) break;
            self = Math.max(self, off(g.pose(deck), g.self(), mine));
            server = Math.max(server, off(deck.pose(), g.position(), mine));
            seen = Math.max(seen, off(g.pose(deck), g.player("Tester0"), his));
        }
        t.note("self", self);
        t.note("server", server);
        t.note("other", seen);
        t.expect("legs still", g.seen().strides().get("Tester0")).below(0.1);
        t.expect("my legs still", g.seen().strides().get("Guest")).below(0.1);
        t.expect("not kicked", !g.raw().hasDisconnected());
        t.note("corrected", g.seen().corrected() - fixed);
        t.expect("I stay put", self).below(0.6);
        t.expect("the server knows where I stand", server).below(0.6);
        t.expect("I see him stay put", seen).below(0.6);
        t.expect("not pulled back", g.seen().corrected() - fixed).below(1);
    }

    /** 船在转、在动，人在上面走。 */
    @Test(guests = 1, sizeX = 48, sizeZ = 160, timeout = 900)
    @Coroutine
    public void walks(TestSite t) {
        TestGuest g = t.guest();
        RigidBody deck = deck(t, -60);
        waitUntil(() -> g.pose(deck) != null);
        g.teleport(deck.position().add(0, 1.02, -5));
        waitUntil(g::here);   // 那一片的区块到齐了才算数
        g.lag(60, 20);
        sleep(40);
        int fixed = g.seen().corrected();
        g.look(deck.position().add(0, 2.6, 60));
        double server = 0;
        for (int i = 0; i < 160; i++) {
            deck.velocity(new Vec3(0, 0, Math.min(12, i * 0.3)), new Vec3(0, i < 80 ? 0.12 : -0.12, 0));
            if (i % 40 == 0) g.press(Key.FORWARD);
            if (i % 40 == 12) {
                g.release(Key.FORWARD);
                g.press(Key.BACK);
            }
            if (i % 40 == 24) g.release(Key.BACK);
            if (i == 105) g.press(Key.JUMP);
            if (i == 109) g.release(Key.JUMP);
            sleep(1);
            var pose = g.pose(deck);
            if (pose != null) server = Math.max(server, deck.pose().local(g.position()).distanceTo(pose.local(g.self())));
        }
        t.note("server", server);
        t.note("corrected", g.seen().corrected() - fixed);
        t.expect("still aboard", deck.pose().local(g.position()).y).near(1, 1.3);
        t.expect("server agrees", server).below(1.2);
        t.expect("not pulled back", g.seen().corrected() - fixed).below(2);
    }

    /** 开着的船上放方块、挖方块。 */
    @Test(guests = 1, sizeX = 16, sizeZ = 200, timeout = 900)
    @Coroutine
    public void builds(TestSite t) {
        TestGuest g = t.guest();
        RigidBody deck = deck(t, -90);
        var piece = deck.pieces().get(0);
        int had = piece.size();
        waitUntil(() -> g.pose(deck) != null);
        g.teleport(deck.position().add(0, 1.02, -3));
        waitUntil(g::here);   // 那一片的区块到齐了才算数
        g.give(new ItemStack(Items.OAK_PLANKS, 16));
        g.lag(60, 20);
        sleep(40);
        for (int i = 0; i < 160; i++) {
            deck.velocity(new Vec3(0, 0, Math.min(15, i * 0.3)), Vec3.ZERO);
            if (i == 60) g.click(deck, new Vec3(0, 1, 0), 0, 1);
            if (i == 88) t.note("clicked", g.seen().clicked());
            if (i == 90) t.expect("placed while moving", piece.size()).is(had + 1);
            if (i == 92) g.click(deck, new Vec3(1, 1, 0), 0, 1);
            if (i == 122) t.expect("placed another", piece.size()).is(had + 2);
            sleep(1);
        }
    }

    /** 网络差也能开车，座位跟着车。 */
    @Test(guests = 1, sizeX = 32, sizeZ = 224, timeout = 900)
    @Coroutine
    public void drives(TestSite t) {
        TestGuest g = t.guest();
        g.lag(80, 30);
        RigidBody car = t.machine("lordera_creation:physics/machines/DemoCar", 0, 0.9, -100);
        g.teleport(t.at(1.8, 0, -98.2));
        sleep(60);
        g.click(car, new Vec3(0.3, 0.1, 1.8), 0, 1);
        sleep(20);
        t.note("clicked", g.seen().clicked() + " from " + car.pose().local(g.position()));
        t.expect("sits", Seats.of(g.raw()) == car);
        g.press(Key.FORWARD);
        double off = 0;
        for (int i = 0; i < 100; i++) {
            sleep(1);
            var pose = g.pose(car);
            if (pose != null) off = Math.max(off, pose.position().distanceTo(g.self()));
        }
        t.expect("speed", car.velocity().z).above(12);
        t.expect("I sit in the car", off).below(1.6);
        g.release(Key.FORWARD);
        g.press(Key.BACK);
        sleep(50);
        g.release(Key.BACK);
        double z = g.position().z;
        t.note("car speed", car.velocity().length());
        g.press(Key.SNEAK);
        for (int i = 0; i < 40 && Seats.of(g.raw()) != null; i++) sleep(1);
        t.expect("got out", Seats.of(g.raw()) == null);
        t.expect("next to the car", g.position().distanceTo(car.position())).below(5);   // 车还在滑，马上量
        g.release(Key.SNEAK);
        sleep(30);
        t.expect("client agrees", g.self().distanceTo(g.position())).below(0.5);
    }

    /** 掉线重连：东西都还看得见、位置对。 */
    @Test(guests = 1, timeout = 1200)
    @Coroutine
    public void comesBack(TestSite t) {
        TestGuest g = t.guest();
        RigidBody deck = deck(t, 0);
        RigidBody crate = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(4, 0.5, 0)).mass(5).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        waitUntil(() -> g.pose(deck) != null);
        g.teleport(deck.position().add(0, 1.02, 0));
        waitUntil(g::here);   // 那一片的区块到齐了才算数
        for (int i = 0; i < 30; i++) {
            deck.velocity(Vec3.ZERO, Vec3.ZERO);
            sleep(1);
        }
        t.expect("sees both", g.pose(deck) != null && g.pose(crate) != null);
        g.rejoin();
        sleep(20);
        deck.pieces().get(0).set(new BlockPos(1, 1, 1), Blocks.GOLD_BLOCK.defaultBlockState());
        waitUntil(g::here);
        for (int i = 0; i < 30; i++) {
            deck.velocity(Vec3.ZERO, Vec3.ZERO);
            sleep(1);
        }
        t.expect("sees both again", g.pose(deck) != null && g.pose(crate) != null);
        t.expect("same place", g.pose(crate).position().distanceTo(crate.position())).below(0.02);
        t.expect("still on the deck", Math.abs(deck.pose().local(g.position()).y - 1)).below(0.1);
        t.expect("client agrees", g.self().distanceTo(g.position())).below(0.1);
    }

    /** 错开几个 1/16 格的层：远程玩家看得见、站得稳、点一下接着放，断线回来还是那样。 */
    @Test(guests = 1, timeout = 1200)
    @Coroutine
    public void layers(TestSite t) {
        TestGuest g = t.guest();
        double s = 1 / 16.0;
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) Bodies.place(t.level(), t.at(x + 5 * s, 2 + 7 * s, z + 3 * s), Blocks.STONE_BRICKS.defaultBlockState());
        sleep(3);
        RigidBody layer = Bodies.near(t.level(), t.at(0, 2.5, 0), 6).get(0);
        waitUntil(() -> g.pose(layer) != null);
        Vec3 top = t.at(0.5, 3 + 7 * s, 0.5);
        g.teleport(top.add(0, 0.02, 0));
        waitUntil(g::here);
        g.give(new ItemStack(Items.OAK_PLANKS, 16));
        g.lag(60, 20);
        sleep(40);
        t.expect("one layer", Bodies.near(t.level(), t.at(0, 2.5, 0), 6).size()).is(1);
        t.expect("server has him on top", g.position().y).near(top.y, 0.02);
        t.expect("so does he", g.self().y).near(top.y, 0.02);
        int had = layer.pieces().get(0).size();
        g.click(t.at(2, 3 + 7 * s, 2), 0, 1);
        sleep(20);
        t.expect("placed on the layer", layer.pieces().get(0).size()).is(had + 1);
        g.rejoin();
        sleep(20);
        waitUntil(g::here);
        waitUntil(() -> g.pose(layer) != null);
        sleep(30);
        t.expect("same place after coming back", g.pose(layer).position().distanceTo(layer.position())).below(0.001);
        t.expect("still standing", g.self().y).near(top.y, 0.03);
    }

    /** 服务端界面会话走真的网络：开得出来、来回有回音，断线就关。 */
    @Test(guests = 1, timeout = 1200)
    @Coroutine
    public void session(TestSite t) {
        TestGuest g = t.guest();
        waitUntil(g::here);
        g.lag(80, 20);
        var shop = new demo.ShopSession(9);
        t.expect("opened", shop.open(g.raw()));
        sleep(40);
        t.expect("still open", shop.isOpen() && shop.closed == null);
        t.expect("round trip ticks", shop.delay.get()).between(2, 30);
        g.rejoin();
        sleep(20);
        t.expect("closed when he left", shop.closed == com.gaodynasty.gdynworld.api.ui.UiSession.Reason.GONE);
        waitUntil(g::here);
    }
}
