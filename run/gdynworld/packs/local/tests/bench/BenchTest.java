package bench;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.script.ClientScriptParams;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import render.RenderTest;

import static com.gaodynasty.gdynworld.api.script.Co.await;
import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 固定场景跑分，只在 {@code run.py --bench} 时真的跑。 */
public class BenchTest extends ScriptTest {
    /** 船、车、树、水、NPC 都有的一小块。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 4000)
    @Coroutine
    public void scene(TestSite t) {
        if (!t.benching()) return;
        new RenderTest().build(t, false);
        sleep(40);
        await(t.bench("scene", t.at(20, 12, 22), t.at(0, 2, 0), 5));
    }

    /** 开关天穹光影，来回切。 */
    @Test(sizeX = 56, sizeZ = 56, timeout = 4000)
    @Coroutine
    public void celestial(TestSite t) {
        if (!t.benching() || t.eye() == null) return;
        new RenderTest().build(t, false);
        sleep(40);
        await(t.compare("celestial", t.at(20, 12, 22), t.at(0, 2, 0), 6, on -> {
            for (var d : ClientScriptParams.all()) if (d.scriptId().contains("CelestialShaders") && d.id().equals("enabled")) ClientScriptParams.set(d, on ? 1 : 0);
        }));
    }

    /** 三百个箱子堆在一起，一直有人在底下搅，不让它们睡着。 */
    @Test(timeout = 4000)
    @Coroutine
    public void bodies(TestSite t) {
        if (!t.benching()) return;
        for (int i = 0; i < 300; i++)
            Bodies.create(this, t.level(), Colliders.box(0.9, 0.9, 0.9)).at(t.at(i % 6 - 3, 1 + i / 36 * 1.1, i / 6 % 6 - 3)).look(Blocks.BRICKS.defaultBlockState()).spawn();
        var stir = Bodies.create(this, t.level(), Colliders.box(6, 0.6, 0.6)).at(t.at(0, 0.4, 0)).mass(400).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        Joints.hinge(this, stir, null, t.at(0, 0.4, 0), new Vec3(0, 1, 0)).motor(240, 1e6);
        sleep(300);   // 落稳，求解器也热好
        await(t.bench("bodies", t.at(12, 9, 12), t.at(0, 2, 0), 5));
    }
}
