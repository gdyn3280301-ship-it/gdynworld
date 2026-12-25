package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.phys.Vec3;
import physics.parts.LeverPart;
import physics.parts.PlatePart;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 球、胶囊、圆柱、凸包，碰撞分组，感应区，扫掠，方块通知，拉杆和压力板。 */
public class ShapesTest extends ScriptTest {
    private RigidBody make(TestSite t, Colliders.Shape s, double x, double y, double z, net.minecraft.world.level.block.Block look) {
        return Bodies.create(this, t.level(), s).at(t.at(x, y, z)).look(look.defaultBlockState()).spawn();
    }

    @Test
    @Coroutine
    public void shapes(TestSite t) {
        RigidBody ball = make(t, Colliders.sphere(0.5), -5, 2, 0, Blocks.OAK_PLANKS);
        RigidBody barrel = make(t, Colliders.cylinder(0.4, 1), -2, 2, 0, Blocks.OAK_LOG);
        RigidBody pill = make(t, Colliders.capsule(0.3, 1.4), 1, 2, 0, Blocks.COPPER_BLOCK);
        RigidBody gem = make(t, Colliders.convex(List.of(new Vec3(0.6, 0, 0), new Vec3(-0.6, 0, 0), new Vec3(0, 0, 0.6), new Vec3(0, 0, -0.6), new Vec3(0, 1, 0), new Vec3(0, -0.6, 0))), 4, 2, 0, Blocks.AMETHYST_BLOCK);
        sleep(60);
        t.expect("ball", t.local(ball.position()).y).near(0.5, 0.03);
        t.expect("barrel stands", t.local(barrel.position()).y).near(0.5, 0.03);
        t.expect("ball weighs its volume", ball.mass()).near(Math.PI / 6, 0.001);
        t.expect("gem landed", t.local(gem.position()).y).between(0.2, 0.7);
        // 生物站得上去、射线打得准
        var pig = t.spawn(EntityType.PIG, -2, 1.3, 0);
        sleep(20);
        t.expect("pig on the barrel", t.local(pig.position()).y).near(1, 0.05);
        var hit = Bodies.ray(t.level(), t.at(-5.45, 3, 0), t.at(-5.45, 0, 0));
        t.expect("ray on the curve", hit != null && hit.body() == ball && t.local(hit.point()).y < 0.8);
        t.expect("ray past the corner", Bodies.ray(t.level(), t.at(-5.45, 3, 0.45), t.at(-5.45, 0, 0.45)) == null);
        t.shot("shapes", t.at(0, 3, 7), t.at(0, 0, 0));
        ball.push(new Vec3(0, 0, 3));
        sleep(20);
        t.expect("rolls", ball.spin().x).above(4);
        t.reopen();
        sleep(2);
    }

    @Test
    @Coroutine
    public void probes(TestSite t) {
        RigidBody a = make(t, Colliders.box(1, 1, 1), 0, 0.5, 0, Blocks.STONE);
        RigidBody ghost = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(0, 3, 0)).look(Blocks.GLASS.defaultBlockState()).group("test:ghost").spawn();
        a.groups(List.of(), List.of("test:ghost"));
        List<String> log = new ArrayList<>();
        var zone = Bodies.sensor(this, t.level(), Colliders.sphere(1), new Pose(t.at(5, 1, 0)));
        zone.onBody((b, in) -> log.add(in ? "in" : "out")).onEntity((e, in) -> log.add(e.getType().toShortString() + in));
        sleep(40);
        t.expect("ghost falls through", t.local(ghost.position()).y).near(0.5, 0.03);
        t.expect("touching", Bodies.touching(t.level(), Colliders.sphere(0.4), new Pose(t.at(0, 1.3, 0))).size()).is(2);
        t.expect("corner is not touching", Bodies.touching(t.level(), Colliders.sphere(0.4), new Pose(t.at(0.85, 1.35, 0))).size()).is(0);
        var s = Bodies.sweep(t.level(), Colliders.sphere(0.25), new Pose(t.at(-6, 0.5, 0)), new Vec3(12, 0, 0), null);
        t.expect("sweep hits", s != null && s.body() != null);
        t.expect("sweep stops at", t.local(s.at().position()).x).near(-0.75, 0.02);
        t.expect("sweep normal", s.normal().x).near(-1, 0.01);
        var down = Bodies.sweep(t.level(), Colliders.sphere(0.25), new Pose(t.at(-6, 5, 0)), new Vec3(0, -20, 0), null);
        t.expect("sweep finds the ground", t.local(down.at().position()).y).near(0.25, 0.02);
        RigidBody ball = make(t, Colliders.sphere(0.3), 5, 4, 0, Blocks.SLIME_BLOCK);
        sleep(30);
        t.expect("sensor sees the ball", log.equals(List.of("in")) && zone.bodies().contains(ball));
        t.spawn(EntityType.CHICKEN, 5, 0.1, 0.5);
        sleep(3);
        t.expect("sensor sees the chicken", log.contains("chickentrue"));
        ball.close();
        sleep(3);
        t.expect("sensor sees it leave", log.contains("out"));
    }

    @Test
    @Coroutine
    public void blockNews(TestSite t) {
        RigidBody ship = Bodies.create(this, t.level(), Colliders.Shape.NONE).at(t.at(0, 2, 0)).gravityScale(0)
                .blocks(new Pose(Vec3.ZERO), Map.of(BlockPos.ZERO, Blocks.STONE.defaultBlockState())).spawn();
        List<RigidBody.BlockChange> news = new ArrayList<>();
        ship.onBlock(this, news::add);
        sleep(3);
        t.expect("quiet at first", news.size()).is(0);
        ship.pieces().get(0).set(new BlockPos(1, 0, 0), Blocks.DIRT.defaultBlockState());
        ship.pieces().get(0).set(new BlockPos(1, 0, 0), Blocks.GOLD_BLOCK.defaultBlockState());
        sleep(2);
        t.expect("told once", news.size() == 1 && news.get(0).from().isAir() && news.get(0).to().is(Blocks.GOLD_BLOCK) && news.get(0).cell().equals(new BlockPos(1, 0, 0)));
    }

    @Test
    @Coroutine
    public void panel(TestSite t) {
        RigidBody base = t.machine(MachinesTest.FOLDER + "ControlPanel", 0, 0, 0);
        TestPlayer p = t.player(-1.7, 0, 3);
        LeverPart lever = t.part(base, LeverPart.class);
        PlatePart plate = t.part(base, PlatePart.class);
        physics.parts.BearingPart fan = t.part(base, physics.parts.BearingPart.class);
        sleep(30);
        t.expect("lever starts off", !lever.on());
        t.expect("plate up", plate.depth()).below(0.1);
        t.shot("panel", t.at(0, 3, 6), t.at(0, 0.8, 0));
        p.click(lever.stick());
        sleep(20);
        t.expect("lever flipped by hand", lever.on());
        sleep(20);
        t.expect("fan spins", Math.abs(fan.rotor().spin().z)).above(3);
        // 拿箱子把杆子撞回去
        Bodies.create(this, t.level(), Colliders.box(0.5, 0.5, 0.5)).at(t.at(-1.7, 1.2, 2.5)).velocity(new Vec3(0, 2, -9), Vec3.ZERO).mass(1).look(Blocks.BARREL.defaultBlockState()).spawn();
        sleep(30);
        t.expect("lever knocked back", !lever.on());
        RigidBody light = Bodies.create(this, t.level(), Colliders.box(0.4, 0.4, 0.4)).at(t.at(0, 1.2, 0)).mass(0.1).look(Blocks.WHITE_WOOL.defaultBlockState()).spawn();
        sleep(20);
        t.expect("light box is not enough", !plate.pressed());
        light.close();
        t.spawn(EntityType.PIG, 0, 1, 0).setNoAi(false);
        sleep(15);
        t.expect("pig presses it", plate.pressed());
        t.expect("lamp on", base.pieces().get(0).get(BlockPos.ZERO).getValue(RedstoneLampBlock.LIT));
        t.shot("panel-on", t.at(0, 3, 6), t.at(0, 0.8, 0));
    }

    /** 小碎块走近了才发，大船老远就发。 */
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void bigSeenFarther(TestSite t) {
        RigidBody crumb = Bodies.create(this, t.level(), Colliders.box(0.25, 0.25, 0.25)).at(t.at(0, 6, 0)).gravityScale(0).look(Blocks.STONE.defaultBlockState()).spawn();
        RigidBody block = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(3, 6, 0)).gravityScale(0).look(Blocks.STONE.defaultBlockState()).spawn();
        RigidBody ship = Bodies.create(this, t.level(), Colliders.box(14, 1, 6)).at(t.at(0, 9, 0)).gravityScale(0).look(Blocks.STONE.defaultBlockState()).spawn();
        var p = t.player(8, 1, 0);
        p.mode(net.minecraft.world.level.GameType.SPECTATOR);
        sleep(3);
        t.expect("crumb near", p.sees(crumb));
        t.expect("block near", p.sees(block));
        t.expect("ship near", p.sees(ship));
        p.teleport(t.at(72, 20, 0));
        sleep(3);
        t.expect("crumb at 72", !p.sees(crumb));
        t.expect("block at 72", p.sees(block));
        p.teleport(t.at(200, 20, 0));
        sleep(3);
        t.expect("block at 200", !p.sees(block));
        t.expect("ship at 200", p.sees(ship));
    }
}
