package field;

import com.gaodynasty.gdynworld.api.physics.*;
import com.gaodynasty.gdynworld.api.script.*;
import com.gaodynasty.gdynworld.api.test.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.HashMap;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 磁力和引力源。 */
public class FieldTest extends ScriptTest {
    private static final Colliders.Pose CORNER = new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5));

    private static Map<BlockPos, BlockState> box(int x, int y, int z, Block b) {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int i = 0; i < x; i++) for (int j = 0; j < y; j++) for (int k = 0; k < z; k++) m.put(new BlockPos(i, j, k), b.defaultBlockState());
        return m;
    }

    private RigidBody one(TestSite t, Block b, double x, double y, double z) {
        return Bodies.create(this, t.level()).blocks(CORNER, box(1, 1, 1, b)).at(t.at(x, y, z)).spawn();
    }

    // ---- 磁力 ----

    /** 通电的磁铁把铁吊起来，木头不动；断电掉下来。关了规则什么都没有。 */
    @Test(values = {0, 1})
    @Coroutine
    public void lifts(TestSite t, double on) {
        own(PhysicsRule.MAGNETS.force(this, on == 1));
        t.floor(Blocks.STONE.defaultBlockState());
        for (int i = 0; i < 2; i++) t.set(i * 8 - 4, 2, 0, ScriptBlock.withStage(ScriptBlock.blockOf("lab:electromagnet").defaultBlockState(), 1));
        for (int i = 0; i < 2; i++) t.set(i * 8 - 4, 3, 0, Blocks.REDSTONE_BLOCK.defaultBlockState());
        Vec3 up = Vec3.atCenterOf(t.block(-4, 2, 0));
        Vec3 from = up.subtract(0, 1.99, 0);
        RigidBody iron = Bodies.create(this, t.level()).blocks(CORNER, box(1, 1, 1, Blocks.IRON_BLOCK)).at(from).spawn();
        RigidBody wood = Bodies.create(this, t.level()).blocks(CORNER, box(1, 1, 1, Blocks.OAK_PLANKS)).at(from.add(8, 0, 0)).spawn();
        sleep(60);
        if (on == 0) {
            t.expect("stays down", up.y - iron.position().y).above(1.9);
            return;
        }
        t.expect("hangs", up.y - iron.position().y).near(1, 0.1);
        t.expect("still", iron.velocity().length()).below(0.05);
        t.expect("wood stays", up.y - wood.position().y).above(1.9);
        t.set(-4, 3, 0, Blocks.AIR.defaultBlockState());
        sleep(30);
        t.expect("dropped", up.y - iron.position().y).above(1.9);
    }

    /** 能吊多重。 */
    @Test(values = {6, 24, 60})
    @Coroutine
    public void capacity(TestSite t, double blocks) {
        own(PhysicsRule.MAGNETS.force(this, true));
        Vec3 at = t.at(0, 12, 0);
        Magnets.add(this, t.level(), at, new Vec3(0, -30, 0), 12);
        t.level().setBlockAndUpdate(BlockPos.containing(at), Blocks.STONE.defaultBlockState());
        at = Vec3.atCenterOf(BlockPos.containing(at));
        RigidBody b = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(at.subtract(0, 1.02, 0)).mass(blocks * 1.83).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        sleep(40);
        double down = at.y - b.position().y;
        if (blocks < 20) t.expect("holds", down).below(1.1);
        else if (blocks > 40) t.expect("too heavy", down).above(2);
        else t.note("24 blocks", down);
    }

    /** 同极推开，异极吸过来，两边动量一样多。 */
    @Test(values = {1, -1})
    @Coroutine
    public void poles(TestSite t, double same) {
        own(PhysicsRule.MAGNETS.force(this, true));
        RigidBody[] b = new RigidBody[2];
        for (int i = 0; i < 2; i++) {
            b[i] = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(i * 2.5 - 1.25, 8, 0)).mass(1 + i).gravityScale(0).spawn();
            Magnets.add(this, b[i], Vec3.ZERO, new Vec3(i == 0 ? 12 : -12 * same, 0, 0), 8);
        }
        sleep(6);
        double gap = b[1].position().distanceTo(b[0].position());
        if (same == 1) t.expect("apart", gap).above(2.6);
        else t.expect("together", gap).below(2.4);
        Vec3 p = b[0].velocity().scale(b[0].mass()).add(b[1].velocity().scale(b[1].mass()));
        t.expect("momentum", p.length()).below(0.05 + 0.02 * b[0].velocity().length());
    }

    /** 歪着放的会自己转过来，对上异极。 */
    @Test
    @Coroutine
    public void turns(TestSite t) {
        own(PhysicsRule.MAGNETS.force(this, true));
        Magnets.add(this, t.level(), t.at(0, 8, 0), new Vec3(12, 0, 0), 8);
        RigidBody b = Bodies.create(this, t.level(), Colliders.sphere(0.5)).at(t.at(3, 8, 0)).mass(1).gravityScale(0).rotation(new Quaterniond().rotateY(2)).spawn();
        Joints.ball(this, b, null, b.position());
        Magnets.add(this, b, Vec3.ZERO, new Vec3(12, 0, 0), 8);
        double best = -1, fastest = 0;
        for (int i = 0; i < 100; i++) {
            sleep(1);
            best = Math.max(best, b.pose().rotate(new Vec3(1, 0, 0)).x);
            fastest = Math.max(fastest, b.spin().length());
        }
        t.expect("lined up", best).above(0.95);
        t.expect("no runaway", fastest).below(20);
    }

    /** 船上的磁铁吸墙上的铁，船自己过去贴住，然后睡着。 */
    @Test
    @Coroutine
    public void clings(TestSite t) {
        own(PhysicsRule.MAGNETS.force(this, true));
        t.fill(6, 2, -2, 6, 8, 2, Blocks.IRON_BLOCK.defaultBlockState());
        Map<BlockPos, BlockState> m = box(3, 1, 1, Blocks.OAK_PLANKS);
        m.put(new BlockPos(2, 0, 0), ScriptBlock.withStage(ScriptBlock.blockOf("lab:magnet").defaultBlockState(), 5));
        Vec3 wall = Vec3.atCenterOf(t.block(6, 5, 0));
        RigidBody b = Bodies.create(this, t.level()).blocks(CORNER, m).at(wall.subtract(3.02, 0, 0)).spawn();
        sleep(60);
        double y = b.position().y;
        sleep(60);
        t.expect("not sliding", y - b.position().y).below(0.05);
        t.expect("on the wall", wall.x - b.position().x).below(3.1);
        t.note("sank", wall.y - b.position().y);
        t.expect("held up", wall.y - b.position().y).below(3.5);
        t.expect("still", b.velocity().length()).below(0.05);
        t.note("asleep", b.asleep());
    }

    /** 起重机：绳子吊着电磁铁，吸着一堆铁提起来、甩着走不掉。 */
    @Test(sizeX = 40, sizeZ = 16)
    @Coroutine
    public void crane(TestSite t) {
        own(PhysicsRule.MAGNETS.force(this, true));
        t.floor(Blocks.STONE.defaultBlockState());
        RigidBody arm = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(-10, 12, 0)).mass(1000).gravityScale(0).spawn();
        RigidBody head = Bodies.create(this, t.level(), Colliders.box(1, 0.5, 1)).at(t.at(-10, 3.4, 0)).mass(3).spawn();
        Joints.rope(this, arm, arm.position(), head, head.position());
        var magnet = Magnets.add(this, head, Vec3.ZERO, new Vec3(0, -30, 0), 12);
        RigidBody load = Bodies.create(this, t.level()).blocks(CORNER, box(2, 1, 2, Blocks.IRON_BLOCK)).at(t.at(-10.5, 1.55, -0.5)).spawn();
        sleep(20);
        for (int i = 0; i < 60; i++) {
            arm.velocity(new Vec3(4, i < 30 ? 3 : 0, 0), Vec3.ZERO);
            sleep(1);
        }
        t.note("arm", arm.position().subtract(t.at(0, 0, 0)));
        t.expect("carried", head.position().distanceTo(load.center())).below(1.4);
        t.expect("up", load.position().y - t.at(0, 0, 0).y).above(4);
        magnet.moment(Vec3.ZERO);
        sleep(40);
        t.expect("let go", head.position().distanceTo(load.center())).above(2.5);
    }

    /** 烧热的铁不吸了，磁铁自己烧过头也废了。 */
    @Test
    @Coroutine
    public void curie(TestSite t) {
        own(PhysicsRule.MAGNETS.force(this, true));
        own(PhysicsRule.HEAT.force(this, true));
        BlockPos at = t.block(0, 6, 0);
        t.level().setBlockAndUpdate(at, ScriptBlock.withStage(ScriptBlock.blockOf("lab:magnet").defaultBlockState(), 1));
        sleep(12);
        RigidBody iron = Bodies.create(this, t.level()).blocks(CORNER, box(1, 1, 1, Blocks.IRON_BLOCK)).at(Vec3.atCenterOf(at).subtract(0, 1.02, 0)).spawn();
        sleep(30);
        t.expect("holds", at.getY() + 0.5 - iron.position().y).below(1.1);
        Heat.set(t.level(), at, 1000);
        sleep(30);
        t.expect("lost it", ScriptBlock.stageOf(t.level().getBlockState(at))).is(6);
        t.expect("fell", at.getY() + 0.5 - iron.position().y).above(2);
    }

    /** 铁做的掉落物飞过来，苹果不动。 */
    @Test
    @Coroutine
    public void items(TestSite t) {
        own(PhysicsRule.MAGNETS.force(this, true));
        t.floor(Blocks.STONE.defaultBlockState());
        Vec3 m = t.at(0, 1.5, 0);
        Magnets.add(this, t.level(), m, new Vec3(30, 0, 0), 12);
        ItemEntity[] e = new ItemEntity[2];
        for (int i = 0; i < 2; i++) {
            e[i] = new ItemEntity(t.level(), m.x + (i == 0 ? 2.5 : -2.5), m.y, m.z, new ItemStack(i == 0 ? Items.IRON_INGOT : Items.APPLE), 0, 0, 0);
            t.level().addFreshEntity(e[i]);
        }
        sleep(40);
        t.expect("iron comes", e[0].position().distanceTo(m)).below(1);
        t.expect("apple stays", e[1].position().distanceTo(m)).above(2);
    }

    // ---- 引力 ----

    /** 往里拉、往外推，关了规则没有；拉的东西的倍数都一样。 */
    @Test(values = {0, 1, -1})
    @Coroutine
    public void well(TestSite t, double way) {
        own(PhysicsRule.GRAVITY.force(this, way != 0));
        Vec3 c = t.at(0, 10, 0);
        if (way != 0) Gravity.add(this, t.level(), c, new Gravity.Well(way, 3, 20));
        else Gravity.add(this, t.level(), c, new Gravity.Well(1, 3, 20));
        RigidBody b = Bodies.create(this, t.level(), Colliders.sphere(0.5)).at(c.add(5, 0, 0)).mass(1).spawn();
        ItemEntity e = new ItemEntity(t.level(), c.x - 5, c.y, c.z, new ItemStack(Items.APPLE), 0, 0, 0);
        t.level().addFreshEntity(e);
        var npc = t.npc(0, 10, 5);
        double x = b.position().x, ex = e.getX(), z = npc.getZ();
        sleep(10);
        double[] in = {x - b.position().x, e.getX() - ex, z - npc.getZ()};
        t.note("body, item, npc", java.util.Arrays.toString(in));
        for (double d : in) if (way == 0) t.expect("nothing", Math.abs(d)).below(0.05);
            else t.expect(way > 0 ? "in" : "out", d * way).above(0.1);
    }

    /** 行星轨道：在失重区里绕着转，不掉下去也不飞走。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void orbit(TestSite t) {
        own(PhysicsRule.GRAVITY.force(this, true));
        Vec3 c = t.at(0, 14, 0);
        Gravity.add(this, t.level(), c, new Gravity.Zone(new AABB(-20, -10, -20, 20, 10, 20), Vec3.ZERO));
        Gravity.add(this, t.level(), c, new Gravity.Well(1, 4, 60));
        double r = 8, v = Math.sqrt(19.62 * 16 / r);
        RigidBody b = Bodies.create(this, t.level(), Colliders.sphere(0.4)).at(c.add(r, 0, 0)).mass(1).velocity(new Vec3(0, 0, v), Vec3.ZERO).spawn();
        b.drag(0);
        double low = 99, high = 0;
        for (int i = 0; i < 200; i++) {
            sleep(1);
            double d = b.position().distanceTo(c);
            low = Math.min(low, d);
            high = Math.max(high, d);
        }
        t.expect("lowest", low).above(5.5);
        t.expect("highest", high).below(10.5);
    }

    /** 失重舱里浮着，出来就还原。 */
    @Test
    @Coroutine
    public void weightless(TestSite t) {
        own(PhysicsRule.GRAVITY.force(this, true));
        t.floor(Blocks.STONE.defaultBlockState());
        var zone = Gravity.add(this, t.level(), t.at(0, 6, 0), new Gravity.Zone(new AABB(-6, -4, -6, 6, 4, 6), Vec3.ZERO));
        RigidBody b = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(3, 7, 0)).mass(1).spawn();
        var npc = t.npc(0, 7, 0);
        npc.setDeltaMovement(Vec3.ZERO);
        sleep(30);
        t.expect("body floats", b.position().y - t.at(0, 0, 0).y).near(7, 0.3);
        t.expect("npc floats", npc.getY() - t.at(0, 0, 0).y).near(7, 0.5);
        t.expect("reads zero", Gravity.at(t.level(), t.at(0, 6, 0)).length()).below(1e-9);
        zone.close();
        sleep(40);
        t.expect("body fell", b.position().y - t.at(0, 0, 0).y).below(2);
        t.expect("npc fell", npc.getY() - t.at(0, 0, 0).y).below(2);
        t.expect("restored", npc.getAttributeValue(Attributes.GRAVITY)).near(0.08, 1e-9);
    }

    /** 船侧着飞，重力板让舱里的东西照样往甲板落。 */
    @Test(sizeX = 32, sizeZ = 32, values = {0, 1})
    @Coroutine
    public void deck(TestSite t, double on) {
        own(PhysicsRule.GRAVITY.force(this, on == 1));
        Map<BlockPos, BlockState> m = box(9, 1, 9, Blocks.OAK_PLANKS);
        m.put(new BlockPos(4, 0, 4), ScriptBlock.blockOf("lab:gravity_plate").defaultBlockState());
        RigidBody ship = Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-4.5, -0.5, -4.5)), m).at(t.at(0, 12, 0)).rotation(new Quaterniond().rotateZ(1.3)).gravityScale(0).strength(0).spawn();
        Joints.fix(this, ship, null);
        sleep(15);
        RigidBody crate = Bodies.create(this, t.level(), Colliders.box(0.8, 0.8, 0.8)).at(ship.pose().world(new Vec3(2, 1.2, 1))).rotation(new Quaterniond().rotateZ(1.3)).mass(1).spawn();
        sleep(60);
        Vec3 p = ship.pose().local(crate.position());
        if (on == 0) t.expect("slid off", p.distanceTo(new Vec3(2, 0.9, 1))).above(3);
        else t.expect("on deck", p.distanceTo(new Vec3(2, 0.9, 1))).below(0.4);
    }

    /** 磁铁多的时候一刻花多少。 */
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void cost(TestSite t) {
        own(PhysicsRule.MAGNETS.force(this, true));
        own(PhysicsRule.GRAVITY.force(this, true));
        t.floor(Blocks.STONE.defaultBlockState());
        for (int i = 0; i < 100; i++) Bodies.create(this, t.level()).blocks(CORNER, box(1, 1, 1, Blocks.IRON_BLOCK)).at(t.at(i % 10 * 4 - 18, 1.52, i / 10 * 4 - 18)).spawn();
        sleep(40);
        double before = 0;
        for (int i = 0; i < 20; i++) {
            sleep(1);
            before += Physics.stats().nanos() / 2e7;
        }
        for (int i = 0; i < 100; i++) Magnets.add(this, t.level(), t.at(i % 10 * 4 - 18, 6, i / 10 * 4 - 18), new Vec3(0, 12, 0), 8);
        for (int i = 0; i < 10; i++) Gravity.add(this, t.level(), t.at(i * 4 - 18, 30, 0), new Gravity.Well(0.01, 3, 40));
        sleep(150);
        double after = 0;
        for (int i = 0; i < 20; i++) {
            sleep(1);
            after += Physics.stats().nanos() / 2e7;
        }
        t.note("ms before", before);
        t.note("ms after", after);
        t.expect("cheap", after - before).below(4);
    }

    /** 真玩家：失重区里浮着，撤掉就掉下来。顺便看看几种方块长什么样。只在带画面时跑。 */
    @Test(timeout = 1200)
    @Coroutine
    public void realPlayer(TestSite t) {
        if (t.eye() == null) return;
        own(PhysicsRule.GRAVITY.force(this, true));
        t.floor(Blocks.STONE.defaultBlockState());
        String[] ids = {"lab:magnet", "lab:electromagnet", "lab:gravity_core", "lab:gravity_plate"};
        for (int i = 0; i < 4; i++) for (int s = 0; s < 3; s++) t.set(i * 2 - 3, 1, s * 2 - 6, ScriptBlock.withStage(ScriptBlock.blockOf(ids[i]).defaultBlockState(), i == 1 ? s * 4 : s * (i == 0 ? 3 : 1)));
        t.set(5, 1, -6, ScriptBlock.withStage(ScriptBlock.blockOf("lab:magnet").defaultBlockState(), 6));
        sleep(20);
        t.shot("blocks", t.at(-5, 6, -10), t.at(0, 1, -4));
        var p = (net.minecraft.server.level.ServerPlayer) t.eye();
        for (int i = 0; i < 4; i++) for (int s = 0; s < 3; s++) t.set(i * 2 - 3, 1, s * 2 - 6, Blocks.AIR.defaultBlockState());
        var zone = Gravity.add(this, t.level(), t.at(0, 8, 4), new Gravity.Zone(new AABB(-5, -5, -5, 5, 5, 5), Vec3.ZERO));
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        Vec3 at = t.at(0, 8, 4);
        p.teleportTo(t.level(), at.x, at.y, at.z, 0, 0);
        sleep(10);
        double y = p.getY();
        sleep(120);
        t.expect("floats", Math.abs(p.getY() - y)).below(1);
        zone.close();
        sleep(60);
        t.expect("landed", p.getY() - t.at(0, 0, 0).y).below(2);
        t.expect("not hurt much", p.getHealth()).above(10);
        p.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
    }
}
