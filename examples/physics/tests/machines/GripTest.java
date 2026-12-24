package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 摩擦按碰着的那一面算，不是整个物体一个数。 */
public class GripTest extends ScriptTest {
    private static Map<BlockPos, BlockState> slab(Block b) {
        var m = new HashMap<BlockPos, BlockState>();
        for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) m.put(new BlockPos(x, 0, z), b.defaultBlockState());
        return m;
    }

    /** 推一把，看滑多远。 */
    @Test(sizeX = 64, sizeZ = 32)
    @Coroutine
    public void blocks(TestSite t) {
        RigidBody wood = Bodies.create(this, t.level()).blocks(new Colliders.Pose(Vec3.ZERO), slab(Blocks.OAK_PLANKS)).at(t.at(-20, 0, -8)).keep("test:wood").spawn();
        RigidBody ice = Bodies.create(this, t.level()).blocks(new Colliders.Pose(Vec3.ZERO), slab(Blocks.PACKED_ICE)).at(t.at(-20, 0, 0)).keep("test:ice").spawn();
        sleep(5);
        double a = push(wood), b = push(ice);
        sleep(80);
        check(t, wood.position().x - a, ice.position().x - b);
    }

    /** 模型的底是滑的，侧面不滑；翻过来就不滑了。存档以后还是。 */
    @Test(sizeX = 64, sizeZ = 32)
    @Coroutine
    public void faces(TestSite t) {
        var shape = Colliders.box(2, 1, 2).grip(Direction.DOWN, 0.03);
        Bodies.create(this, t.level(), shape).at(t.at(-20, 0.5, -8)).rotation(new org.joml.Quaterniond(0, 0, 1, 0)).keep("test:flipped").spawn();
        Bodies.create(this, t.level(), shape).at(t.at(-20, 0.5, 0)).keep("test:skid").spawn();
        sleep(3);
        t.reopen();
        sleep(3);
        RigidBody rough = Bodies.kept(t.level(), "test:flipped").get(0), slick = Bodies.kept(t.level(), "test:skid").get(0);
        double a = push(rough), b = push(slick);
        sleep(80);
        check(t, rough.position().x - a, slick.position().x - b);
    }

    /** 往前推一把，返回出发的地方。 */
    private static double push(RigidBody b) {
        b.velocity(new Vec3(6, 0, 0), Vec3.ZERO);
        return b.position().x;
    }

    private static void check(TestSite t, double rough, double slick) {
        t.expect("rough side stops", rough).between(1, 2.5);
        t.expect("slick side slides", slick).between(5, 9);
    }
}
