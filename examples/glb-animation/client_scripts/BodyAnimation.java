import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.GlbAnimation;

/** 改成自己 ScriptModel 的 ID、动画名和骨骼名，放进外部 client_scripts。 */
public class BodyAnimation extends ClientScript {
    @Override public void init() {
        GlbAnimation.register("demo:body", (actor, out) -> {
            if (actor.isDeadOrDying()) {
                out.hold("Death", 1, 0);
                return;
            }
            out.followHead("Neck", .3, .25);
            out.followHead("Head", .7, .75);

            double speed = out.speed();
            if (actor.isPassenger()) out.loop("Ride", 1);
            else if (actor.isUsingItem()) out.loop("Use", 1);
            else if (actor.onGround() && !actor.isInWater() && !actor.isCrouching() && speed > .1) {
                boolean run = actor.isSprinting();
                out.loop(run ? "Run" : "Walk", Math.clamp(speed / (run ? 5.6 : 4.3), .25, 2));
            }
            // 同一动作在多帧中推回同一个起始刻，只有下一次事件才会重播。
            if (actor.hurtTime > 0) out.once("Hit", 1, (long) actor.tickCount + actor.hurtTime);
            else if (actor.swinging) out.once("Swing", 1, (long) actor.tickCount - actor.swingTime);
        });
    }
}
