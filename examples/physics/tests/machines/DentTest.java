package machines;

import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 模型外壳撞凹：轻放没事，撞墙有坑，坑跟着物体，敲得平。 */
public class DentTest extends ScriptTest {
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void barrel(TestSite t) {
        for (int x = -3; x <= 3; x++) for (int y = 0; y < 4; y++) t.set(x, y, 8, Blocks.STONE.defaultBlockState());
        RigidBody b = t.machine("lordera_creation:physics/machines/Barrel", 0, 0.05, -4);
        sleep(20);
        t.expect("set down gently", b.dents()).is(0);
        t.shot("whole", b.position().add(0, 0.6, 0), 3);
        b.velocity(new Vec3(0, 4, 18), new Vec3(2, 0, 1));
        sleep(40);
        t.expect("dented by the wall", b.dents()).between(1, 12);
        for (int i = 0; i < 4; i++) b.dent(b.pose().world(new Vec3(0.4 * Math.cos(i * 1.6), 0.3 + i * 0.2, 0.4 * Math.sin(i * 1.6))), b.pose().rotate(new Vec3(-Math.cos(i * 1.6), 0, -Math.sin(i * 1.6))), 0.4, 0.15);
        sleep(5);
        t.shot("dented", b.position(), 3);
        int had = b.dents();
        b.dent(b.pose().world(new Vec3(0.4, 0.3, 0)), b.pose().rotate(new Vec3(-1, 0, 0)), 0.4, 0.1);
        t.expect("same place gets deeper, not another", b.dents()).is(had);
        b.mend();
        t.expect("mended", b.dents()).is(0);
        sleep(3);
        t.shot("mended", b.position(), 3);
    }
}
