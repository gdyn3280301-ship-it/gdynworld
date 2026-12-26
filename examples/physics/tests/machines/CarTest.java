package machines;

import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestPlayer.Key;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import physics.parts.DoorPart;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;
import static com.gaodynasty.gdynworld.api.script.Co.waitUntil;

/** 小轿车：停得稳、能开、能刹、门能开、撞墙会掉门。 */
public class CarTest extends ScriptTest {
    static final String CAR = "lordera_creation:physics/machines/DemoCar";

    static double sticksOut(RigidBody car, DoorPart door) {
        return Math.abs(car.pose().local(door.leaf().position()).x);
    }

    /** 最快多快是动力和阻力抵消出来的：重一倍的车加速慢，最快也慢一点。 */
    @Test(sizeX = 16, sizeZ = 640, timeout = 1200)
    @Coroutine
    public void topSpeed(TestSite t) {
        RigidBody car = t.machine(CAR, 0, 0.9, -310);
        TestPlayer p = t.player(2, 0, -310);
        sleep(40);
        p.click(car);
        p.press(Key.FORWARD);
        double[] at = new double[13];
        for (int i = 0; i < 360; i++) {
            if (i % 30 == 0) at[i / 30] = car.velocity().z;
            sleep(1);
        }
        at[12] = car.velocity().z;
        t.note("speeds every 1.5 s", java.util.Arrays.toString(at));
        t.expect("top speed", at[12]).between(24, 42);
        t.expect("no longer gaining", at[12] - at[11]).below(1.2);
        t.expect("still straight", t.local(car.position()).x).near(0, 2);
    }

    @Test(sizeX = 16, sizeZ = 200)
    @Coroutine
    public void drives(TestSite t) {
        RigidBody car = t.machine(CAR, 0, 0.9, -90);
        TestPlayer p = t.player(2, 0, -90);
        t.track("car", car);
        sleep(60);
        t.expect("rest height", t.local(car.position()).y).near(0.68, 0.12);
        t.expect("parked car sleeps", car.asleep());
        t.shot("parked", car.position(), 7);

        p.click(car);
        t.expect("driver sits", Seats.of(p.raw()) == car);
        p.press(Key.FORWARD);
        t.film("driving", 8, 9, t.at(7, 4, -96), t.at(0, 0.5, -78));
        sleep(80);
        t.expect("speed after 4 s", car.velocity().z).above(12);
        t.expect("level", car.pose().rotate(new Vec3(0, 1, 0)).y).above(0.98);
        t.expect("straight", t.local(car.position()).x).near(0, 0.6);
        t.expect("driver comes along", p.position().distanceTo(car.position())).below(1.5);

        p.release(Key.FORWARD);
        p.press(Key.BACK);
        double from = car.position().z, v = car.velocity().z;
        waitUntil(() -> car.velocity().z < 0.8);
        t.expect("braking distance", car.position().z - from).below(v * v / 10 + 4);
        p.releaseAll();
        p.stopRiding();
        sleep(10);

        DoorPart door = t.part(car, DoorPart.class);
        p.teleport(door.leaf().position().add(1.5, -0.5, 0));
        p.click(door.leaf());
        sleep(20);
        t.expect("open door sticks out", sticksOut(car, door)).above(1.1);
        t.shot("door", car.position(), 6);
        RigidBody leaf = door.leaf();
        car.close();
        t.expect("doors go with the car", !leaf.active());
    }

    /** 车顶放了方块再撞引擎盖：以前查撞到哪个零件时会一直转，整个服务端卡死。 */
    @Test(sizeX = 16, sizeZ = 64)
    @Coroutine
    public void crashWithBlocksOn(TestSite t) {
        t.fill(-8, 0, 12, 7, 4, 12, Blocks.OBSIDIAN.defaultBlockState());
        RigidBody car = t.machine(CAR, 0, 0.9, -8);
        var roof = car.piece(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(new Vec3(-0.5, 1.5, -0.5)));
        roof.set(net.minecraft.core.BlockPos.ZERO, Blocks.OAK_PLANKS.defaultBlockState());
        sleep(30);
        t.expect("hood", car.partAt(car.pose().world(new Vec3(0, 0.4, 1.4))).equals("hood"));
        t.expect("hood surface", car.partAt(car.pose().world(new Vec3(0, 0.65, 1.4))).equals("hood"));
        t.expect("block is no part", car.partAt(roof.world(net.minecraft.core.BlockPos.ZERO)).equals(""));
        int[] hits = new int[1];
        car.onHit(this, 0.1, h -> hits[0]++);
        car.velocity(new Vec3(0, 0, 25), Vec3.ZERO);
        sleep(60);
        t.expect("hit the wall", hits[0]).above(0);
        t.expect("stopped by the wall", t.local(car.position()).z).below(12);
    }

    @Test(sizeX = 16, sizeZ = 64)
    @Coroutine
    public void wallTearsDoorsOff(TestSite t) {
        t.fill(-8, 0, 12, 7, 4, 12, Blocks.OBSIDIAN.defaultBlockState());
        RigidBody car = t.machine(CAR, 0, 0.9, -12);
        TestPlayer p = t.player(2, 0, -12);
        sleep(50);
        java.util.List<DoorPart> doors = t.parts(car, DoorPart.class);
        DoorPart open = doors.get(0);
        t.track("car", car);
        t.track("hinge", Joints.between(car, open.leaf()));
        p.click(open.leaf());
        sleep(30);
        t.expect("door open", sticksOut(car, open)).above(1.1);
        car.velocity(new Vec3(0, 0, 32), Vec3.ZERO);
        for (DoorPart d : doors) d.leaf().velocity(new Vec3(0, 0, 32), Vec3.ZERO);
        t.film("crash", 2, 16, t.at(9, 5, 4), t.at(0, 0.5, 9));
        sleep(80);
        int on = 0;
        for (DoorPart d : doors) if (d.on()) on++;
        t.expect("stopped by the wall", t.local(car.position()).z).below(12);
        t.expect("doors left", on).below(2);
        RigidBody off = open.on() ? doors.get(1).leaf() : open.leaf();
        car.close();
        t.expect("a torn door stays", off.active());
    }

    /** 撞多快门才掉：一次看全。 */
    @Test(sizeX = 16, sizeZ = 64, values = {8, 16, 24, 32})
    @Coroutine
    public void crashSpeed(TestSite t, double speed) {
        t.fill(-8, 0, 12, 7, 4, 12, Blocks.OBSIDIAN.defaultBlockState());
        RigidBody car = t.machine(CAR, 0, 0.9, -4);
        sleep(50);
        java.util.List<DoorPart> doors = t.parts(car, DoorPart.class);
        double[] most = {0, 0};
        Joints.Joint hinge = Joints.between(car, doors.get(0).leaf());
        t.track("force", () -> most[0] = Math.max(most[0], hinge.force()));
        t.track("torque", () -> most[1] = Math.max(most[1], hinge.torque()));
        car.velocity(new Vec3(0, 0, speed), Vec3.ZERO);
        for (DoorPart d : doors) d.leaf().velocity(new Vec3(0, 0, speed), Vec3.ZERO);
        sleep(60);
        int on = 0;
        for (DoorPart d : doors) if (d.on()) on++;
        t.note("doors left", on);
        t.note("hinge force", most[0]);
        t.note("hinge torque", most[1]);
        int wheels = 0;
        for (var w : t.parts(car, physics.parts.WheelPart.class)) if (w.wheel() != null) wheels++;
        t.note("parts left", car.parts() + " wheels " + wheels);
        if (speed <= 8) t.expect("a slow bump keeps the hood", car.parts().contains("hood"));
        if (speed <= 8) t.expect("and the wheels", wheels).is(4);
        if (speed >= 16) t.expect("a crash takes the hood", !car.parts().contains("hood"));
        if (speed >= 32) t.expect("a hard one takes wheels", wheels).below(4);
        if (speed >= 32) t.expect("and the roof", !car.parts().contains("roof"));
        t.shot("wreck", car.position(), 7);
        if (speed <= 8) t.expect("a slow bump keeps the doors", on).is(2);
    }
}
