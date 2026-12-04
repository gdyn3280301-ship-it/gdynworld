package combat;

import com.gaodynasty.gdynworld.api.script.client.ClientAnimations;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.Keyframe;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.resources.ResourceLocation;

public class LightningMageAnimation extends ClientScript {
    private static final int CAST_TICKS = 16;

    @Override
    public void init() {
        register("right", -1);
        register("left", 1);
    }

    private static void register(String hand, int side) {
        var arm = new AnimationChannel(AnimationChannel.Targets.ROTATION,
                frame(0, 0, 0, 0),
                frame(3, -120, -18 * side, 32 * side),
                frame(5, -176, 18 * side, 27 * side),
                frame(7, -172, -23 * side, -25 * side),
                frame(9, -157, 10 * side, 18 * side),
                frame(10, -88, 0, 6 * side),
                frame(12, -66, 0, 10 * side),
                frame(CAST_TICKS, 0, 0, 0));
        var motion = AnimationDefinition.Builder.withLength(CAST_TICKS / 20.0F)
                .addAnimation(hand + "_arm", arm)
                .build();
        ClientAnimations.register(ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/lightning_" + hand), motion, 25);
    }

    private static Keyframe frame(int tick, float pitch, float yaw, float roll) {
        return new Keyframe(tick / 20.0F, KeyframeAnimations.degreeVec(pitch, yaw, roll),
                AnimationChannel.Interpolations.LINEAR);
    }
}
