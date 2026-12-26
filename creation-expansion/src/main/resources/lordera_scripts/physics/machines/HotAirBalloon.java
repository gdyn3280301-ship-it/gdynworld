package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import physics.parts.BurnerPart;

import java.util.HashMap;
import java.util.Map;

/** 热气球：右键燃烧器点火就升，灭了慢慢凉、慢慢降。球是真羊毛，打个洞在上面热气就跑了。 */
public class HotAirBalloon extends BodyScript {
    private static final BlockState[] STRIPES = {Blocks.RED_WOOL.defaultBlockState(), Blocks.WHITE_WOOL.defaultBlockState(), Blocks.ORANGE_WOOL.defaultBlockState()};

    public final BurnerPart burner = new BurnerPart(new Vec3(0, 3.1, 0));

    static Map<BlockPos, BlockState> cells() {
        Map<BlockPos, BlockState> m = new HashMap<>();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            m.put(new BlockPos(x, 0, z), Blocks.SPRUCE_PLANKS.defaultBlockState());
            if (Math.abs(x) + Math.abs(z) == 2) for (int y = 1; y <= 4; y++) m.put(new BlockPos(x, y, z), Blocks.SPRUCE_FENCE.defaultBlockState());
        }
        // 球：中心高 9.5，下面留 3×3 的口
        for (int x = -6; x <= 6; x++) for (int y = 5; y <= 16; y++) for (int z = -6; z <= 6; z++) {
            double r = Math.sqrt(x * x + (y - 10) * (y - 10) * 1.05 + z * z);
            boolean neck = y == 5 && Math.max(Math.abs(x), Math.abs(z)) == 2 || y == 5 && Math.abs(x) == 1 && Math.abs(z) == 1;
            if (y == 5 && Math.abs(x) <= 1 && Math.abs(z) <= 1 && !neck) continue;
            if (r < 6 && r >= 4.9 || neck) m.put(new BlockPos(x, y, z), STRIPES[(int) Math.floorMod(Math.round(Math.atan2(z, x) / Math.PI * 6), 3)]);
        }
        return m;
    }

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.IRON_BLOCK.defaultBlockState()).blocks(new Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), cells());
    }

    @Override public void onAttach(RigidBody body) {}
}
