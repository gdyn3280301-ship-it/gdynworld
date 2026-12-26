package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestPlayer.Key;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 转盘、齿轮、升降台、秋千、投石机，和不同方块的摩擦。 */
public class MachinesTest extends ScriptTest {
    static final String FOLDER = "lordera_creation:physics/machines/";

    /** 机器旁边属于它的另一个刚体。 */
    static RigidBody other(RigidBody base) {
        for (RigidBody b : Bodies.near(base.level(), base.position(), 2)) if (b != base) return b;
        throw new IllegalStateException("Missing part of " + base.tag());
    }

    @Test
    @Coroutine
    public void turntable(TestSite t) {
        RigidBody base = t.machine(FOLDER + "Turntable", 0, 0, 0);
        TestPlayer p = t.player(3.2, 0, 0);
        sleep(20);
        RigidBody disc = other(base);
        t.track("spin", () -> Math.toDegrees(disc.spin().y));
        p.click(base);
        p.teleport(t.at(8, 0, 0));   // 服务端推不动玩家，站在边上会把盘子挡住
        sleep(60);
        t.expect("degrees per second", Math.toDegrees(disc.spin().y)).near(45, 3);
        t.expect("base stays put", t.local(base.position()).y).near(0, 0.02);
        t.shot("turntable", base.position(), 5);
        base.close();
        t.expect("the disc goes with it", !disc.active());
    }

    @Test
    @Coroutine
    public void gears(TestSite t) {
        RigidBody base = t.machine(FOLDER + "GearTrain", 0, 0, 0);
        TestPlayer p = t.player(0, 0, 3);
        sleep(20);
        p.click(base);
        sleep(60);
        RigidBody small = null, big = null;
        for (RigidBody b : Bodies.near(t.level(), base.position().add(0, 1.75, 0), 3)) {
            if (b == base) continue;
            if (b.mass() == 1) small = b;
            else if (b.mass() == 4) big = b;
        }
        t.expect("small gear", Math.toDegrees(small.spin().z)).near(180, 8);
        t.expect("ratio", big.spin().z / small.spin().z).near(-1 / 3.0, 0.02);
        t.shot("gears", base.position().add(0, 1.5, 0), 6);
        t.overlay(true);
        t.shot("gears-lines", base.position().add(0, 1.5, 0), 6);
    }

    @Test
    @Coroutine
    public void lift(TestSite t) {
        RigidBody lift = t.machine(FOLDER + "LiftPlatform", 0, 0, 0);
        TestPlayer p = t.player(3, 0, 0);
        sleep(40);
        RigidBody load = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(lift.position().add(0, 1.1, 0)).look(Blocks.BARREL.defaultBlockState()).spawn();
        t.track("load", load);
        p.click(lift);
        t.film("lift", 12, 9, t.at(8, 5, 8), t.at(0, 3, 0));
        sleep(120);
        t.expect("lifted", t.local(load.position()).y).near(6.02, 0.25);
    }

    @Test
    @Coroutine
    public void swing(TestSite t) {
        RigidBody seat = t.machine(FOLDER + "RopeSwing", 0, 1, 0);
        TestPlayer p = t.player(0, 0, 3);
        sleep(40);
        t.expect("hangs", t.local(seat.position()).y).near(1, 0.05);
        p.click(seat);
        p.press(Key.FORWARD);
        sleep(60);
        t.expect("swings", Math.abs(t.local(seat.position()).z)).above(0.1);
    }

    @Test(sizeZ = 128)
    @Coroutine
    public void catapult(TestSite t) {
        RigidBody base = t.machine(FOLDER + "Catapult", 0, 0, 0);
        TestPlayer p = t.player(2, 0, 0);
        sleep(40);
        p.click(base);
        sleep(1);
        RigidBody thrown = Bodies.kept(t.level(), FOLDER + "stone").get(0);
        t.track("stone", thrown);
        sleep(119);
        java.util.List<RigidBody> stones = Bodies.kept(t.level(), FOLDER + "stone");
        t.expect("a stone", !stones.isEmpty());
        double far = stones.get(0).position().distanceTo(base.position());
        t.note("distance", far);
        t.expect("thrown", far).above(8);
    }

    /** 8 格/秒滑出去多远：石头 0.6、冰 0.03，和刚体自己的 0.6 取几何平均。 */
    @Test(sizeX = 16, sizeZ = 64)
    @Coroutine
    public void friction(TestSite t) {
        Block[] kinds = {Blocks.STONE, Blocks.ICE, Blocks.OAK_PLANKS, Blocks.SLIME_BLOCK};
        for (int i = 0; i < 4; i++) t.fill(-8 + i * 4, -1, -32, -5 + i * 4, -1, 31, kinds[i].defaultBlockState());
        Bodies.surface(this, Blocks.OAK_PLANKS, 0.2, 0);
        RigidBody[] all = new RigidBody[4];
        for (int i = 0; i < 4; i++)
            all[i] = Bodies.create(this, t.level(), Colliders.box(1, 0.5, 1)).at(t.at(-6 + i * 4, i == 3 ? 3.26 : 0.26, -26)).spawn();
        sleep(10);
        for (int i = 0; i < 3; i++) all[i].velocity(new Vec3(0, 0, 8), Vec3.ZERO);
        double[] top = {0};
        t.track("bounce", () -> top[0] = Math.max(top[0], all[3].velocity().y > 0 ? t.local(all[3].position()).y - 0.25 : 0));
        sleep(80);
        double stone = t.local(all[0].position()).z + 26;
        t.expect("stone", stone).near(2.72, 0.5);
        t.expect("ice", t.local(all[1].position()).z + 26).above(9);
        t.expect("planks set to 0.2", t.local(all[2].position()).z + 26).above(stone * 1.4);
        t.expect("slime bounces", top[0]).above(0.4);
    }
}
