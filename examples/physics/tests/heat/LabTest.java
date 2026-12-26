package heat;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 空气的几样、抗拉抗压，和实验方块。 */
public class LabTest extends ScriptTest {
    private static final Colliders.Pose CORNER = new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5));

    private static Map<BlockPos, BlockState> bar(int n, Block b) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = 0; x < n; x++) m.put(new BlockPos(x, 0, 0), b.defaultBlockState());
        return m;
    }

    /** 侧着转的球会往一边拐，关了规则就直着飞。 */
    @Test(sizeX = 48, sizeZ = 32, values = {0, 1})
    @Coroutine
    public void curves(TestSite t, double on) {
        own(PhysicsRule.AERO.force(this, on == 1));
        RigidBody b = Bodies.create(this, t.level(), Colliders.sphere(0.5)).at(t.at(-18, 12, 0)).mass(0.1).gravityScale(0).look(Blocks.SLIME_BLOCK.defaultBlockState()).velocity(new Vec3(24, 0, 0), new Vec3(0, 25, 0)).spawn();
        double z = b.position().z;
        sleep(20);
        double off = b.position().z - z;
        if (on == 1) t.expect("curved", off).below(-0.4);
        else t.expect("straight", Math.abs(off)).below(0.3);
    }

    /** 贴着地飞掉得慢。 */
    @Test(sizeX = 64, sizeZ = 32, values = {0, 1})
    @Coroutine
    public void draft(TestSite t, double on) {
        own(PhysicsRule.AERO.force(this, on == 1));
        RigidBody[] b = new RigidBody[2];
        for (int i = 0; i < 2; i++) b[i] = Bodies.create(this, t.level(), Colliders.box(2, 2, 2)).at(t.at(-20 - i * 5, 12, 0)).mass(1.5).gravityScale(0).velocity(new Vec3(30, 0, 0), Vec3.ZERO).spawn();
        sleep(25);
        double gap = b[0].position().x - b[1].position().x;
        if (on == 1) t.expect("follower catches up", gap).below(4.2);
        else t.expect("same gap", gap).near(5, 0.1);
    }

    /** 同一块翼板，贴着地飞升力更大。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void groundEffect(TestSite t) {
        own(PhysicsRule.AERO.force(this, true));
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = 0; x < 3; x++) for (int z = 0; z < 9; z++) m.put(new BlockPos(x, 0, z), Blocks.OAK_PLANKS.defaultBlockState());
        double[] up = new double[2];
        for (int i = 0; i < 2; i++) {
            RigidBody b = Bodies.create(this, t.level()).blocks(CORNER, m).at(t.at(-12, i == 0 ? 2.2 : 16, -4)).rotation(new org.joml.Quaterniond().rotateZ(0.1)).gravityScale(0).strength(0).velocity(new Vec3(20, 0, 0), Vec3.ZERO).spawn();
            sleep(8);
            up[i] = b.velocity().y;
            b.close();
        }
        t.note("low", up[0]);
        t.note("high", up[1]);
        t.expect("lifts", up[1]).above(0);
        t.expect("more near the ground", up[0] / up[1]).above(1.05);
    }

    /** 只吹到一头的风会把杆子吹转。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void gustOnOneEnd(TestSite t) {
        own(PhysicsRule.AERO.force(this, true));
        RigidBody b = Bodies.create(this, t.level()).blocks(CORNER, bar(9, Blocks.OAK_PLANKS)).at(t.at(-4, 8, 0)).gravityScale(0).strength(0).spawn();
        Physics.wind(this, t.level(), new AABB(t.at(2, 4, -8), t.at(9, 12, 8)), p -> new Vec3(0, 0, 25));
        sleep(20);
        t.expect("turned", Math.abs(b.spin().y)).above(0.05);
    }

    /** 石头伸出去断得早，压着没事；木头两样都行。 */
    @Test(sizeX = 40, sizeZ = 24, values = {0, 1})
    @Coroutine
    public void stoneHatesPulling(TestSite t, double on) {
        own(PhysicsRule.STRESS.force(this, true));
        own(PhysicsRule.TENSION.force(this, on == 1));
        List<Bodies.Split> news = new ArrayList<>();
        own(Bodies.SPLIT.on(news::add));
        RigidBody beam = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).blocks(new Colliders.Pose(new Vec3(0.5, -0.5, -0.5)), bar(20, Blocks.STONE)).at(t.at(-14, 10, 0)).mass(2000).spawn();
        Joints.fix(this, beam, null);
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int y = 0; y < 20; y++) m.put(new BlockPos(0, y, 0), Blocks.STONE.defaultBlockState());
        RigidBody tower = Bodies.create(this, t.level()).blocks(CORNER, m).at(t.at(12, 0.52, 0)).spawn();
        sleep(40);
        boolean beamBroke = news.stream().anyMatch(s -> s.from() == beam), towerBroke = news.stream().anyMatch(s -> s.from() == tower);
        t.expect("beam broke", beamBroke == (on == 1));
        t.expect("tower stands", !towerBroke);
    }

    private RigidBody slide(TestSite t, String id, double z) {
        Block b = ScriptBlock.blockOf(id);
        for (int x = -8; x <= 12; x++) for (int w = 0; w < 3; w++) t.level().setBlockAndUpdate(BlockPos.containing(t.at(x, 1, z + w - 1)), b.defaultBlockState());
        return Bodies.create(this, t.level()).blocks(CORNER, bar(1, b)).at(t.at(-7, 2.52, z)).velocity(new Vec3(8, 0, 0), Vec3.ZERO).spawn();
    }

    /** 超滑块滑得远，橡胶马上停。 */
    @Test(sizeX = 40, sizeZ = 24)
    @Coroutine
    public void slickAndRubber(TestSite t) {
        RigidBody a = slide(t, "lab:slick", -4), b = slide(t, "lab:rubber", 4);
        double x = a.position().x, y = b.position().x;
        sleep(30);
        t.expect("slick", a.position().x - x).above(8);
        t.expect("rubber", b.position().x - y).below(4);
    }

    /** 感温块跟着变色。 */
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void thermo(TestSite t) {
        own(PhysicsRule.HEAT.force(this, true));
        BlockPos p = BlockPos.containing(t.at(0, 3, 0));
        t.level().setBlockAndUpdate(p, ScriptBlock.blockOf("lab:thermo").defaultBlockState());
        sleep(12);
        int cold = ScriptBlock.stageOf(t.level().getBlockState(p));
        com.gaodynasty.gdynworld.api.physics.Heat.set(t.level(), p, 900);
        sleep(12);
        t.expect("cold is blue", cold).is(0);
        t.expect("hot", ScriptBlock.stageOf(t.level().getBlockState(p))).above(4);
    }

    /** 负载越重停得越快，断路几乎不拖，通电自己转。 */
    @Test(sizeX = 16, sizeZ = 16, values = {0, 1, 2, 3, 4})
    @Coroutine
    public void dynamo(TestSite t, double load) {
        var m = t.machine("lordera_creation:physics/machines/Dynamo", 0, 1, 0);
        m.data().putInt("load", (int) load);
        sleep(15);
        RigidBody wheel = null;
        for (RigidBody b : Bodies.near(t.level(), m.position(), 4)) if (b != m && b.tag().equals(m.tag())) wheel = b;
        t.expect("wheel on", wheel != null);
        if (load < 4) wheel.velocity(wheel.velocity(), new Vec3(0, 0, 12));
        sleep(2);
        double from = wheel.spin().z;
        sleep(40);
        double to = wheel.spin().z;
        t.note("from", from);
        t.note("to", to);
        if (load == 0) t.expect("free", to / from).above(0.85);
        else if (load == 4) t.expect("motor turns", Math.abs(to)).above(3);
        else t.expect("slowed", to / from).below(load == 1 ? 0.9 : load == 2 ? 0.7 : 0.2);
    }
}
