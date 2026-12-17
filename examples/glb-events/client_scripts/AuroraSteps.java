import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.GlbAnimation;
import com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import java.util.ArrayDeque;
import visuals.ClipEvents;

/** 羽翼疾跑片段的两个节拍。仅产生本地表现，队列在客户端 tick 消费。 */
public class AuroraSteps extends ClientScript {
    private static final String ID = "demo:aurora_wings";
    private record Step(LivingEntity actor, double side) {}
    private final ArrayDeque<Step> pending = new ArrayDeque<>();
    private final ClipEvents<LivingEntity> events = new ClipEvents<LivingEntity>(2, .35,
            (actor, clip, marker) -> {
                if (pending.size() < 24) pending.addLast(new Step(actor, marker == 0 ? -.14 : .14));
            }).track("Dash", .2, .7);

    @Override public void init() {
        GlbAnimation.observe(ID, (actor, sample) -> {
            var mc = Minecraft.getInstance();
            if (mc.isPaused() || mc.level != actor.level() || mc.player == null ||
                    actor.distanceToSqr(mc.player) > 32 * 32 || !actor.onGround() || !actor.isSprinting()) {
                events.forget(actor);
                return;
            }
            events.sample(actor, sample.clip(), sample.seconds(), sample.duration(),
                    sample.looping(), sample.sequence(), sample.time());
        });
    }

    @Override public void tick() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) { pending.clear(); return; }
        while (!pending.isEmpty()) {
            Step step = pending.removeFirst();
            var actor = step.actor();
            if (actor.level() != mc.level || actor.isRemoved() || actor.isInvisible() ||
                    !actor.onGround() || !actor.isSprinting() || !ClientPlayerModels.attached(actor, ID)) continue;
            double yaw = Math.toRadians(actor.yBodyRot);
            double x = actor.getX() + step.side() * Math.cos(yaw);
            double y = actor.getY() + .04;
            double z = actor.getZ() + step.side() * Math.sin(yaw);
            mc.level.addParticle(ParticleTypes.END_ROD, x, y, z, 0, .025, 0);
            if (!actor.isSilent()) mc.level.playLocalSound(x, y, z, SoundEvents.AMETHYST_BLOCK_STEP,
                    SoundSource.PLAYERS, .25f, step.side() > 0 ? 1.2f : 1f, false);
        }
    }

    @Override public void close() {
        pending.clear();
        events.clear();
    }
}
