package combat;

import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.Fx;
import com.gaodynasty.gdynworld.api.script.Gdyn;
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
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class Vampire extends NpcScript {
    private static final double DRAIN_RANGE = 8;
    private static final int MAX_VICTIMS = 5;
    private static final float DAMAGE = 6;
    private static final double ESCAPE_TRIGGER = 3;
    private static final int RELEASE = 10;
    private static final int ANIMATION_TICKS = 18;
    private static final int RED = 0xFFCB123B;
    private static final ResourceLocation CHANNEL = ResourceLocation.parse("gdynworld:npc/vampire_channel");
    private static final String SIGIL = "Vampire:drain";
    private static final DustParticleOptions BLOOD = new DustParticleOptions(new Vector3f(0.77F, 0.02F, 0.10F), 1.4F);
    private static final float[] ESCAPE_ANGLES = {0, 0.48F, -0.48F, 0.95F, -0.95F, 1.42F, -1.42F};
    private static final int[] LANDING_HEIGHTS = {0, 1, -1, 2, -2};

    @Override
    public void onAttach(GdynNpc npc) {
        AnimationDefs.define(CHANNEL, KeyframeAnim.of(ANIMATION_TICKS, false, 26)
                .rotation("body", 0, 0, 0, 0)
                .rotation("body", 6, -12, 0, 0)
                .rotation("body", RELEASE, 10, 0, 0)
                .rotation("body", ANIMATION_TICKS, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0)
                .rotation("right_arm", 6, -130, 0, -40)
                .rotation("right_arm", RELEASE, -93, -24, -15)
                .rotation("right_arm", ANIMATION_TICKS, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0)
                .rotation("left_arm", 6, -130, 0, 40)
                .rotation("left_arm", RELEASE, -93, 24, 15)
                .rotation("left_arm", ANIMATION_TICKS, 0, 0, 0));
        Fx.define(SIGIL, Fx.create()
                .ring().size(1.4F, 8).alpha(0.9F, 0).time(0, 1050).thickness(0.13F)
                .ring().size(2, 5.5F).alpha(0.85F, 0).time(120, 920).thickness(0.09F).color(0xFFF62D63)
                .diamond().size(1.4F, 4.7F).alpha(0.85F, 0).spin(115).time(0, 1000));
    }

    @Around("tree:lordera:combat/utility")
    public Node addVampireSkills(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original
                : selector.withTask(6, this::escapeTask).withTask(3.6, this::drainTask);
    }

    private NpcTask escapeTask(GdynNpc npc, LivingEntity target) {
        var skill = skill(Blink.class);
        if (skill == null || !skill.isReady() || !skill.canTry(npc)) {
            return null;
        }
        if (!canDrain(npc, target, ESCAPE_TRIGGER) && nearestThreat(npc) == null) {
            return null;
        }
        return Effects.task(npc, "Vampire.Blink", SkillTarget.none(npc.position()), true);
    }

    private NpcTask drainTask(GdynNpc npc, LivingEntity target) {
        var skill = skill(Drain.class);
        if (skill == null || !skill.isReady() || !canDrain(npc, target, DRAIN_RANGE)) {
            return null;
        }
        return Effects.task(npc, "Vampire.Drain", SkillTarget.none(npc.position()), true);
    }

    @Effect(cooldown = 90, body = {"lordera:hands", "lordera:legs"}, tags = {"attack", "heal"}, color = RED, castFx = "")
    public static final class Drain extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(!enemiesAround(npc, DRAIN_RANGE).isEmpty(), "fail.gdynworld.vampire.no_victims"));
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new CastDrain();
        }
    }

    private static final class CastDrain implements NpcTask {
        private int elapsed;
        private int animation;
        private boolean released;

        @Override
        public void start(GdynNpc npc) {
            npc.getNavigation().stop();
            animation = NpcAnimation.play(npc, CHANNEL, ANIMATION_TICKS);
            Fx.on(npc, SIGIL, RED);
            npc.playSound(SoundEvents.EVOKER_PREPARE_ATTACK, 0.85F, 0.65F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (++elapsed < RELEASE) {
                return false;
            }
            if (npc.level() instanceof ServerLevel level) {
                released = releaseBlood(npc, level);
            }
            return true;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (!released && animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
        }

        @Override public boolean succeeded() { return released; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private record Blood(Vec3 start, float health, int travelTicks) {}

    private static boolean releaseBlood(GdynNpc npc, ServerLevel level) {
        var victims = enemiesAround(npc, DRAIN_RANGE).stream()
                .sorted(Comparator.comparingDouble(npc::distanceToSqr)).limit(MAX_VICTIMS).toList();
        // 原版饥饿伤害绕过护甲、盾牌、保护附魔和抗性，并保留通用受伤事件。
        var source = npc.damageSources().source(DamageTypes.STARVE, npc);
        List<Blood> blood = new ArrayList<>();
        for (LivingEntity victim : victims) {
            Vec3 start = victim.getBoundingBox().getCenter();
            float drained = drainHealth(victim, source, DAMAGE);
            if (drained > 0) {
                int ticks = (int) Math.ceil(Math.max(6, start.distanceTo(npc.position()) * 1.5) / 2) * 2;
                blood.add(new Blood(start, drained, ticks));
                level.sendParticles(BLOOD, start.x, start.y, start.z, 8, 0.21, 0.26, 0.21, 0);
            }
        }
        if (!blood.isEmpty()) {
            npc.playSound(SoundEvents.EVOKER_CAST_SPELL, 0.9F, 0.58F);
            Gdyn.later(level, 2, () -> pullBlood(npc, level, blood, 2));
        }
        return !victims.isEmpty();
    }

    static float drainHealth(LivingEntity victim, DamageSource source, float limit) {
        float before = victim.getHealth();
        victim.hurt(source, limit);
        return Math.clamp(before - victim.getHealth(), 0, limit);
    }

    private static void pullBlood(GdynNpc npc, ServerLevel level, List<Blood> blood, int elapsed) {
        if (!npc.isAlive() || npc.isRemoved() || npc.level() != level) {
            return;
        }
        Vec3 end = npc.getBoundingBox().getCenter();
        float healing = 0;
        for (var iterator = blood.iterator(); iterator.hasNext();) {
            Blood stream = iterator.next();
            double t = Math.min(1.0, (double) elapsed / stream.travelTicks());
            Vec3 pos = stream.start().lerp(end, t).add(0, Math.sin(t * Math.PI) * 0.75, 0);
            level.sendParticles(BLOOD, pos.x, pos.y, pos.z, 7, 0.17, 0.14, 0.17, 0);
            if (t >= 1) {
                healing += stream.health();
                iterator.remove();
            }
        }
        if (healing > 0) {
            npc.heal(healing);
            npc.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.45F, 0.6F);
        }
        if (!blood.isEmpty()) {
            Gdyn.later(level, 2, () -> pullBlood(npc, level, blood, elapsed + 2));
        }
    }

    @Effect(auto = true, cooldown = 300, urgency = Urgency.HIGH, color = 0xFF783463,
            body = "lordera:legs", tags = "escape", castFx = "")
    public static final class Blink extends Skill<GdynNpc> {
        private long retryAt;

        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(canTry(npc) && nearestThreat(npc) != null, "fail.gdynworld.vampire.no_escape"));
        }

        @Override
        public double utility(GdynNpc npc) {
            return 6;
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new NpcTask() {
                private boolean moved;

                @Override
                public boolean tick(GdynNpc npc) {
                    if (npc.level() instanceof ServerLevel level) {
                        LivingEntity enemy = nearestThreat(npc);
                        moved = enemy != null && escape(npc, enemy, level);
                        if (!moved) {
                            retryAt = level.getGameTime() + 20;
                        }
                    }
                    return true;
                }

                @Override public boolean succeeded() { return moved; }
                @Override public long body() { return BodyParts.LEGS.bit(); }
                @Override public NpcActivity activity() { return NpcActivity.MOVING; }
            };
        }

        private boolean canTry(GdynNpc npc) {
            return npc.level().getGameTime() >= retryAt;
        }
    }

    private static boolean escape(GdynNpc npc, LivingEntity enemy, ServerLevel level) {
        Vec3 start = npc.position();
        Vec3 away = start.subtract(enemy.position()).multiply(1, 0, 1).normalize();
        if (away.lengthSqr() < 0.01) {
            away = new Vec3(1, 0, 0);
        }
        for (float angle : ESCAPE_ANGLES) {
            BlockPos vicinity = BlockPos.containing(start.add(away.yRot(angle).scale(9)));
            for (int dy : LANDING_HEIGHTS) {
                BlockPos feet = vicinity.offset(0, dy, 0);
                if (!level.hasChunkAt(feet) || !level.getWorldBorder().isWithinBounds(feet)
                        || !level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP)) {
                    continue;
                }
                Vec3 landing = Vec3.atBottomCenterOf(feet);
                var bounds = npc.getBoundingBox().move(landing.subtract(start));
                if (!level.noCollision(npc, bounds) || level.containsAnyLiquid(bounds)) {
                    continue;
                }
                if (npc.randomTeleport(landing.x, landing.y, landing.z, false)) {
                    level.playSound(null, start.x, start.y, start.z, SoundEvents.ENDERMAN_TELEPORT, npc.getSoundSource(), 0.9F, 0.7F);
                    npc.playSound(SoundEvents.ENDERMAN_TELEPORT, 0.9F, 1.2F);
                    blinkParticles(level, start);
                    blinkParticles(level, npc.position());
                    return true;
                }
            }
        }
        return false;
    }

    private static void blinkParticles(ServerLevel level, Vec3 p) {
        level.sendParticles(ParticleTypes.PORTAL, p.x, p.y + 0.9, p.z, 22, 0.36, 0.52, 0.36, 0.22);
        level.sendParticles(BLOOD, p.x, p.y + 0.7, p.z, 10, 0.28, 0.46, 0.28, 0);
    }

    private static LivingEntity nearestThreat(GdynNpc npc) {
        return enemiesAround(npc, ESCAPE_TRIGGER).stream().min(Comparator.comparingDouble(npc::distanceToSqr)).orElse(null);
    }

    private static List<LivingEntity> enemiesAround(GdynNpc npc, double range) {
        return npc.level().getEntitiesOfClass(LivingEntity.class, npc.getBoundingBox().inflate(range),
                enemy -> canDrain(npc, enemy, range));
    }

    private static boolean canDrain(GdynNpc npc, LivingEntity enemy, double range) {
        return npc.distanceToSqr(enemy) <= range * range && Fight.isEnemy(npc, enemy) && npc.hasLineOfSight(enemy);
    }
}
