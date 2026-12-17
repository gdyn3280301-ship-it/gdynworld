import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/** 第一人称机械护臂。示例保留手中物品，使用物品时让原版接管。 */
public class Gauntlets extends ClientScript {
    private static final ScriptModel ARM = ScriptModel.define("demo:gauntlet")
            .glb("local:models/gauntlet");
    private RenderHooks.Binding hands;

    @Override public void init() {
        close();
        hands = RenderHooks.HAND_APPEARANCE.on((frame, previous) -> {
            if (previous.isPresent() || frame.player().isUsingItem()) return previous;
            var hand = frame.hand();
            int side = frame.arm() == HumanoidArm.RIGHT ? 1 : -1;
            double punch = Math.sin(Math.PI * hand.swing());
            double breathe = Math.sin((frame.player().tickCount + hand.partialTick()) * .12) * .007;
            var offset = new Vec3(side * (.42 - .07 * punch),
                    -.46 - .27 * hand.equip() + breathe, -.09 - .20 * punch);
            var angles = new Vec3(16 + 10 * punch, side * 13, -side * 6);
            var pose = new RenderHooks.Pose(offset, angles, 1);
            return Optional.of(new RenderHooks.HandAppearance(ARM, pose, true));
        });
    }

    @Override public void close() {
        if (hands != null) hands.close();
        hands = null;
    }
}
