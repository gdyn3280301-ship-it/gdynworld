import com.gaodynasty.gdynworld.api.script.client.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import java.util.WeakHashMap;

public class AuxArmPose extends ClientScript {
    private static final class Pose {
        double time = Double.NaN;
        double raised;
    }
    private final WeakHashMap<LivingEntity, Pose> poses = new WeakHashMap<>();

    @Override public void init() {
        GlbAnimation.register("demo:aux_arm", (player, out) -> {
            var right = player.getMainArm() == HumanoidArm.RIGHT
                    ? player.getMainHandItem() : player.getOffhandItem();
            boolean lifting = right.is(Items.BLAZE_ROD);
            var pose = poses.computeIfAbsent(player, ignored -> new Pose());
            double now = player.tickCount + (double) Minecraft.getInstance().getTimer()
                    .getGameTimeDeltaPartialTick(false);
            double dt = now - pose.time;
            pose.time = now;
            if (!(dt >= 0 && dt <= 20)) pose.raised = lifting ? 1 : 0;
            else pose.raised = Math.clamp(pose.raised + dt * (lifting ? 1.0/5 : -1.0/7), 0, 1);
            double t = pose.raised;
            double w = t*t*(3-2*t);
            double pitch = Math.clamp(out.pitch(), -45, 55);
            double yaw = Math.clamp(out.yaw(), -40, 40);
            double shoulder = (-60 + pitch) * w;
            double elbow = -8 - 34*w;
            double wrist = -8 + (-90 + pitch + 8)*w - shoulder - elbow;
            out.rotateNode("upper_r", shoulder, -yaw*w, 0);
            out.rotateNode("fore_r", elbow, 0, 0);
            out.rotateNode("hand_r", wrist, 0, 0);
        });
    }

    @Override public void close() { poses.clear(); }
}
