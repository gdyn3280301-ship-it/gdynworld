package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 零件靠连接传力：吊着的重量一层层传上去，扛不住的那处断，装在它上面的一起走。 */
public class HoldTest extends ScriptTest {
    private final List<RigidBody.Loose> news = new ArrayList<>();
    private double weight;
    private int pieces;

    /** 架在两根柱子上的梁，底下吊一个 a，a 底下再吊一个 b，各重 2（约 39）。 */
    private RigidBody rig(TestSite t, double upper, double lower) {
        t.fill(-3, 0, -1, -3, 5, 0, Blocks.STONE.defaultBlockState());
        t.fill(2, 0, -1, 2, 5, 0, Blocks.STONE.defaultBlockState());
        RigidBody beam = Bodies.create(this, t.level(), Colliders.box(6, 0.5, 1)).at(t.at(0, 6.26, 0)).mass(10).look(Blocks.IRON_BLOCK.defaultBlockState()).keep("local:test_beam").spawn();
        news.clear();
        beam.onLoose(this, l -> {
            news.add(l);
            if (l.piece() == null) return;
            weight = l.piece().mass();
            pieces = l.piece().parts().size();
        });
        beam.mount("a", new Colliders.Pose(new Vec3(0, -0.75, 0)), p -> { p.box(Vec3.ZERO, new Vec3(1, 1, 1), 2).look(Blocks.STONE.defaultBlockState()); bolts(p, upper); });
        beam.mount("b", new Colliders.Pose(new Vec3(0, -1.75, 0)), p -> { p.box(Vec3.ZERO, new Vec3(1, 1, 1), 2).look(Blocks.GOLD_BLOCK.defaultBlockState()).on("a"); bolts(p, lower); });
        return beam;
    }

    private static void bolts(com.gaodynasty.gdynworld.api.physics.BodyPlan p, double all) {
        for (int x = -1; x <= 1; x += 2) for (int z = -1; z <= 1; z += 2) p.hold(new Vec3(x * 0.4, 0.5, z * 0.4), all / 4);
    }

    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void holds(TestSite t) {
        RigidBody beam = rig(t, 110, 60);
        sleep(60);
        t.expect("both still hang", beam.parts().size()).is(2);
        t.expect("bolt use", beam.stress()).between(0.6, 0.8);
        t.reopen();
        sleep(60);
        beam = Bodies.kept(t.level(), "local:test_beam").getFirst();
        t.expect("and after reloading", beam.parts().size()).is(2);
        beam.loosen("b", t.at(0, 4, 0), 10);
        t.expect("one bolt weaker", beam.firmness("b")).between(0.8, 0.86);
        beam.loosen("b", t.at(0, 4, 0), 25);
        t.expect("loosened", beam.firmness("b")).between(0.38, 0.45);
        beam.velocity(new Vec3(0, 0.5, 0), Vec3.ZERO);   // 叫醒
        sleep(40);
        t.expect("a loose bolt lets go", beam.parts().equals(List.of("a")));
        beam.close();
    }

    /** 上面那处要扛两个的重量，它先断，下面那个跟着。 */
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void chain(TestSite t) {
        RigidBody beam = rig(t, 55, 60);
        sleep(60);
        t.expect("both gone", beam.parts().size()).is(0);
        news.removeIf(l -> l.left() > 0);
        t.expect("told twice", news.size()).is(2);
        RigidBody piece = news.getFirst().piece();
        t.expect("fell as one", piece != null && pieces == 2 && news.get(1).piece() == piece);
        t.expect("weighs both", weight).near(4, 0.01);
        piece.close();
        beam.close();
    }

    /** 引擎盖松一颗：翘起来，还在车上，重进世界也还翘着。 */
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void popsUp(TestSite t) {
        RigidBody car = t.machine(CarTest.CAR, 0, 0.9, 0);
        sleep(30);
        var hood = t.part(car, physics.parts.PanelPart.class);
        Vec3 corner = new Vec3(0.64, 0.15, 1.84), top = new Vec3(0.64, 0.7, 1.84);
        car.loosen("hood", car.pose().world(corner), 301);
        sleep(5);
        t.expect("still on", hood.fitted());
        t.expect("three bolts left", car.firmness("hood")).between(0.74, 0.76);
        t.expect("corner lifts", Bodies.ray(t.level(), car.pose().world(top.add(0, 1, 0)), car.pose().world(top.add(0, -1, 0))).point().y - car.pose().world(new Vec3(0.64, 0.65, 1.84)).y).above(0.08);
        t.shot("hood", car.pose().world(new Vec3(3, 2, 4)), car.pose().world(new Vec3(0, 0.4, 1)));
    }
}
