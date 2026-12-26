package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 撞地、撞人：核心只报告，声音和伤害是内置脚本 core:BasicImpacts。 */
public class ImpactTest extends ScriptTest {
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void ramsAndSparesRiders(TestSite t) {
        RigidBody ship = t.machine("lordera_creation:physics/machines/HoverDeck", 0, 1.2, -12);
        TestPlayer rider = t.player(0, 1.8, -12);
        var cow = EntityType.COW.create(t.level());
        cow.moveTo(t.at(0.5, 0, 4));
        cow.setNoAi(false);
        t.level().addFreshEntity(cow);
        sleep(20);
        float health = rider.raw().getHealth(), before = cow.getHealth();
        List<Double> speeds = new ArrayList<>();
        var seen = own(Bodies.BLOW.on(r -> {
            if (r.victim() == cow) speeds.add(r.speed());
            if (r.victim() == rider.raw()) speeds.add(-1.0);
        }));
        for (int i = 0; i < 40; i++) {
            ship.velocity(new Vec3(0, 0, 12), Vec3.ZERO);
            sleep(1);
        }
        t.note("rams", speeds.size() + " " + (speeds.isEmpty() ? "" : speeds.get(0)));
        t.expect("rider not counted", !speeds.contains(-1.0));
        t.expect("cow hit", speeds.isEmpty() ? 0 : speeds.get(0)).between(6, 14);
        t.expect("cow hurt", before - cow.getHealth()).above(2);
        t.expect("rider unharmed", rider.raw().getHealth()).is(health);
    }

    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void reportsLanding(TestSite t) {
        List<RigidBody.Hit> hits = new ArrayList<>();
        RigidBody car = Bodies.create(this, t.level(), com.gaodynasty.gdynworld.api.physics.Colliders.box(1, 1, 1)).at(t.at(0, 5, 0)).mass(2).look(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()).spawn();
        own(Bodies.IMPACT.on(h -> {
            if (h.body() == car) hits.add(h);
        }));
        sleep(40);
        t.expect("landing reported", hits.size()).between(1, 12);
        int n = hits.size();
        sleep(60);
        t.expect("quiet at rest", hits.size() - n).is(0);
    }

    /** 弹幕打上去推得动，大的打得断。 */
    @Test(sizeX = 32, sizeZ = 32)
    @Coroutine
    public void shots(TestSite t) {
        var cells = new java.util.HashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (int x = 0; x < 3; x++) cells.put(new net.minecraft.core.BlockPos(x, 0, 0), net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState());
        RigidBody b = Bodies.create(this, t.level()).blocks(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(new Vec3(-1.5, -0.5, -0.5)), cells).gravityScale(0).at(t.at(0, 3, 0)).spawn();
        sleep(5);
        var arrow = EntityType.SNOWBALL.create(t.level());
        Vec3 from = t.at(0, 3, -6);
        arrow.setPos(from.x, from.y, from.z);
        arrow.setDeltaMovement(0, 0, 2);
        t.level().addFreshEntity(arrow);
        sleep(8);
        t.expect("a snowball nudges it", b.velocity().z).above(0.05);
    }

    /** 门板慢慢压过来：没地方躲就夹伤，压的是羊毛就不疼。 */
    @Test(sizeX = 16, sizeZ = 16, values = {0, 1})
    @Coroutine
    public void squeezed(TestSite t, double soft) {
        t.fill(-3, 0, 3, 3, 3, 3, net.minecraft.world.level.block.Blocks.OBSIDIAN.defaultBlockState());
        var cells = new java.util.HashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (int x = 0; x < 5; x++) for (int y = 0; y < 3; y++)
            cells.put(new net.minecraft.core.BlockPos(x, y, 0), (soft > 0 ? net.minecraft.world.level.block.Blocks.SLIME_BLOCK : net.minecraft.world.level.block.Blocks.IRON_BLOCK).defaultBlockState());
        RigidBody press = Bodies.create(this, t.level()).blocks(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(new Vec3(-2.5, 0, 0)), cells).gravityScale(0).strength(0).at(t.at(0, 0.05, -1)).spawn();
        var cow = EntityType.COW.create(t.level());
        cow.moveTo(t.at(0, 0, 2.4));
        cow.setNoAi(false);
        t.level().addFreshEntity(cow);
        float before = cow.getHealth();
        for (int i = 0; i < 60; i++) {
            press.velocity(new Vec3(0, 0, 1), Vec3.ZERO);
            sleep(1);
        }
        t.note("hurt", before - cow.getHealth());
        if (soft > 0) t.expect("soft does not hurt", before - cow.getHealth()).is(0);
        else t.expect("crushed", before - cow.getHealth()).above(1);
    }

    /** 从开着的车上甩出去撞墙。 */
    @Test(sizeX = 16, sizeZ = 64, values = {0, 1})
    @Coroutine
    public void flung(TestSite t, double soft) {
        t.fill(-3, 0, 12, 3, 5, 12, (soft > 0 ? net.minecraft.world.level.block.Blocks.SLIME_BLOCK : net.minecraft.world.level.block.Blocks.STONE).defaultBlockState());
        var cow = EntityType.COW.create(t.level());
        cow.moveTo(t.at(0, 3, 0));
        t.level().addFreshEntity(cow);
        float before = cow.getHealth();
        cow.setDeltaMovement(0, 0.2, 1.2);
        com.gaodynasty.gdynworld.internal.physics.movement.Platforms.launch(cow, new Vec3(0, 0, 1.2));
        sleep(30);
        t.note("hurt", before - cow.getHealth());
        if (soft > 0) t.expect("a slime wall is fine", before - cow.getHealth()).below(1.5);   // 原版的摔落
        else t.expect("hits the wall", before - cow.getHealth()).above(4);
    }

    /** 推箱子：和自己差不多重的推得动，重得多的推不动；体重调大就推得动了。 */
    @Test(sizeX = 16, sizeZ = 32, values = {2, 100})
    @Coroutine
    public void shoves(TestSite t, double weight) {
        RigidBody box = Bodies.create(this, t.level(), com.gaodynasty.gdynworld.api.physics.Colliders.box(1.5, 1.5, 1.5)).at(t.at(0, 0.75, 0)).mass(20).spawn();
        RigidBody light = Bodies.create(this, t.level(), com.gaodynasty.gdynworld.api.physics.Colliders.box(1, 1, 1)).at(t.at(4, 0.5, 0)).mass(1.2).spawn();
        TestPlayer a = t.player(0, 0, -3), b = t.player(4, 0, -3);
        a.raw().getAttribute(com.gaodynasty.gdynworld.api.physics.Physics.MASS).setBaseValue(weight / 2);
        a.look(t.at(0, 1.6, 20));
        b.look(t.at(4, 1.6, 20));
        a.press(TestPlayer.Key.FORWARD);
        b.press(TestPlayer.Key.FORWARD);
        double z = box.position().z, w = light.position().z;
        sleep(80);
        t.note("heavy moved", box.position().z - z);
        t.note("light moved", light.position().z - w);
        t.expect("light one moves", light.position().z - w).above(2);
        if (weight > 50) t.expect("a giant moves the heavy one", box.position().z - z).above(2);
        else t.expect("too heavy", box.position().z - z).below(0.5);
    }
}
