package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestPlayer.Key;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 站在会动的东西上：平时踩得稳，急刹往前滑，跳起来、下车都带着速度。 */
public class RideTest extends ScriptTest {
    private RigidBody deck(TestSite t, double z, Block floor) {
        Map<BlockPos, BlockState> cells = new HashMap<>();
        for (int x = -2; x <= 2; x++) for (int k = -8; k <= 8; k++) cells.put(new BlockPos(x, 0, k), floor.defaultBlockState());
        return Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, 0, -0.5)), cells).at(t.at(0, 4, z)).gravityScale(0).keep("test:ride").spawn();
    }

    private LivingEntity stand(TestSite t, RigidBody deck, double z) {
        LivingEntity e = EntityType.ARMOR_STAND.create(t.level());
        Vec3 at = deck.position().add(0, 1.01, z);
        e.setPos(at.x, at.y, at.z);
        t.level().addFreshEntity(e);
        return e;
    }

    private static double along(RigidBody deck, LivingEntity e) {
        return deck.pose().local(e.position()).z;
    }

    @Test(sizeX = 16, sizeZ = 160)
    @Coroutine
    public void brakes(TestSite t) {
        RigidBody deck = deck(t, -65, Blocks.OAK_PLANKS);
        LivingEntity e = stand(t, deck, -4);
        sleep(25);
        double z = along(deck, e);
        for (int i = 1; i <= 30; i++) {   // 6 格/秒²，慢慢加速
            deck.velocity(new Vec3(0, 0, i * 0.3), Vec3.ZERO);
            sleep(1);
        }
        t.expect("holds while speeding up", along(deck, e)).near(z, 0.05);
        for (int i = 0; i < 60; i++) {
            deck.velocity(new Vec3(0, 0, 9), new Vec3(0, i < 30 ? 0.3 : -0.3, 0));
            sleep(1);
        }
        t.expect("holds while turning", along(deck, e)).near(z, 0.1);
        deck.velocity(Vec3.ZERO, Vec3.ZERO);
        for (int i = 0; i < 30; i++) {
            deck.velocity(Vec3.ZERO, Vec3.ZERO);
            sleep(1);
        }
        double slid = along(deck, e) - z;
        t.note("slid", slid);
        t.expect("slides on when it stops dead", slid).between(1.5, 8);
        double rest = along(deck, e);
        sleep(10);
        t.expect("comes to rest", along(deck, e)).near(rest, 0.02);
    }

    @Test(sizeX = 16, sizeZ = 160)
    @Coroutine
    public void ice(TestSite t) {
        RigidBody deck = deck(t, -65, Blocks.PACKED_ICE);
        LivingEntity e = stand(t, deck, 5);
        sleep(25);
        double z = along(deck, e);
        for (int i = 1; i <= 25; i++) {
            deck.velocity(new Vec3(0, 0, i * 0.3), Vec3.ZERO);
            sleep(1);
        }
        t.expect("left behind on ice", along(deck, e) - z).below(-1.5);
    }

    @Test(sizeX = 16, sizeZ = 160)
    @Coroutine
    public void jumps(TestSite t) {
        RigidBody deck = deck(t, -65, Blocks.OAK_PLANKS);
        LivingEntity e = stand(t, deck, 0);
        sleep(25);
        for (int i = 1; i <= 40; i++) {
            deck.velocity(new Vec3(0, 0, i * 0.25), Vec3.ZERO);
            sleep(1);
        }
        double z = along(deck, e);
        e.setDeltaMovement(0, 0.42, 0);
        double top = 0;
        for (int i = 0; i < 25; i++) {
            deck.velocity(new Vec3(0, 0, 10), Vec3.ZERO);
            sleep(1);
            top = Math.max(top, deck.pose().local(e.position()).y);
        }
        t.expect("really jumped", top).above(1.8);
        t.expect("lands where it jumped", along(deck, e)).near(z, 0.4);
    }

    @Test(sizeX = 16, sizeZ = 200)
    @Coroutine
    public void jumpsOut(TestSite t) {
        RigidBody car = t.machine(CarTest.CAR, 0, 0.9, -90);
        TestPlayer p = t.player(2, 0, -90);
        sleep(40);
        p.click(car);
        p.press(Key.FORWARD);
        sleep(60);
        p.releaseAll();
        double v = car.velocity().z;
        t.expect("fast", v).above(8);
        p.stopRiding();
        double from = p.position().z, was = car.position().z;
        sleep(5);
        double went = p.position().z - from;
        t.note("player", went + " of " + v / 4);
        t.expect("driver is thrown along", went).above(v / 4 * 0.4);
        sleep(15);
        t.expect("car rolls on", car.position().z - was).above(v * 0.7);
        t.expect("not braking hard", car.velocity().z).above(v * 0.5);
        for (int i = 0; i < 60 && car.velocity().length() > 0.3; i++) sleep(10);
        t.expect("stops in the end", car.velocity().length()).below(0.3);
        t.expect("nobody sits", Seats.of(p.raw()) == null);
    }
}
