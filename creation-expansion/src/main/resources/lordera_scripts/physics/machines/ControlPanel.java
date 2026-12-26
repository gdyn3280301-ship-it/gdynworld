package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.phys.Vec3;
import physics.parts.AnchorPart;
import physics.parts.BearingPart;
import physics.parts.HullPart;
import physics.parts.LeverPart;
import physics.parts.PlatePart;

import java.util.Map;

/** 操作台：扳拉杆，后面的风扇转；踩压力板，灯亮。灯是真的红石灯方块。 */
public class ControlPanel extends BodyScript {
    final HullPart base = new HullPart(new Vec3(0, 0.25, 0), new Vec3(5, 0.5, 2), 10);
    final AnchorPart anchor = new AnchorPart();
    public final LeverPart lever = new LeverPart(new Vec3(-1.7, 0.55, 0), Blocks.OAK_PLANKS.defaultBlockState());
    public final PlatePart plate = new PlatePart(new Vec3(0, 0.7, 0), new Vec3(1.4, 0.15, 1.4), Blocks.POLISHED_ANDESITE.defaultBlockState());
    public final BearingPart fan = new BearingPart(new Vec3(1.8, 1.9, 0.3), new Vec3(0, 0, 1),
            Colliders.combine(Colliders.box(2, 0.3, 0.1), Colliders.box(0.3, 2, 0.1)), 1, Blocks.IRON_BLOCK.defaultBlockState());

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.SMOOTH_STONE.defaultBlockState()).blocks(new Colliders.Pose(new Vec3(1.3, 0.5, -0.9)), Map.of(BlockPos.ZERO, Blocks.REDSTONE_LAMP.defaultBlockState()));
    }

    @Override public void onAttach(RigidBody body) {
        lever.onFlip(on -> {
            if (on) fan.spin(360, 20);
            else fan.release();
        });
        plate.onPress(down -> {
            for (BlockPiece p : body.pieces()) if (p.get(BlockPos.ZERO).is(Blocks.REDSTONE_LAMP))
                p.set(BlockPos.ZERO, Blocks.REDSTONE_LAMP.defaultBlockState().setValue(RedstoneLampBlock.LIT, down));
        });
    }
}
