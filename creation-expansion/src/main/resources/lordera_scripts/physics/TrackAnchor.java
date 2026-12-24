package creation.physics;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * 轨道的一个控制点：+X 是轨道往前的方向，+Y 是朝上。装在地形上，也能装在船上跟着走。
 * 记着自己接到哪一个（{@code next}）、到下一个之间这段是哪一种。用抓取手柄能挪能转。
 */
public class TrackAnchor extends BodyScript {
    public static final String TAG = KitItem.NS + "physics/TrackAnchor", GROUP = KitItem.NS + "track";

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.POLISHED_DEEPSLATE.defaultBlockState()).gravityScale(0).group(GROUP);
        plan.box(new Vec3(0, -0.16, 0), new Vec3(0.3, 0.16, 0.9), 0.5);
    }
}
