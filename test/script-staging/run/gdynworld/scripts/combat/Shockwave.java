package combat;

import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.Fx;
import com.gaodynasty.gdynworld.api.script.KeyframeAnim;
import com.gaodynasty.gdynworld.api.script.NpcAnimation;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.Urgency;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public class Shockwave extends NpcScript {
    private static final double TRIGGER_RANGE = 3.25;
    private static final float RADIUS = 4.5F;
    private static final int RELEASE = 7;
    private static final int DURATION = 16;
    private static final int COLOR = 0xFF72D9FF;
    private static final ResourceLocation ANIMATION = ResourceLocation.parse("gdynworld:npc/shockwave");
    private static final String WAVE = "Shockwave:release";

    @Override
    public void onAttach(GdynNpc npc) {
        AnimationDefs.define(ANIMATION, KeyframeAnim.of(DURATION, false, 25)
                .rotation("body", 0, 0, 0, 0)
                .rotation("body", 5, -16, 0, 0)
                .rotation("body", RELEASE, 22, 0, 0)
                .rotation("body", DURATION, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0)
                .rotation("right_arm", 5, -158, 0, -30)
                .rotation("right_arm", RELEASE, -30, -18, 72)
                .rotation("right_arm", DURATION, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0)
                .rotation("left_arm", 5, -158, 0, 30)
                .rotation("left_arm", RELEASE, -30, 18, -72)
                .rotation("left_arm", DURATION, 0, 0, 0));
        Fx.define(WAVE, Fx.create()
                .ring().size(0.45F, RADIUS).alpha(0.95F, 0).time(0, 430).thickness(0.16F)
                .ring().size(0.3F, RADIUS * 0.88F).alpha(0.72F, 0).time(65, 420)
                .thickness(0.08F).color(0xFFE3FBFF));
    }

    @Around("tree:lordera:combat/utility")
    public Node addShockwave(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original : selector.withTask(5, this::shockwaveTask);
    }

    private NpcTask shockwaveTask(GdynNpc npc, LivingEntity target) {
        var wave = skill(Blast.class);
        if (wave == null || !wave.isReady()) {
            return null;
        }
        if (!isWithin(npc, target, TRIGGER_RANGE) && nearbyEnemies(npc, TRIGGER_RANGE).isEmpty()) {
            return null;
        }
        return Effects.task(npc, "Shockwave.Blast", SkillTarget.none(npc.position()), true);
    }

    @Effect(auto = true, cooldown = 100, urgency = Urgency.HIGH, color = COLOR,
            tags = "attack", body = "lordera:hands", castFx = "")
    public static final class Blast extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(!nearbyEnemies(npc, TRIGGER_RANGE).isEmpty(), "fail.gdynworld.shockwave.no_enemy"));
        }

        @Override
        public double utility(GdynNpc npc) {
            return 4;
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new Pulse();
        }
    }

    private static final class Pulse implements NpcTask {
        private int elapsed;
        private int animation;
        private boolean fired;

        @Override
        public void start(GdynNpc npc) {
            animation = NpcAnimation.play(npc, ANIMATION, DURATION);
            npc.playSound(SoundEvents.BREEZE_INHALE, 0.85F, 0.9F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (++elapsed == RELEASE && npc.level() instanceof ServerLevel level) {
                Vec3 origin = npc.position();
                for (LivingEntity enemy : nearbyEnemies(npc, RADIUS)) {
                    if (enemy.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) >= 1) continue;
                    Vec3 away = enemy.position().subtract(origin).multiply(1, 0, 1).normalize();
                    if (away.lengthSqr() < 0.01) {
                        away = npc.getLookAngle().multiply(1, 0, 1).normalize();
                    }
                    enemy.push(away.x * 1.7, 0.58, away.z * 1.7);
                    enemy.hurtMarked = true;
                }
                Fx.at(level, origin.add(0, 0.12, 0), WAVE, COLOR);
                level.sendParticles(ParticleTypes.CLOUD, origin.x, origin.y + 0.26, origin.z,
                        22, 0.7, 0.16, 0.7, 0.16);
                npc.playSound(SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.0F, 0.78F);
                fired = true;
            }
            return elapsed >= DURATION;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
        }

        @Override public boolean succeeded() { return fired; }
        @Override public long body() { return BodyParts.HANDS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static List<LivingEntity> nearbyEnemies(GdynNpc npc, double range) {
        return npc.level().getEntitiesOfClass(LivingEntity.class, npc.getBoundingBox().inflate(range),
                candidate -> isWithin(npc, candidate, range));
    }

    private static boolean isWithin(GdynNpc npc, LivingEntity enemy, double range) {
        return npc.distanceToSqr(enemy) <= range * range && Fight.isEnemy(npc, enemy) && npc.hasLineOfSight(enemy);
    }
}
