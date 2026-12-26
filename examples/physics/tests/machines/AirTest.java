package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import creation.physics.machines.Biplane;
import creation.physics.machines.HotAirBalloon;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import physics.parts.BurnerPart;
import physics.parts.FlapPart;

import java.util.HashMap;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 空气：阻力、升力、失速、稀薄、风，热气球和飞机。 */
public class AirTest extends ScriptTest {
    private static final Colliders.Pose CORNER = new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5));

    private RigidBody make(TestSite t, Vec3 at, Map<BlockPos, BlockState> m) {
        return Bodies.create(this, t.level()).blocks(CORNER, m).gravityScale(0).strength(0).at(at).spawn();
    }

    private static Map<BlockPos, BlockState> fill(int x, int y, int z, Block b) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int i = 0; i < x; i++) for (int j = 0; j < y; j++) for (int k = 0; k < z; k++) m.put(new BlockPos(i, j, k), b.defaultBlockState());
        return m;
    }

    /** 同样重、同样大，尖头的比平头的滑得远。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void nose(TestSite t) {
        var blunt = fill(5, 5, 5, Blocks.STONE);
        Map<BlockPos, BlockState> sharp = new HashMap<>(blunt);
        for (int k = 5; k < 8; k++) for (int j = k - 5; j < 10 - k; j++) for (int i = 0; i < 5; i++) sharp.put(new BlockPos(i, j, k), Blocks.STONE.defaultBlockState());
        RigidBody a = make(t, t.at(-12, 10, -15), blunt), b = make(t, t.at(8, 10, -15), sharp);
        sleep(10);
        a.velocity(new Vec3(0, 0, 25), Vec3.ZERO);
        b.velocity(new Vec3(0, 0, 25), Vec3.ZERO);
        sleep(2);
        double da = 0, db = 0, va = a.velocity().z, vb = b.velocity().z;
        sleep(10);
        da = (va - a.velocity().z) * a.mass();
        db = (vb - b.velocity().z) * b.mass();
        t.note("drag", da + " " + db);
        t.expect("slows down", da).above(5);
        t.expect("a pointed nose drags less", db / da).below(0.85);
    }

    /** 平板：小角度有升力，角度太大失速，升力反而小、阻力大。 */
    @Test(sizeX = 32, sizeZ = 48, values = {8, 45})
    @Coroutine
    public void plate(TestSite t, double degrees) {
        RigidBody b = Bodies.create(this, t.level()).blocks(CORNER, fill(9, 1, 3, Blocks.STONE)).gravityScale(0).strength(0).at(t.at(-4, 12, -15))
                .rotation(new org.joml.Quaterniond().rotateX(-Math.toRadians(degrees))).spawn();
        sleep(10);
        b.velocity(new Vec3(0, 0, 20), Vec3.ZERO);
        sleep(1);
        Vec3 v = b.velocity();
        sleep(2);
        Vec3 d = b.velocity().subtract(v).scale(b.mass() / 0.1);
        t.note("lift " + degrees, d.y + " drag " + -d.z);
        t.expect("lifts", d.y).above(20);
        if (degrees < 10) t.expect("good lift to drag", d.y / -d.z).above(4.5);
        else t.expect("stalled: as much drag as lift", d.y / -d.z).below(1.3);
    }

    /** 风吹得动，风过去就不吹了。 */
    @Test(sizeX = 32, sizeZ = 32)
    @Coroutine
    public void wind(TestSite t) {
        RigidBody b = make(t, t.at(0, 6, 0), fill(3, 3, 3, Blocks.WHITE_WOOL));
        var h = Physics.wind(this, t.level(), new AABB(t.at(-15, 0, -15), t.at(15, 20, 15)), p -> new Vec3(8, 0, 0));
        sleep(60);
        t.expect("carried along", b.velocity().x).between(2, 8.2);
        h.close();
        t.expect("no wind left", Physics.wind(t.level(), t.at(0, 6, 0)).length()).is(0);
        t.expect("thinner higher up", Physics.airDensity(t.level(), 300) / Physics.airDensity(t.level(), 100)).between(0.3, 0.7);
    }

    /** 点火就升，灭了凉下来就降。 */
    @Test(sizeX = 32, sizeZ = 32)
    @Coroutine
    public void balloon(TestSite t) {
        RigidBody b = t.machine("lordera_creation:physics/machines/HotAirBalloon", 0, 0.6, 0);
        var burner = t.part(b, HotAirBalloon.class).burner;
        for (int i = 0; i < 100 && burner.room() == null; i++) sleep(1);   // 后台找房间，忙的时候要久一点
        t.expect("finds the envelope", burner.room() != null);
        t.note("capacity", burner.room().capacity() + " mass " + b.mass());
        double y = b.position().y;
        burner.power(1);
        sleep(240);
        double top = b.position().y;
        t.note("rose", top - y);
        t.expect("rises", top - y).above(4);
        t.expect("stays level", b.pose().rotate(new Vec3(0, 1, 0)).y).above(0.95);
        t.shot("balloon", b.position().add(16, 6, -16), b.position().add(0, 7, 0));
        burner.power(0);
        sleep(700);
        t.note("after", b.position().y - y + " gas " + burner.room().amount());
        t.expect("comes down", b.position().y).below(top - 1);
    }

    /** 机身、舵面、桨一起给速度，桨先转起来。 */
    private static void launch(Biplane plane, RigidBody b, double v) {
        Vec3 go = new Vec3(0, 0, v);
        b.velocity(go, Vec3.ZERO);
        for (FlapPart f : new FlapPart[]{plane.left, plane.right, plane.tail, plane.rudder}) if (f.on()) f.leaf().velocity(go, Vec3.ZERO);
        if (plane.prop.on()) plane.prop.rotor().velocity(go, new Vec3(0, 0, 40));
    }

    /** 加满油门、抬头，飞得起来；压杆转得了弯。 */
    @Test(sizeX = 96, sizeZ = 96, values = {0, 1})
    @Coroutine
    public void plane(TestSite t, double left) {
        RigidBody b = t.machine("lordera_creation:physics/machines/Biplane", 0, 20, -40);
        var plane = t.part(b, Biplane.class);
        plane.auto = true;
        t.note("mass", b.mass() + " centre " + b.pose().local(b.center()));
        launch(plane, b, 28);
        double y = b.position().y;
        var trail = new StringBuilder();
        for (int i = 0; i < 66; i++) {
            plane.control(b, new Seats.Input(1, left, false), 0.15);
            sleep(1);
            Vec3 n = b.pose().rotate(new Vec3(0, 0, 1)), w = b.pose().rotate(new Vec3(1, 0, 0));
            if (t.eye() != null && left == 0 && i >= 30 && i <= 40) {   // 拿着调节器的玩家在旁边跟着，能看见每片翅膀的力
                var eye = t.eye();
                if (i == 30) {
                    eye.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                    eye.getAbilities().flying = true;
                    eye.onUpdateAbilities();
                    eye.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, com.gaodynasty.gdynworld.api.script.ScriptItem.stackOf("lordera_creation:physics_adjuster", 1));
                }
                Vec3 at = b.position().add(9, 3, 12);
                eye.teleportTo(t.level(), at.x, at.y, at.z, 140, 10);
            }
            if (i == 40) t.shot("plane " + left, b.position().add(7, 4, 10), b.position());
            if (i % 8 == 7) trail.append(String.format(" T%.0f w%.0f a%.2f", plane.prop.thrust(), plane.prop.rotor().spin().length(), plane.tail.angle())).append(String.format(" y%.1f v%.1f/%.1f p%.2f r%.2f h%.0f", b.position().y - y, b.velocity().horizontalDistance(), b.velocity().y, n.y, w.y, Math.toDegrees(Math.atan2(n.x, n.z))));
        }
        t.note("trail", trail.toString());
        if (left > 0) {
            t.expect("turns left", Math.toDegrees(Math.atan2(b.velocity().x, b.velocity().z))).above(15);
            return;
        }
        b.lifts();
        sleep(1);
        t.expect("wings are not stalled", b.lifts().stream().filter(RigidBody.Lift::stalled).count()).below(3);
        t.expect("lift on every strip", b.lifts().stream().filter(l -> l.force().y > 5).count()).above(4);
        t.expect("climbs", b.velocity().y).above(0.5);
        t.expect("wings level", Math.abs(b.pose().rotate(new Vec3(1, 0, 0)).y)).below(0.2);
    }

    /** 抬头太狠：翅膀失速，掉下去。 */
    @Test(sizeX = 32, sizeZ = 48)
    @Coroutine
    public void stall(TestSite t) {
        RigidBody b = t.machine("lordera_creation:physics/machines/Biplane", 0, 20, 0);
        var plane = t.part(b, Biplane.class);
        plane.auto = true;
        for (int i = 0; i < 60 && b.lifts().size() < 10; i++) {   // 迎风面在后台算，头几刻还没有
            for (RigidBody x : Bodies.near(b.level(), b.position(), 14)) x.velocity(new Vec3(0, -12, 8), Vec3.ZERO);
            sleep(1);
        }
        long red = b.lifts().stream().filter(RigidBody.Lift::stalled).count();
        t.note("strips", b.velocity() + " " + b.lifts().stream().map(l -> String.format("%.0f%s", l.force().length(), l.stalled() ? "!" : "")).toList());
        t.expect("stalled", red).above(4);
        if (t.eye() != null) {
            var eye = t.eye();
            eye.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            eye.getAbilities().flying = true;
            eye.onUpdateAbilities();
            eye.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, com.gaodynasty.gdynworld.api.script.ScriptItem.stackOf("lordera_creation:physics_adjuster", 1));
            Vec3 at = b.position().add(9, 1, 12);
            eye.teleportTo(t.level(), at.x, at.y, at.z, 140, 10);
            sleep(6);
            t.shot("stall", b.position().add(7, 4, 10), b.position());
        }
    }

    /** 从地上滑跑、拉起来离地。 */
    @Test(sizeX = 48, sizeZ = 240)
    @Coroutine
    public void takeoff(TestSite t) {
        RigidBody b = t.machine("lordera_creation:physics/machines/Biplane", 0, 3.6, -105);
        var plane = t.part(b, Biplane.class);
        plane.auto = true;
        sleep(40);
        t.note("rest", plane.prop.on() + " " + b.velocity() + " " + t.local(b.position()) + " " + b.pose().rotate(new Vec3(0, 0, 1)));
        t.expect("stands on its gear", plane.prop.on() && b.velocity().length() < 0.3);
        t.expect("in one piece", b.mass()).above(20);
        double run = 0;
        for (int i = 0; i < 230 && t.local(b.position()).z < 100; i++) {
            plane.control(b, new Seats.Input(1, 0, false), b.velocity().z > 20 ? 0.25 : 0);
            sleep(1);
            if (t.local(b.position()).y < 4) run = t.local(b.position()).z + 105;
            if (i % 16 == 15) t.note("roll " + i, t.local(b.position()).y + " v " + b.velocity().z + " nose " + b.pose().rotate(new Vec3(0, 0, 1)).y + " T " + plane.prop.thrust() + " wheel " + plane.wheelLeft.wheel().speed() + " load " + plane.wheelLeft.wheel().load());
            if (i == 60) t.shot("run", b.position().add(10, 4, 10), b.position());
        }
        t.note("run", run + " up " + t.local(b.position()).y + " speed " + b.velocity().z + " thrust " + plane.prop.thrust());
        t.expect("airborne", t.local(b.position()).y).above(6);
        t.expect("nothing fell off", plane.prop.on() && plane.left.on() && plane.right.on() && plane.tail.on());
    }

    /** 像玩家那样开：坐上去就一直按 W、看着斜上方。0 平的草地，1 坑坑洼洼的（土径、半格、一格的坎），2 平的但是拟真全开，3 眼睛看平，4 眼睛往下看一点。 */
    @Test(sizeX = 48, sizeZ = 240, values = {0, 1, 2, 3, 4}, timeout = 1200)
    @Coroutine
    public void pilot(TestSite t, double kind) {
        double rough = kind == 1 ? 1 : 0;
        for (var r : com.gaodynasty.gdynworld.api.physics.PhysicsRule.values()) if (r != com.gaodynasty.gdynworld.api.physics.PhysicsRule.TERRAIN) own(r.force(this, kind == 2));
        var random = new java.util.Random(3);
        for (int z = -112; z <= 115; z++) for (int x = -12; x <= 12; x++) {
            BlockPos p = BlockPos.containing(t.at(x, 0, z)).below();
            boolean bump = rough > 0 && z > -95 && Math.floorMod(z, 9) == 0;
            t.level().setBlock(p, (rough > 0 && random.nextInt(4) == 0 ? Blocks.DIRT_PATH : Blocks.GRASS_BLOCK).defaultBlockState(), 2);
            if (bump && Math.floorMod(x + z, 5) < 3) t.level().setBlock(p.above(), (Math.floorMod(z, 2) == 0 ? Blocks.OAK_SLAB : Blocks.GRASS_BLOCK).defaultBlockState(), 2);
        }
        RigidBody b = t.machine("lordera_creation:physics/machines/Biplane", 0, 3.6, -105);
        var plane = t.part(b, Biplane.class);
        var p = t.player(1.3, 0, -102.6);
        sleep(40);
        p.releaseAll();
        p.teleport(t.at(1.3, 0, -102.6));
        sleep(2);
        t.note("rest", t.local(b.position()) + " player " + t.local(p.raw().position()) + " mass " + b.mass() + " centre " + b.pose().local(b.center()));
        p.click(b, "seat");
        t.expect("seated", com.gaodynasty.gdynworld.api.physics.Seats.of(p.raw()) == b);
        p.press(TestPlayer.Key.FORWARD);
        double off = -1, mass = b.mass();
        String lost = "";
        for (int i = 0; i < 260 && t.local(b.position()).z < 105; i++) {
            Vec3 n = b.pose().rotate(new Vec3(0, 0, 1));
            p.look(p.raw().getEyePosition().add(0, kind == 4 ? -1.5 : kind == 3 ? 0 : 3, 10));   // 抬头 17 度
            sleep(1);
            double y = t.local(b.position()).y, z = t.local(b.position()).z + 105;
            if (off < 0 && y > 5) off = z;
            String now = (plane.prop.on() ? "" : " prop") + (plane.left.on() && plane.right.on() ? "" : " aileron") + (plane.tail.on() ? "" : " elevator") + (plane.rudder.on() ? "" : " rudder")
                    + (plane.wheelLeft.wheel() != null && plane.wheelRight.wheel() != null ? "" : " wheel") + (b.mass() < mass - 0.3 ? " blocks" : "");
            if (!now.equals(lost)) t.note("lost at " + i, now + " y " + y + " z " + z + " v " + b.velocity());
            lost = now;
            if (i % 20 == 19) t.note("tick " + i, String.format("y %.1f z %.0f v %.1f/%.1f nose %.2f T %.0f", y, z, b.velocity().horizontalDistance(), b.velocity().y, n.y, plane.prop.thrust()));
            if (i == 40 || i == 110) t.shot("at " + i, b.position().add(10, 5, 12), b.position());
        }
        t.note("off the ground after", off);
        t.expect("takes off", off).between(0, 90);
        t.expect("nothing fell off", lost.isEmpty());
        t.expect("up in the air", t.local(b.position()).y).above(8);
    }

    /** 收油门、看着斜下方，自己就落下来，不散架，能刹停。 */
    @Test(sizeX = 48, sizeZ = 240, timeout = 700)
    @Coroutine
    public void lands(TestSite t) {
        RigidBody b = t.machine("lordera_creation:physics/machines/Biplane", 0, 14, -105);
        var plane = t.part(b, Biplane.class);
        plane.auto = true;
        launch(plane, b, 20);
        double mass = b.mass(), down = 0;
        for (int i = 0; i < 420 && (i < 60 || b.velocity().length() > 0.3); i++) {
            double y = t.local(b.position()).y;
            plane.control(b, new Seats.Input(i < 10 ? 0.5F : -1, 0, false), y > 5 ? -0.14 : 0.03);
            if (y > 3.4) down = b.velocity().y;
            sleep(1);
            if (i % 25 == 24) t.note("tick " + i, String.format("y %.1f z %.0f v %.1f/%.1f nose %.2f", y, t.local(b.position()).z + 105, b.velocity().horizontalDistance(), b.velocity().y, b.pose().rotate(new Vec3(0, 0, 1)).y));
        }
        t.note("touched down at", down);
        t.expect("stopped", b.velocity().length()).below(0.5);
        t.expect("on its wheels", b.pose().rotate(new Vec3(0, 1, 0)).y).above(0.8);
        t.expect("in one piece", plane.prop.on() && plane.left.on() && plane.right.on() && plane.tail.on() && plane.rudder.on() && b.mass() > mass - 0.3);
    }

    /** 副翼撞掉一边，就往一边翻，压杆也扳不回来；螺旋桨停了就没有推力。 */
    @Test(sizeX = 96, sizeZ = 96)
    @Coroutine
    public void loses(TestSite t) {
        RigidBody b = t.machine("lordera_creation:physics/machines/Biplane", 0, 40, -40);
        var plane = t.part(b, Biplane.class);
        plane.auto = true;
        sleep(1);
        launch(plane, b, 28);
        for (int i = 0; i < 10; i++) {
            plane.control(b, new Seats.Input(1, 0, false), 0.1);
            sleep(1);
        }
        plane.tail.deflect(-0.3);
        sleep(6);
        t.expect("the elevator is a real plate", plane.tail.angle()).near(-0.3, 0.05);
        plane.tail.drop();
        plane.left.leaf().knock(plane.left.leaf().center(), new Vec3(0, -30, 0));
        sleep(3);
        t.expect("knocked off", !plane.left.on());
        t.expect("no wings left there", b.wings().size()).is(2);
        for (int i = 0; i < 20; i++) {
            plane.control(b, new Seats.Input(1, 0, false), -0.4);
            sleep(1);
        }
        t.expect("does not answer the stick", b.pose().rotate(new Vec3(0, 0, 1)).y).above(-0.15);
    }

    /** 四千多格的船全速飞、十架飞机一起飞，各要多少毫秒。 */
    @Test(sizeX = 96, sizeZ = 96, values = {0, 1})
    @Coroutine
    public void cost(TestSite t, double which) {
        java.util.List<RigidBody> all = new java.util.ArrayList<>();
        if (which == 0) {
            Map<BlockPos, BlockState> m = new HashMap<>();
            for (int x = 0; x < 15; x++) for (int y = 0; y < 12; y++) for (int z = 0; z < 40; z++)
                if (x == 0 || y == 0 || z == 0 || x == 14 || z == 39 || y == 11 || y == 6 || z % 10 == 0) m.put(new BlockPos(x, y, z), Blocks.STONE.defaultBlockState());
            t.note("blocks", m.size());
            all.add(make(t, t.at(-8, 20, -45), m));
            all.getFirst().strength(1);
        } else for (int i = 0; i < 10; i++) all.add(t.machine("lordera_creation:physics/machines/Biplane", (i % 2) * 24 - 12, 14 + i * 5, -40));
        sleep(20);
        for (int k = 0; k < 3; k++) {
            for (RigidBody b : all) {
                if (which == 0) b.velocity(new Vec3(0, 0, 20), Vec3.ZERO);
                else {
                    var plane = t.part(b, Biplane.class);
                    plane.auto = true;
                    launch(plane, b, 20);
                }
            }
            sleep(20);
            if (which == 1 && k == 2) all.stream().skip(1).forEach(RigidBody::close);
            if (which == 1 && k == 2) sleep(20);
            t.note("stats " + k, com.gaodynasty.gdynworld.internal.physics.backend.Backends.of(t.level()).stats(t.level()));
        }
    }
}
