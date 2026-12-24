package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Curve;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 沿曲线滑：不白白丢速度、跑得出头、甩得脱、拉得动、刹得住、跟着轨道动。 */
public class RailTest extends ScriptTest {
    private RigidBody cart(TestSite t, Vec3 at, boolean keep) {
        var b = Bodies.create(this, t.level(), Colliders.box(0.8, 0.6, 1.4)).at(at).ignore(Bodies.WORLD);
        if (keep) b.keep("test:cart");
        RigidBody out = b.spawn();
        out.drag(0);
        return out;
    }

    /** 立着的圆圈，半径 6。 */
    private static Curve ring(TestSite t) {
        List<Curve.Knot> k = new ArrayList<>();
        int n = 12;
        double r = 6, pull = 2 * Math.PI * r / n;
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n;
            k.add(new Curve.Knot(t.at(0, 8 - r * Math.cos(a), r * Math.sin(a)), new Vec3(0, Math.sin(a), Math.cos(a)).scale(pull), new Vec3(0, Math.cos(a), -Math.sin(a))));
        }
        return Curve.through(k, true);
    }

    /** 一直绕圈，机械能不变。values 是扣几处。 */
    @Test(sizeX = 24, sizeZ = 32, values = {1, 2})
    @Coroutine
    public void loops(TestSite t, double hooks) {
        Curve c = ring(t);
        t.expect("length", c.length()).near(2 * Math.PI * 6, 0.05);
        RigidBody b = cart(t, t.at(0, 2, 0), false);
        List<Joints.Rail> rails = new ArrayList<>();
        if (hooks == 1) rails.add(Joints.rail(this, b, b.position(), null, null, c).grip(Joints.Grip.ALIGN));
        else for (int s = -1; s <= 1; s += 2) rails.add(Joints.rail(this, b, b.position().add(0, 0, s * 0.6), null, null, c));
        b.velocity(new Vec3(0, 0, 22), new Vec3(-22 / 6.0, 0, 0));
        sleep(10);
        double g = b.gravity(), first = b.velocity().lengthSqr() / 2 + g * t.local(b.center()).y;
        double low = 1e9, high = 0;
        for (int i = 0; i < 100; i++) {
            sleep(1);
            low = Math.min(low, t.local(b.center()).y);
            high = Math.max(high, t.local(b.center()).y);
        }
        double last = b.velocity().lengthSqr() / 2 + g * t.local(b.center()).y;
        t.expect("goes over the top", high).near(14, 0.15);
        t.expect("and down again", low).near(2, 0.15);
        t.expect("energy kept", last / first).between(0.93, 1.05);
        Vec3 up = b.pose().rotate(new Vec3(0, 1, 0));
        t.expect("points at the middle", up.dot(t.at(0, 8, 0).subtract(b.center()).normalize())).above(0.98);
    }

    private static Curve hill(TestSite t) {
        Vec3 up = new Vec3(0, 1, 0);
        return Curve.through(List.of(new Curve.Knot(t.at(0, 8, -12), new Vec3(0, 0, 8), up), new Curve.Knot(t.at(0, 2, 0), new Vec3(0, 0, 10), up),
                new Curve.Knot(t.at(0, 3, 6), new Vec3(0, 3, 6), up)), false);
    }

    /** 从没接上的一头飞出去，速度带着走。 */
    @Test(sizeX = 24, sizeZ = 48)
    @Coroutine
    public void flies(TestSite t) {
        Curve c = hill(t);
        RigidBody b = cart(t, t.at(0, 8, -11), false);
        List<Boolean> out = new ArrayList<>();
        var rail = Joints.rail(this, b, b.position(), null, null, c).grip(Joints.Grip.ALIGN).onLeave(out::add);
        for (int i = 0; i < 200 && out.isEmpty(); i++) sleep(1);
        t.expect("left by the far end", out.equals(List.of(true)));
        t.expect("hook is gone", !rail.active());
        t.expect("speed from the drop", b.velocity().length()).between(12, 14.2);
        t.expect("flies up the ramp", b.velocity().y).above(4);
    }

    /** 弯太急就脱轨；链条拉得上坡；刹车停得住。 */
    @Test(sizeX = 24, sizeZ = 48)
    @Coroutine
    public void chains(TestSite t) {
        Curve c = hill(t);
        RigidBody b = cart(t, c.at(12), false);
        var rail = Joints.rail(this, b, b.position(), null, null, c).grip(Joints.Grip.ALIGN);
        rail.motor(-4, 200);
        sleep(40);
        t.expect("chain pulls it up", rail.speed()).near(-4, 0.3);
        rail.motor(0, 200);
        sleep(20);
        double at = rail.position();
        sleep(20);
        t.expect("brake holds on the slope", Math.abs(rail.position() - at)).below(0.02);
        List<String> news = new ArrayList<>();
        rail.breakAt(60, 0);
        rail.onBreak(() -> news.add("off"));
        rail.release();
        for (int i = 0; i < 100 && rail.active(); i++) sleep(1);
        t.expect("too tight, comes off", news.equals(List.of("off")));
    }

    /** 存档读回来还扣着；轨道装在物体上就跟着走。 */
    @Test(sizeX = 24, sizeZ = 48)
    @Coroutine
    public void carried(TestSite t) {
        RigidBody base = Bodies.create(this, t.level(), Colliders.box(3, 0.5, 9)).at(t.at(0, 6, 0)).gravityScale(0).mass(400).ignore(Bodies.WORLD).keep("test:base").spawn();
        base.drag(0);
        RigidBody b = cart(t, t.at(0, 7, -3), true);
        b.groups(List.of("test:cart"), List.of(Bodies.WORLD));
        base.groups(List.of(), List.of(Bodies.WORLD, "test:cart"));
        Joints.rail(this, b, b.position(), null, base, Curve.line(t.at(0, 7, -4), t.at(0, 7, 4))).grip(Joints.Grip.ALIGN).limits(0, 7.5).data().putString("x", "y");
        base.velocity(new Vec3(1, 0, 0), new Vec3(0, 0.4, 0));
        b.velocity(new Vec3(1, 0, 2), Vec3.ZERO);
        sleep(40);
        t.reopen();
        base = Bodies.find(t.level(), base.id());
        b = Bodies.find(t.level(), b.id());
        var j = (Joints.Rail) Joints.of(b).getFirst();
        t.expect("data kept", j.data().getString("x").equals("y"));
        sleep(100);
        Vec3 in = base.pose().local(b.center());
        t.expect("still on the moving rail", Math.hypot(in.x, in.y - 1)).below(0.05);
        t.expect("slid along", in.z).above(1);
        t.expect("carried away", base.position().distanceTo(t.at(0, 6, 0))).above(4);
        t.expect("rail end follows", j.atSecond().distanceTo(b.center())).below(0.05);
    }
}
