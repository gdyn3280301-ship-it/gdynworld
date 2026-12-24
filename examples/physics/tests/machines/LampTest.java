package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 夜里船灯照亮地面，跟着船走。看图。 */
public class LampTest extends ScriptTest {
    @Test(sizeX = 24, sizeZ = 32)
    @Coroutine
    public void night(TestSite t) {
        long was = t.level().getDayTime();
        t.level().setDayTime(18000);
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = -2; x <= 2; x++) for (int z = -3; z <= 3; z++) m.put(new BlockPos(x, 0, z), Blocks.OAK_PLANKS.defaultBlockState());
        m.put(new BlockPos(-2, -1, -3), Blocks.LANTERN.defaultBlockState());
        m.put(new BlockPos(2, -1, 3), Blocks.SOUL_LANTERN.defaultBlockState());
        RigidBody ship = Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, 0, -0.5)), m).at(t.at(0, 3, -8)).gravityScale(0).spawn();
        sleep(20);
        t.shot("lamps", t.at(0, 1, -8), 12);
        ship.velocity(new Vec3(0, 0, 8), Vec3.ZERO);
        sleep(30);
        t.shot("lamps moved", ship.position().add(0, -2, 0), 12);
        t.level().setDayTime(was);
        t.expect("still whole", ship.active());
    }
}
