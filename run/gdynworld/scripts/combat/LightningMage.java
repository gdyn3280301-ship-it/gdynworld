package combat;

import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.NpcAnimation;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import java.util.Comparator;

public class LightningMage extends NpcScript {
    private static final double RANGE = 14;
    private static final double BRANCH_RANGE = 5;
    private static final int MAX_BRANCHES = 3;
    private static final int RELEASE_TICK = 10;
    private static final int CAST_TICKS = 16;
    private static final DustParticleOptions ARC = new DustParticleOptions(new Vector3f(1.0F, 0.88F, 0.20F), 1.0F);
    private static final ResourceLocation CAST_RIGHT = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/lightning_right");
    private static final ResourceLocation CAST_LEFT = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/lightning_left");

    @Around("tree:lordera:combat/utility")
    public Node addLightning(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector != null ? selector.withTask(1.5, this::lightningTask) : original;
    }

    private NpcTask lightningTask(GdynNpc npc, LivingEntity target) {
        var lightning = skill(ChainLightning.class);
        if (!(target instanceof GdynNpc enemy) || lightning == null || !lightning.isReady() || !canStrike(npc, enemy)) {
            return null;
        }
        var aim = new SkillTarget(TargetType.UNIT, enemy.position(), enemy, null, null);
        return Effects.task(npc, "LightningMage.ChainLightning", aim, true);
    }

    @Effect(cooldown = 80, body = "lordera:hands", color = 0xFFFFDE33)
    public static final class ChainLightning extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.enemyUnits("enemy").npcs().within(RANGE));
        }

        @Override
        public NpcTask task(SkillTarget target) {
            GdynNpc npc = target.actor(GdynNpc.class);
            return new Cast(target);
        }
    }

    private static final class Cast implements NpcTask {
        private final SkillTarget target;
        private int animation;
        private int elapsed = -1;
        private boolean fired;

        private Cast(SkillTarget target) {
            this.target = target;
        }

        @Override
        public void start(GdynNpc npc) {
            if (target.entity() instanceof GdynNpc enemy && canStrike(npc, enemy)) {
                ResourceLocation motion = npc.getMainArm() == HumanoidArm.LEFT ? CAST_LEFT : CAST_RIGHT;
                animation = NpcAnimation.play(npc, motion, CAST_TICKS + 1);
                npc.playSound(SoundEvents.EVOKER_PREPARE_ATTACK, 0.7F, 1.25F);
            }
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0) {
                return true;
            }
            if (++elapsed == RELEASE_TICK) {
                if (!(npc.level() instanceof ServerLevel level)
                        || !(target.entity() instanceof GdynNpc enemy) || !canStrike(npc, enemy)) {
                    return true;
                }
                Vec3 contact = enemy.getBoundingBox().getCenter();
                level.playSound(null, contact.x, contact.y, contact.z, SoundEvents.LIGHTNING_BOLT_IMPACT,
                        npc.getSoundSource(), 0.55F, 1.1F);
                strike(level, npc, enemy, npc.getEyePosition(), contact, 4);
                spread(level, npc, enemy, contact);
                fired = true;
            }
            return elapsed >= CAST_TICKS;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (animation != 0) {
                NpcAnimation.stop(npc, animation);
                animation = 0;
            }
        }

        @Override public boolean succeeded() { return fired; }
        @Override public long body() { return BodyParts.HANDS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static boolean canStrike(GdynNpc npc, GdynNpc enemy) {
        return enemy.level() == npc.level() && Fight.isEnemy(npc, enemy)
                && npc.distanceToSqr(enemy) <= RANGE * RANGE && npc.hasLineOfSight(enemy);
    }

    private static void strike(ServerLevel level, GdynNpc npc, GdynNpc enemy, Vec3 from, Vec3 to, float damage) {
        drawLightning(level, from, to);
        if (enemy.hurt(npc.damageSources().indirectMagic(npc, npc), damage) && enemy.isAlive()) {
            LightningParalysis.apply(enemy, level);
        }
    }

    private static void spread(ServerLevel level, GdynNpc npc, GdynNpc first, Vec3 contact) {
        var nearby = level.getEntitiesOfClass(GdynNpc.class, new AABB(contact, contact).inflate(BRANCH_RANGE),
                enemy -> enemy != first && Fight.isEnemy(npc, enemy)
                        && contact.distanceToSqr(enemy.getBoundingBox().getCenter()) <= BRANCH_RANGE * BRANCH_RANGE);
        nearby.sort(Comparator.comparingDouble(enemy -> contact.distanceToSqr(enemy.getBoundingBox().getCenter())));
        int branches = 0;
        for (GdynNpc enemy : nearby) {
            Vec3 end = enemy.getBoundingBox().getCenter();
            var ray = new ClipContext(contact, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc);
            if (level.clip(ray).getType() != HitResult.Type.MISS) {
                continue;
            }
            strike(level, npc, enemy, contact, end, 2);
            if (++branches >= MAX_BRANCHES) {
                break;
            }
        }
    }

    private static void drawLightning(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 delta = to.subtract(from);
        Vec3 side = new Vec3(-delta.z, 0, delta.x).normalize();
        if (side.lengthSqr() == 0) {
            side = new Vec3(1, 0, 0);
        }
        side = side.scale(Math.min(0.35, delta.length() * 0.12));
        Vec3 previous = from;
        for (int i = 1; i < 4; i++) {
            Vec3 corner = from.lerp(to, i / 4.0).add(side.scale(i % 2 == 0 ? -1 : 1));
            drawLine(level, previous, corner);
            previous = corner;
        }
        drawLine(level, previous, to);
    }

    private static void drawLine(ServerLevel level, Vec3 from, Vec3 to) {
        int points = Math.max(1, (int) Math.ceil(from.distanceTo(to) * 6));
        for (int i = 0; i <= points; i++) {
            Vec3 point = from.lerp(to, (double) i / points);
            level.sendParticles(ARC, point.x, point.y, point.z, 1, 0, 0, 0, 0);
        }
    }
}
