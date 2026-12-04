package combat;

import com.gaodynasty.gdynworld.api.script.client.ClientAnimations;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.Keyframe;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.resources.ResourceLocation;

public class ThrowTntAnimation extends ClientScript {
    private static final int THROW_TICKS = 13;

    @Override
    public void init() {
        register("right", -1);
        register("left", 1);
    }

    private static void register(String hand, int side) {
        var arm = new AnimationChannel(AnimationChannel.Targets.ROTATION,
                frame(0, 0, 0, 0),
                frame(3, -115, 16 * side, 28 * side),
                frame(5, -198, 24 * side, 24 * side),
                frame(7, -88, 5 * side, 8 * side),
                frame(9, -40, -12 * side, 15 * side),
                frame(THROW_TICKS, 0, 0, 0));
        var motion = AnimationDefinition.Builder.withLength(THROW_TICKS / 20.0F)
                .addAnimation(hand + "_arm", arm)
                .build();
        ClientAnimations.register(ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/throw_tnt_" + hand), motion, 25);
    }

    private static Keyframe frame(int tick, float pitch, float yaw, float roll) {
        return new Keyframe(tick / 20.0F, KeyframeAnimations.degreeVec(pitch, yaw, roll),
                AnimationChannel.Interpolations.LINEAR);
    }
}
