package kit;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import creation.physics.CartItem;
import creation.physics.CoasterCart;
import creation.physics.Props;
import creation.physics.TrackItem;
import creation.physics.Tracks;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 过山车：链条、环、弹射、刹车、断轨飞跃、挂成一列、装在会动的东西上。 */
public class CoasterTest extends ScriptTest {
    private static final Vec3 UP = new Vec3(0, 1, 0), Z = new Vec3(0, 0, 1);
    private final TrackItem track = new TrackItem();

    /** 一串控制点：位置和方向，每个 6 个数。 */
    private List<RigidBody> lay(TestSite t, RigidBody on, double[][] at, boolean loop) {
        List<RigidBody> out = new ArrayList<>();
        for (double[] a : at) {
            Vec3 up = a.length > 6 ? new Vec3(a[6], a[7], a[8]) : UP;
            out.add(track.place(t.level(), on, t.at(a[0], a[1], a[2]), new Vec3(a[3], a[4], a[5]), up));
        }
        for (int i = 0; i < out.size() - (loop ? 0 : 1); i++) out.get(i).data().putUUID("next", out.get((i + 1) % out.size()).id());
        Tracks.refresh(t.level());
        return out;
    }

    private static Tracks.Run run(TestSite t, RigidBody anchor) {
        return Tracks.of(t.level()).stream().filter(r -> r.anchors.contains(anchor.id())).findFirst().orElseThrow();
    }

    /** 链条拉上坡、冲下来、翻一个立着的环、刹住。 */
    @Test(sizeX = 32, sizeZ = 96)
    @Coroutine
    public void circuit(TestSite t) {
        double r = 5, c = 10;
        var a = lay(t, null, new double[][]{{0, 1.5, -40, 0, 0, 1}, {0, 2, -34, 0, 0.6, 1}, {0, 17, -20, 0, 0.6, 1}, {0, 18.5, -15, 0, 0, 1}, {0, 1.5, c - 5, 0, 0, 1},
                {0.7, 1.5 + r, c + r, 0, 1, 0, 0, 0, -1}, {1.4, 1.5 + 2 * r, c, 0, 0, -1, 0, -1, 0}, {2.1, 1.5 + r, c - r, 0, -1, 0, 0, 0, 1},
                {2.8, 1.5, c + 4, 0, 0, 1}, {2.8, 1.5, c + 12, 0, 0, 1}, {2.8, 1.5, c + 24, 0, 0, 1}}, false);
        Props.set(a.get(0), "zone", 1);
        Props.set(a.get(1), "zone", 1);
        Props.set(a.get(2), "zone", 1);
        Props.set(a.get(9), "zone", 2);
        Props.set(a.get(9), "zone_speed", 0);
        Tracks.refresh(t.level());
        var run = run(t, a.getFirst());
        t.expect("one track", run.anchors.size()).is(11);
        RigidBody cart = new CartItem().place(t.level(), run, 2);
        var car = t.part(cart, CoasterCart.class);
        sleep(40);
        t.expect("chain speed", car.speed()).near(4, 0.3);
        double top = 0, most = 0, fast = 0, high = 0, upside = 1;
        boolean always = true;
        for (int i = 0; i < 260; i++) {
            sleep(1);
            fast = Math.max(fast, car.speed());
            Vec3 p = t.local(cart.position());
            double e = cart.velocity().lengthSqr() / 2 + cart.gravity() * p.y;
            if (p.z < -14) top = Math.max(top, e);
            else if (p.z < 10) most = Math.max(most, e);
            if (p.z > 0) high = Math.max(high, p.y);
            upside = Math.min(upside, cart.pose().rotate(UP).y);
            always &= car.railed();
            if (i == 175) t.shot("circuit", t.at(-24, 12, 0), t.at(0, 7, 0));
        }
        t.note("fast", fast + " upside " + upside + " high " + high + " end " + t.local(cart.position()));
        t.expect("never came off", always);
        t.expect("fast at the bottom", fast).above(20);
        t.expect("no energy out of nowhere", most / top).between(0.8, 1.04);
        t.expect("went over upside down", upside).below(-0.95);
        t.expect("brakes at the end", Math.abs(car.speed())).below(0.05);
        t.expect("inside the brake run", t.local(cart.position()).z).between(c + 11, c + 24);
    }

    /** 弹射出去，飞过断口，落到下一段接着跑。后面挂着的车也一样。 */
    @Test(sizeX = 24, sizeZ = 128, values = {1, 3})
    @Coroutine
    public void jump(TestSite t, double cars) {
        var a = lay(t, null, new double[][]{{0, 1.5, -50, 0, 0, 1}, {0, 1.5, -26, 0, 0, 1}, {0, 3, -14, 0, 0.35, 1}}, false);
        Props.set(a.getFirst(), "zone", 3);
        Props.set(a.getFirst(), "zone_speed", 22);
        var b = lay(t, null, new double[][]{{0, 3.2, -4, 0, -0.35, 1}, {0, 1.5, 10, 0, 0, 1}, {0, 1.5, 60, 0, 0, 1}}, false);
        Tracks.refresh(t.level());
        var item = new CartItem();
        List<RigidBody> all = new ArrayList<>();
        for (int i = 0; i < cars; i++) {
            all.add(item.place(t.level(), run(t, a.getFirst()), 8 - i * 2.2));
            sleep(1);
        }
        t.expect("one row", all.getFirst().position().distanceTo(all.getLast().position())).near((cars - 1) * 2.2, 0.1);
        int flown = 0;
        var trail = new StringBuilder();
        for (int i = 0; i < 130 && t.local(all.getFirst().position()).z < 45; i++) {
            sleep(1);
            if (!t.part(all.getFirst(), CoasterCart.class).railed()) flown++;
            if (flown > 0 && flown < 16) trail.append(String.format(" [%.2f %.2f | %.2f v%.1f %.1f | up%.2f]", t.local(all.getFirst().position()).z, t.local(all.getFirst().position()).y, all.getFirst().pose().rotate(Z).y, all.getFirst().velocity().z, all.getFirst().velocity().y, all.getFirst().spin().x));
            if (flown == 6) t.shot("jump " + cars, all.getFirst().position().add(-9, 3, 0), all.getFirst().position());
        }
        t.note("trail", trail);
        t.note("flown", flown + " end " + t.local(all.getFirst().position()) + " " + all.getFirst().velocity());
        t.expect("really flew", flown).above(3);
        for (RigidBody x : all) {
            t.expect("landed on the next piece", t.part(x, CoasterCart.class).railed());
            t.expect("still running", x.velocity().z).above(8);
        }
        t.expect("still one row", all.getFirst().position().distanceTo(all.getLast().position())).near((cars - 1) * 2.2, 0.15);
    }

    /** 首尾接成圈，轨道拆一个点车也跟着换到新的上面；存档回来接着跑。 */
    @Test(sizeX = 40, sizeZ = 40)
    @Coroutine
    public void ring(TestSite t) {
        double r = 12;
        double[][] at = new double[8][];
        for (int i = 0; i < 8; i++) {
            double x = Math.PI * 2 * i / 8;
            at[i] = new double[]{r * Math.cos(x), 2, r * Math.sin(x), -Math.sin(x), 0, Math.cos(x)};
        }
        var a = lay(t, null, at, true);
        var run = run(t, a.getFirst());
        t.expect("closed", run.curve.loop());
        RigidBody cart = new CartItem().place(t.level(), run, run.curve.length() - 0.3);
        Props.set(a.getFirst(), "zone", 3);
        Props.set(a.getFirst(), "zone_speed", 12);
        sleep(80);
        t.expect("driven round", cart.velocity().length()).above(8);
        double far = 0;
        for (int i = 0; i < 60; i++) {
            sleep(1);
            far = Math.max(far, Math.abs(t.local(cart.position()).horizontalDistance() - r));
        }
        t.expect("keeps to the ring", far).below(0.4);
        a.get(3).data().putInt("nudge", 1);   // 轨道重算一遍，车换到新的上面，不丢速度
        double was = cart.velocity().length();
        sleep(7);
        t.expect("keeps going on the rebuilt track", cart.velocity().length()).above(was * 0.8);
        t.reopen();
        sleep(20);
        RigidBody back = Bodies.find(t.level(), cart.id());
        t.expect("still on it", t.part(back, CoasterCart.class).railed());
        t.expect("still moving", back.velocity().length()).above(5);
    }

    /** 轨道装在会动的船上，船动车也跟着。 */
    @Test(sizeX = 32, sizeZ = 32)
    @Coroutine
    public void onAShip(TestSite t) {
        RigidBody ship = Bodies.create(this, t.level(), Colliders.box(4, 0.5, 14)).at(t.at(0, 8, 0)).gravityScale(0).mass(200).look(Blocks.OAK_PLANKS.defaultBlockState()).keep("test:ship").spawn();
        ship.drag(0);
        var a = lay(t, ship, new double[][]{{0, 9, -6, 0, 0, 1}, {0, 10, 0, 0, 0, 1}, {0, 9, 6, 0, 0, 1}}, false);
        var run = run(t, a.getFirst());
        t.expect("belongs to the ship", run.on == ship);
        RigidBody cart = new CartItem().place(t.level(), run, 5);
        ship.velocity(new Vec3(3, 0, 0), new Vec3(0, 0.5, 0));
        for (RigidBody x : a) x.velocity(new Vec3(3, 0, 0), Vec3.ZERO);
        cart.velocity(new Vec3(3, 0, 0), Vec3.ZERO);
        sleep(30);
        var car = t.part(cart, CoasterCart.class);
        t.expect("still hooked", car.railed());
        Vec3 in = ship.pose().local(cart.position());
        t.expect("above the deck", Math.abs(in.x)).below(0.15);
        t.expect("rolls down on its own", Math.abs(car.speed())).above(0.5);
    }
}
