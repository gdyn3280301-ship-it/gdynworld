package kit;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.Parts;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestPlayer.Key;
import com.gaodynasty.gdynworld.api.test.TestSite;
import creation.physics.BalloonItem;
import creation.physics.BearingItem;
import creation.physics.DamperItem;
import creation.physics.GyroItem;
import creation.physics.KitItem;
import creation.physics.LinkItem;
import creation.physics.Links;
import creation.physics.Props;
import creation.physics.RopeItem;
import creation.physics.SliderItem;
import creation.physics.SpringItem;
import creation.physics.Thruster;
import creation.physics.ThrusterItem;
import creation.physics.TorsionItem;
import creation.physics.WeldItem;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 创造附属的物理调试物品。 */
public class KitTest extends ScriptTest {
    private static final String NS = KitItem.NS;

    private RigidBody box(TestSite t, double x, double y, double z, double size, double mass) {
        RigidBody b = Bodies.create(this, t.level(), Colliders.box(size, size, size)).at(t.at(x, y, z)).mass(mass).look(Blocks.COPPER_BLOCK.defaultBlockState()).keep("test:kit").spawn();
        b.drag(0);
        return b;
    }

    private static int ropes(TestSite t) {
        int n = 0;
        for (var j : Joints.all(t.level())) if (Links.kind(j).equals("rope")) n++;
        return n;
    }

    /** 世界上的一点。 */
    private static KitItem.Spot world(TestSite t, double x, double y, double z, Vec3 out) {
        return new KitItem.Spot(null, t.at(x, y, z), out);
    }

    private static KitItem.Spot on(RigidBody b, double x, double y, double z, Vec3 out) {
        return new KitItem.Spot(b, new Vec3(x, y, z), out);
    }

    private static final Vec3 UP = new Vec3(0, 1, 0), DOWN = new Vec3(0, -1, 0), EAST = new Vec3(1, 0, 0);

    private static void set(Joints.Joint j, String key, double v) {
        j.data().putDouble(key, v);
        Links.apply(j);
    }

    /** 弹簧挂重物：伸长 = 重量 ÷ 软硬，两头受的力一样大。 */
    @Test
    @Coroutine
    public void spring(TestSite t) {
        RigidBody b = box(t, 0, 6, 0, 1, 2);
        Joints.Joint j = new SpringItem().join(world(t, 0, 9, 0, DOWN), on(b, 0, 0.5, 0, UP));
        t.expect("rest length", j.data().getDouble("length")).near(2.5, 0.01);
        sleep(120);
        double w = b.mass() * b.gravity();
        t.expect("stretch", ((Joints.Rope) j).length() - 2.5).near(w / 60, 0.05);
        j.force();
        sleep(3);
        t.expect("pulls with its weight", j.force()).near(w, w * 0.05);
        set(j, "stiff", 200);
        sleep(120);
        t.expect("stiffer stretches less", ((Joints.Rope) j).length() - 2.5).near(w / 200, 0.03);
    }

    /** 轴承自由、匀速、停在角度上。 */
    @Test
    @Coroutine
    public void bearing(TestSite t) {
        RigidBody b = box(t, 0, 4, 0, 1, 3);
        var j = (Joints.Hinge) new BearingItem().join(world(t, 0, 4, 0, EAST), on(b, 0, 0, 0, EAST));
        set(j, "mode", 1);
        sleep(40);
        t.expect("turns", b.spin().x).near(Math.toRadians(90), 0.05);
        set(j, "angle", 45);
        set(j, "mode", 2);
        sleep(80);
        t.expect("stops at the angle", j.angle()).near(45, 2);
        t.expect("axis", Math.abs(j.axis().x)).above(0.99);
        t.reopen();
        var back = (Joints.Hinge) Joints.of(Bodies.find(t.level(), b.id())).getFirst();
        t.expect("still a bearing", Links.kind(back).equals("bearing"));
        sleep(20);
        t.expect("still holds", back.angle()).near(45, 2);
    }

    @Test
    @Coroutine
    public void torsion(TestSite t) {
        RigidBody b = box(t, 0, 4, 0, 1, 2);
        var j = (Joints.Hinge) new TorsionItem().join(world(t, 0, 4, 0, UP), on(b, 0, 0, 0, UP));
        b.velocity(Vec3.ZERO, new Vec3(0, 6, 0));
        double most = 0;
        for (int i = 0; i < 20; i++) {
            sleep(1);
            most = Math.max(most, Math.abs(j.angle()));
        }
        t.expect("gives", most).above(5);
        sleep(80);
        t.expect("comes back", j.angle()).near(0, 1);
    }

    /** 绞盘吊起来，慢慢的；滑轨有头有尾。 */
    @Test(sizeX = 24)
    @Coroutine
    public void winchAndSlider(TestSite t) {
        RigidBody b = box(t, -4, 0.5, 0, 1, 5);
        Joints.Joint rope = new RopeItem().join(world(t, -4, 9, 0, DOWN), on(b, 0, 0.5, 0, UP));
        double was = Links.out(rope);
        t.expect("as long as it is", was).near(8, 0.01);
        rope.data().putDouble("out", was);
        set(rope, "length", 3);
        RigidBody s = box(t, 4, 3, 0, 1, 2);
        var rail = (Joints.Custom) new SliderItem().join(on(s, 0.5, 0, 0, EAST), world(t, 6, 3, 0, new Vec3(-1, 0, 0)));
        set(rail, "travel", 2);
        set(rail, "mode", 1);
        sleep(15);
        double first = t.local(b.position()).y;
        t.expect("does not jump", first).below(3);
        sleep(60);
        t.expect("hauled up", t.local(b.position()).y).near(5.5, 0.1);
        t.expect("slider stops at its end", Math.abs(t.local(s.position()).x - 4)).near(2, 0.05);
        t.expect("and stays level", t.local(s.position()).y).near(3, 0.02);
    }

    /** 推进器推得动，力从焊点过去；焊得不牢就自己飞了。 */
    @Test(sizeX = 48, sizeZ = 24)
    @Coroutine
    public void thruster(TestSite t) {
        RigidBody a = Bodies.create(this, t.level(), Colliders.box(2, 1, 2)).at(t.at(0, 0.51, 0)).mass(8).material(0, 0).keep("test:kit").spawn();
        a.drag(0);
        RigidBody p = new ThrusterItem().place(t.level(), on(a, -1, 0, 0, new Vec3(-1, 0, 0)));
        p.drag(0);
        sleep(2);
        t.expect("idle", a.velocity().horizontalDistance()).below(0.05);
        p.data().putBoolean("on", true);
        Props.set(p, "power", 40);
        a.push(new Vec3(0, 0.01, 0));
        sleep(20);
        t.expect("speeds up", a.velocity().x).near(40 / (a.mass() + p.mass()), 0.5);
        var weld = Joints.between(p, a);
        set(weld, "break", 100);
        Props.set(p, "power", 4000);
        sleep(10);
        t.expect("too strong, comes off", !weld.active());
        t.expect("flies away alone", p.velocity().length()).above(a.velocity().length() + 5);
    }

    /** 阻尼器：重物匀速往下沉，速度 = 重量 ÷ 阻尼。 */
    @Test
    @Coroutine
    public void damper(TestSite t) {
        RigidBody b = box(t, 0, 7, 0, 1, 2);
        Joints.Joint j = new DamperItem().join(world(t, 0, 9, 0, DOWN), on(b, 0, 0.5, 0, UP));
        sleep(20);
        t.expect("sinks steadily", -b.velocity().y).near(b.gravity() * b.mass() / 20, 0.1);
        set(j, "damp", 200);
        sleep(10);
        t.expect("stiffer is slower", -b.velocity().y).near(b.gravity() * b.mass() / 200, 0.05);
    }

    /** 陀螺仪：推歪了、转起来了，自己停下、站正；关掉就不管。 */
    @Test(sizeX = 24, values = {0, 1})
    @Coroutine
    public void gyro(TestSite t, double off) {
        RigidBody b = box(t, 0, 5, 0, 2, 8);
        Joints.rope(this, b, b.position(), null, b.position()).range(0, 0);   // 吊住重心，只剩转动
        RigidBody g = new GyroItem().place(t.level(), on(b, 0, 1, 0, UP));
        g.data().putBoolean("off", off == 1);
        sleep(6);
        b.velocity(Vec3.ZERO, new Vec3(1.5, 2, 0));
        sleep(80);
        double up = b.pose().rotate(new Vec3(0, 1, 0)).y;
        if (off == 1) t.expect("still turning", b.spin().length()).above(0.5);
        else {
            t.expect("stopped turning", b.spin().length()).below(0.1);
            t.expect("upright", up).above(0.98);
        }
    }

    @Test(sizeX = 24)
    @Coroutine
    public void balloon(TestSite t) {
        RigidBody a = box(t, 0, 0.5, 0, 1, 1.8);
        a.drag(1);
        RigidBody b = new BalloonItem().place(t.level(), on(a, 0, 0.5, 0, UP));
        sleep(60);
        t.expect("lifts it", t.local(a.position()).y).above(1.5);
        TestPlayer p = t.player(0, 0, 6);
        p.raw().getAbilities().flying = true;
        p.teleport(b.position().add(0, 0, 2.5));
        p.punch(b);
        sleep(3);
        t.expect("pops", !b.active());
        sleep(80);
        t.expect("falls back", t.local(a.position()).y).near(0.5, 0.05);
    }

    private static TestPlayer creative(TestSite t, String item) {
        TestPlayer p = t.player(0, 0, -4);
        p.mode(GameType.CREATIVE);
        p.give(new ItemStack(ItemScript.itemOf(NS + item)));
        return p;
    }

    private static void act(TestPlayer p, String action) {
        Parts.engineRunAction(p.raw(), InteractionHand.MAIN_HAND, action);
    }

    /** 真的拿着物品点：两角框住变成物体，再点放回去。 */
    @Test
    @Coroutine
    public void physicalizer(TestSite t) {
        t.fill(-1, 0, 0, 1, 1, 1, Blocks.OAK_PLANKS.defaultBlockState());
        TestPlayer p = creative(t, "physicalizer");
        sleep(5);
        p.look(t.at(-0.5, 0.3, 0));
        sleep(1);
        p.use();
        sleep(6);
        p.look(t.at(1.5, 1.7, 0));
        sleep(1);
        p.use();
        sleep(6);
        var made = Bodies.kept(t.level(), NS + "lifted").stream().filter(b -> b.position().closerThan(t.at(0, 0, 0), 8)).toList();
        t.expect("one body", made.size()).is(1);
        t.expect("the front layer", made.getFirst().pieces().getFirst().size()).is(6);
        p.look(made.getFirst().center());
        sleep(1);
        p.use();
        sleep(6);
        t.expect("put back", !made.getFirst().active());
        t.expect("blocks again", t.level().getBlockState(t.block(0, 1, 0)).is(Blocks.OAK_PLANKS));
    }

    /** 抓、转、扔、冻住。 */
    @Test(sizeX = 32, sizeZ = 48)
    @Coroutine
    public void handle(TestSite t) {
        RigidBody b = box(t, 0, 0.5, 2, 1, 4);
        TestPlayer p = creative(t, "physics_handle");
        sleep(5);
        p.look(b.center());
        sleep(1);
        p.use();
        Vec3 eye = p.raw().getEyePosition();
        double far = b.position().distanceTo(eye);
        p.look(eye.add(3, 2, 5));
        sleep(40);
        t.expect("follows the crosshair", b.position().subtract(eye).normalize().dot(p.raw().getLookAngle())).above(0.98);
        Vec3 still = b.position();
        sleep(5);
        t.expect("held up", b.position().distanceTo(still)).below(0.01);
        for (int i = 0; i < 3; i++) act(p, "up");
        for (int i = 0; i < 6; i++) act(p, "yaw_up");
        sleep(40);
        t.expect("further away", b.position().distanceTo(eye)).above(far * 1.2);
        p.press(Key.SNEAK);
        sleep(1);
        p.use();
        sleep(6);
        p.release(Key.SNEAK);
        Vec3 at = b.position();
        sleep(20);
        t.expect("frozen in the air", b.position().distanceTo(at)).below(0.02);
        p.use();
        sleep(3);
        t.expect("thawed by grabbing", Links.frozen(b) == null);
        sleep(20);
        var was = b.orientation(new org.joml.Quaterniond());
        com.gaodynasty.gdynworld.api.script.ScriptEvents.client("lordera_creation:physics_turn").emit(new com.gaodynasty.gdynworld.api.script.ScriptEvents.ClientEvent(p.raw(),
                com.gaodynasty.gdynworld.api.script.ScriptEvents.of("lordera_creation:physics_turn").num("yaw", 1.2).num("pitch", 0)));
        sleep(30);
        t.expect("turned by the mouse", 2 * Math.acos(Math.min(1, Math.abs(b.orientation(new org.joml.Quaterniond()).dot(was))))).near(1.2, 0.1);
        act(p, "lock");
        sleep(3);
        Vec3 locked = b.position();
        p.look(eye.add(-3, 0, 5));
        sleep(20);
        t.expect("locked still", b.position().distanceTo(locked)).below(0.02);
        p.look(b.center());
        sleep(1);
        act(p, "lock");
        t.expect("released by a second click", Links.frozen(b) == null);
        p.look(b.center());
        sleep(1);
        p.use();
        sleep(3);
        act(p, "toss");
        sleep(3);
        t.expect("thrown", b.velocity().length()).above(15);
    }

    /** 调节器：选中、换项、滚轮改数、拆掉。 */
    @Test
    @Coroutine
    public void adjuster(TestSite t) {
        RigidBody b = box(t, 0, 3, 2, 1, 2);
        Joints.Joint j = new SpringItem().join(world(t, 0, 7, 2, DOWN), on(b, 0, 0.5, 0, UP));
        TestPlayer p = creative(t, "physics_adjuster");
        sleep(60);
        p.look(t.at(0, 5.5, 2));
        sleep(1);
        p.use();
        sleep(6);
        act(p, "up");
        t.expect("stiffer", j.data().getDouble("stiff")).near(75, 0.01);
        p.use();
        sleep(6);
        act(p, "down");
        t.expect("less damping", j.data().getDouble("damp")).near(3.2, 0.01);
        p.press(Key.SNEAK);
        sleep(1);
        p.use();
        sleep(3);
        t.expect("taken off", !j.active());
    }

    /** 手册里的例子：继承 LinkItem，一行就是一种新连接。只有阻尼没有弹力的，重物匀速往下沉。 */
    private static final class Damper extends LinkItem {
        Damper() {
            super("test_damper");
        }

        @Override protected Joints.Joint link(Spot a, Spot b, Spot from) {
            return Joints.rope(this, a.body(), a.world(), b.body(), b.world()).spring(0, 0, 20, 1e6);
        }
    }

    @Test
    @Coroutine
    public void ownKind(TestSite t) {
        RigidBody b = box(t, 0, 12, 0, 1, 2);
        new Damper().join(world(t, 0, 14, 0, DOWN), on(b, 0, 0.5, 0, UP));
        sleep(40);
        t.expect("sinks at weight / damping", -b.velocity().y).near(2 * 19.62 / 20, 0.1);
    }

    /** 真的手拿着弹簧点两头：按得久一点会连着触发好几次，也得连上，而且只连一条。只在 --view 时跑。 */
    @Test(sizeX = 16, sizeZ = 16, values = {1, 5, 9, 14})
    @Coroutine
    public void byHand(TestSite t, double hold) {
        var eye = t.eye();
        if (eye == null) return;
        t.fill(-3, 7, -1, 3, 7, 5, Blocks.STONE_BRICKS.defaultBlockState());
        RigidBody b = box(t, 0, 3.5, 2, 1, 2);
        Joints.fix(this, b, null);
        eye.setGameMode(GameType.CREATIVE);
        eye.getAbilities().flying = true;
        eye.onUpdateAbilities();
        eye.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ItemScript.itemOf(NS + "physics_spring")));
        Vec3 stand = t.at(0, 3, -1.5);
        sleep(5);
        t.press(stand, t.at(0, 3.5, 2), false, (int) hold);
        sleep((int) hold + 14);
        t.press(stand, t.at(0, 7, 1), false, (int) hold);
        sleep((int) hold + 14);
        eye.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        t.expect("links", Joints.of(b).size() - 1).is(1);
    }

    /** 点在会响应右键的机器上：是连上，不是坐进去。 */
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void byHandOnCar(TestSite t) {
        var eye = t.eye();
        if (eye == null) return;
        RigidBody car = t.machine("lordera_creation:physics/machines/DemoCar", 0, 0.9, 0);
        eye.setGameMode(GameType.CREATIVE);
        eye.getAbilities().flying = true;
        eye.onUpdateAbilities();
        eye.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ItemScript.itemOf(NS + "physics_rope")));
        sleep(50);
        int before = ropes(t);
        Vec3 stand = car.position().add(3.2, 1.6, 0);
        t.press(stand, car.position().add(0, 0.2, 0), false, 3);
        sleep(16);
        t.expect("not sitting", eye.getVehicle() == null);
        t.press(stand, stand.add(-0.2, -3, 1.6), false, 3);
        sleep(16);
        eye.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        t.expect("rope on the car", ropes(t) - before).is(1);
    }

    /** 摆在一起看样子。 */
    @Test(sizeX = 32, sizeZ = 32)
    @Coroutine
    public void looks(TestSite t) {
        LinkItem[] kinds = {new SpringItem(), new RopeItem(), new BearingItem(), new TorsionItem(), new SliderItem(), new WeldItem()};
        t.fill(-10, 6, 0, 10, 6, 0, Blocks.STONE_BRICKS.defaultBlockState());
        for (int i = 0; i < kinds.length; i++) {
            double x = -8 + i * 3;
            boolean far = i < 2;
            RigidBody b = box(t, x, far ? 3 : 5.4, 0.5, 1, 2);
            Joints.Joint j = kinds[i].join(world(t, x, 6, 0.5, i == 4 ? EAST : DOWN), on(b, 0, 0.5, 0, UP));
            if (i == 1) set(j, "length", 4);
            if (i == 2) set(j, "mode", 1);
        }
        RigidBody c = box(t, 9, 0.5, 0.5, 1, 6);
        new BalloonItem().place(t.level(), on(c, 0, 0.5, 0, UP));
        RigidBody u = new ThrusterItem().place(t.level(), on(c, 0, 0, -0.5, new Vec3(0, 0, -1)));
        Props.set(u, "power", 20);
        u.data().putBoolean("on", true);
        TestPlayer p = creative(t, "physics_adjuster");
        sleep(60);
        t.shot("links", t.at(-3, 4.5, -7), t.at(-3, 4.3, 0));
        t.shot("motor", t.at(10, 2.5, -5), t.at(9, 1.5, 0));
        if (t.eye() != null) {   // 真的玩家拿着调节器看：受力箭头和旁边的面板
            var eye = t.eye();
            eye.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            eye.getAbilities().flying = true;
            eye.onUpdateAbilities();
            eye.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(ItemScript.itemOf(NS + "physics_adjuster")));
            Vec3 stand = t.at(-6, 4.6, -5);
            t.press(stand, t.at(-8, 4.6, 0.5), false, 1);
            sleep(14);
            t.shot("forces", stand, t.at(-6.5, 4, 0.5));
        }
        t.expect("all there", Bodies.near(t.level(), t.at(0, 4, 0), 20).size()).above(8);
    }
}
