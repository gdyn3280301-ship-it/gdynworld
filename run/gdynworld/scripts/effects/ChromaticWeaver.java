package effects;

import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.CustomBeam;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.KeyframeAnim;
import com.gaodynasty.gdynworld.api.script.ModelFx;
import com.gaodynasty.gdynworld.api.script.NpcAnimation;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

public class ChromaticWeaver extends NpcScript {
    private static final String MATERIAL = "server:chromatic_weaver";
    private static final String BEAM = "server:chromatic_beam";
    private static final int ICE = 0x56EFFF;
    private static final int ORCHID = 0xB16DFF;
    private static final int GOLD = 0xFFCD78;
    private static final DustParticleOptions CYAN = new DustParticleOptions(new Vector3f(0.22F, 0.94F, 1), 1.2F);
    private static final DustParticleOptions VIOLET = new DustParticleOptions(new Vector3f(0.73F, 0.25F, 1), 1.3F);
    private static final DustParticleOptions AMBER = new DustParticleOptions(new Vector3f(1, 0.7F, 0.23F), 1.3F);
    private static final Map<GdynNpc, Appearance> APPEARANCES = new WeakHashMap<>();
    private static final long BODY = BodyParts.HANDS.bit() | BodyParts.LEGS.bit();
    private static final double BEAM_RANGE = 21;
    private static final double PHASE_RANGE = 12;
    private static final double NOVA_RADIUS = 7;

    @Override
    public void onAttach(GdynNpc npc) {
        Appearance old = APPEARANCES.put(npc, new Appearance());
        if (old != null) {
            old.clear(npc);
        }
        APPEARANCES.get(npc).idle(npc);
        for (Show show : Show.values()) {
            AnimationDefs.define(show.pose, pose(show));
        }
    }

    @Override
    public void onDetach(GdynNpc npc) {
        Appearance appearance = APPEARANCES.remove(npc);
        if (appearance != null) {
            appearance.clear(npc);
        }
    }

    @Before("die")
    public void clearCombatMaterial(GdynNpc npc, Args args) {
        onDetach(npc);
    }

    @Around("tree:lordera:combat/utility")
    public Node addCombat(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original : selector
                .withTask(4.6, (actor, enemy) -> choose(actor, enemy, skill(Aurora.class), "Aurora", 0, 5, false))
                .withTask(3.75, (actor, enemy) -> choose(actor, enemy, skill(PhaseFold.class), "PhaseFold", 4, PHASE_RANGE, true))
                .withTask(3.05, (actor, enemy) -> choose(actor, enemy, skill(Chroma.class), "Chroma", 0, BEAM_RANGE, true));
    }

    private static NpcTask choose(GdynNpc npc, LivingEntity enemy, Skill<GdynNpc> skill, String key,
                                   double min, double max, boolean aimed) {
        double reach = aimed && skill != null ? skill.range() : max;
        if (skill == null || !skill.isReady() || !validTarget(npc, enemy, reach)
                || npc.distanceToSqr(enemy) < min * min || !npc.hasLineOfSight(enemy)) {
            return null;
        }
        var target = aimed ? new SkillTarget(TargetType.UNIT, enemy.position(), enemy, null, null)
                : SkillTarget.none(npc.position());
        return Effects.task(npc, "ChromaticWeaver." + key, target, true);
    }

    @Effect(target = TargetType.UNIT, range = BEAM_RANGE, walkTo = false, cooldown = 55,
            tags = "attack", color = 0xFF83EEFF, castFx = "")
    public static final class Chroma extends Skill<GdynNpc> {
        @Override public SelectionSpec selection() { return SelectionSpec.root().then(Select.enemyUnits("enemy").alive()); }
        @Override public NpcTask task(SkillTarget target) { return new Demonstration(Show.CHROMA, target.entity(), range()); }
    }

    @Effect(target = TargetType.UNIT, range = PHASE_RANGE, walkTo = false, cooldown = 105,
            tags = "attack", color = 0xFFAC7CFF, castFx = "")
    public static final class PhaseFold extends Skill<GdynNpc> {
        @Override public SelectionSpec selection() { return SelectionSpec.root().then(Select.enemyUnits("enemy").alive()); }
        @Override public NpcTask task(SkillTarget target) { return new Demonstration(Show.PHASE, target.entity(), range()); }
    }

    @Effect(cooldown = 140, tags = "attack", color = 0xFFFFCA74, castFx = "")
    public static final class Aurora extends Skill<GdynNpc> {
        @Override public NpcTask task(SkillTarget target) { return new Demonstration(Show.AURORA, null, 0); }
    }

    private enum Show {
        CHROMA("chroma", 53, ICE, 0.48),
        PHASE("phase", 58, ORCHID, 1.35),
        AURORA("aurora", 70, GOLD, 2.35);

        private final ResourceLocation pose;
        private final int length;
        private final int color;
        private final double materialMode;

        Show(String name, int length, int color, double materialMode) {
            this.pose = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/chromatic_weaver_" + name);
            this.length = length;
            this.color = color;
            this.materialMode = materialMode;
        }
    }

    private static final class Appearance {
        private long model;

        void idle(GdynNpc npc) {
            clear(npc);
            model = ModelFx.apply(npc, MATERIAL, ModelFx.Mode.REPLACE, 0, ORCHID, 0.25);
        }

        void show(GdynNpc npc, Show show) {
            clear(npc);
            model = ModelFx.apply(npc, MATERIAL, ModelFx.Mode.REPLACE, show.length / 20.0, show.color, show.materialMode);
        }

        void clear(GdynNpc npc) {
            if (model != 0) {
                ModelFx.remove(npc, model);
                model = 0;
            }
        }
    }

    private static final class Demonstration implements NpcTask {
        private final Show show;
        private final LivingEntity enemy;
        private final double range;
        private final Set<UUID> struck = new HashSet<>();
        private Appearance appearance;
        private long circle;
        private long aura;
        private int animation;
        private int elapsed;
        private boolean released;

        Demonstration(Show show, LivingEntity enemy, double range) {
            this.show = show;
            this.enemy = enemy;
            this.range = range;
        }

        @Override
        public void start(GdynNpc npc) {
            appearance = APPEARANCES.get(npc);
            if (appearance == null || show != Show.AURORA && !validTarget(npc, enemy, range)) {
                appearance = null;
                return;
            }
            npc.getNavigation().stop();
            appearance.show(npc, show);
            animation = NpcAnimation.play(npc, show.pose, show.length);
            double seconds = show.length / 20.0;
            circle = Shaders.on(npc, "gdynworld:magic_circle",
                    Shaders.ground(show == Show.AURORA ? 4.0 : 2.7).color(show.color).seconds(seconds).param(0, 0.9));
            aura = Shaders.on(npc, show == Show.PHASE ? "gdynworld:shield" : "gdynworld:vortex",
                    Shaders.billboard(show == Show.AURORA ? 2.5 : 1.65).color(show.color).seconds(seconds).y(0.95).param(0, 2.5));
            npc.playSound(SoundEvents.BEACON_ACTIVATE, 0.8F, show == Show.PHASE ? 0.67F : 1.23F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (appearance == null || APPEARANCES.get(npc) != appearance || !(npc.level() instanceof ServerLevel level)) {
                return true;
            }
            int tick = ++elapsed;
            if (show == Show.CHROMA && !validTarget(npc, enemy, range)
                    || show == Show.PHASE && !released && !validTarget(npc, enemy, range)) {
                return true;
            }
            if (enemy != null && enemy.isAlive() && enemy.level() == level) {
                if (show == Show.CHROMA) {
                    Vec3 aim = beamAim(enemy);
                    npc.getLookControl().setLookAt(aim.x, aim.y, aim.z, 45, 45);
                } else {
                    npc.getLookControl().setLookAt(enemy, 45, 45);
                }
            }
            attack(level, npc, tick);
            Vec3 center = npc.position();
            if (tick % 4 == 0) {
                helix(level, center, tick, show);
            }
            if (tick == 13 || tick == show.length / 2 || tick == show.length - 14) {
                beat(level, npc, center, tick);
            }
            return tick >= show.length;
        }

        private void attack(ServerLevel level, GdynNpc npc, int tick) {
            switch (show) {
                case CHROMA -> {
                    if (tick % 12 == 0) {
                        Vec3 eyes = npc.getEyePosition();
                        new PrismShot().fire(level, npc, eyes, beamAim(enemy).subtract(eyes), range);
                        released = true;
                    }
                }
                case PHASE -> {
                    if (tick == show.length / 2) {
                        phaseStrike(level, npc, enemy);
                        released = true;
                    }
                }
                case AURORA -> {
                    int wave = tick - show.length / 2;
                    if (wave >= 0 && wave <= 18 && wave % 3 == 0) {
                        double radius = 0.8 + (NOVA_RADIUS - 0.8) * wave / 18;
                        nova(level, npc, radius);
                        released = true;
                    }
                }
            }
        }

        private void nova(ServerLevel level, GdynNpc npc, double radius) {
            for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, npc.getBoundingBox().inflate(radius),
                    victim -> Fight.isEnemy(npc, victim) && !struck.contains(victim.getUUID())
                            && npc.distanceToSqr(victim) <= radius * radius && npc.hasLineOfSight(victim))) {
                struck.add(enemy.getUUID());
                if (enemy.hurt(npc.damageSources().indirectMagic(npc, npc), 12)) {
                    if (enemy.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) < 1) {
                        Vec3 direction = enemy.position().subtract(npc.position()).multiply(1, 0, 1).normalize();
                        enemy.push(direction.x * 0.85, 0.42, direction.z * 0.85);
                        enemy.hurtMarked = true;
                    }
                    ModelFx.flash(enemy);
                }
            }
        }

        private void beat(ServerLevel level, GdynNpc npc, Vec3 center, int tick) {
            boolean middle = tick == show.length / 2;
            Shaders.at(level, center, "gdynworld:shockwave",
                    Shaders.ground(middle && show == Show.AURORA ? 7.0 : 3.6)
                            .color(middle ? GOLD : show.color).seconds(0.64).param(0, 0.15));
            if (middle && show != Show.CHROMA) {
                Shaders.at(level, center.add(0, 0.95, 0), "gdynworld:shock_distort",
                        Shaders.billboard(show == Show.AURORA ? 5.4 : 3.4).seconds(0.55).param(0, 21));
            }
            Vec3 chest = center.add(0, 1, 0);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, chest.x, chest.y, chest.z,
                    middle ? 60 : 24, 0.6, 0.45, 0.6, middle ? 0.38 : 0.15);
            npc.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.97F, middle ? 1.45F : 0.9F);
        }

        @Override
        public void stop(GdynNpc npc) {
            if (animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
            if (npc.level() instanceof ServerLevel level) {
                if (circle != 0) {
                    Shaders.stop(level, circle);
                }
                if (aura != 0) {
                    Shaders.stop(level, aura);
                }
            }
            if (appearance != null && APPEARANCES.get(npc) == appearance && npc.isAlive()) {
                appearance.idle(npc);
            }
        }

        @Override public boolean succeeded() { return released; }
        @Override public long body() { return BODY; }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static boolean validTarget(GdynNpc npc, LivingEntity enemy, double range) {
        return enemy != null && enemy.level() == npc.level() && Fight.isEnemy(npc, enemy)
                && npc.distanceToSqr(enemy) <= range * range;
    }

    private static final class PrismShot extends CustomBeam {
        @Override
        protected boolean accepts(LivingEntity owner, LivingEntity target) {
            return owner instanceof GdynNpc npc && Fight.isEnemy(npc, target);
        }

        @Override
        protected void draw(ServerLevel level, Vec3 from, Vec3 to) {
            if (from.distanceToSqr(to) > 0.04) {
                Shaders.beam(level, from, to, BEAM, Shaders.beam(0.38).seconds(0.58).color(ICE));
            }
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, to.x, to.y, to.z, 21, 0.26, 0.26, 0.26, 0.18);
            Shaders.at(level, to, "gdynworld:glow", Shaders.billboard(0.76).seconds(0.68).color(ICE).param(0, 3));
            Gdyn.later(level, 7, () -> {
                level.sendParticles(ParticleTypes.END_ROD, to.x, to.y, to.z, 11, 0.17, 0.23, 0.17, 0.045);
                Shaders.at(level, to, "gdynworld:shockwave", Shaders.billboard(1.25).seconds(0.37).color(ORCHID).param(0, 0.14));
            });
        }

        @Override
        protected void onHitEntity(ServerLevel level, LivingEntity owner, LivingEntity target) {
            if (target.hurt(owner.damageSources().indirectMagic(owner, owner), 6)) {
                ModelFx.flash(target);
            }
        }
    }

    private static Vec3 beamAim(LivingEntity target) {
        AABB bounds = target.getBoundingBox();
        Vec3 center = bounds.getCenter();
        return center.add(0, bounds.getYsize() * 0.18, 0);
    }

    private static void phaseStrike(ServerLevel level, GdynNpc npc, LivingEntity enemy) {
        Vec3 origin = npc.position();
        if (npc.hasLineOfSight(enemy) && blinkBehind(level, npc, enemy)) {
            Shaders.beam(level, origin.add(0, 0.95, 0), npc.position().add(0, 0.95, 0), BEAM,
                    Shaders.beam(0.28).seconds(0.45).color(ORCHID));
            level.sendParticles(ParticleTypes.REVERSE_PORTAL, origin.x, origin.y + 1, origin.z, 34, 0.3, 0.48, 0.3, 0.12);
            npc.playSound(SoundEvents.ENDERMAN_TELEPORT, 0.85F, 1.3F);
        }
        if (npc.distanceToSqr(enemy) <= 3.5 * 3.5 && npc.hasLineOfSight(enemy)) {
            Vec3 at = enemy.getBoundingBox().getCenter();
            if (enemy.hurt(npc.damageSources().indirectMagic(npc, npc), 15)) {
                ModelFx.flash(enemy);
            }
            Shaders.at(level, at, "gdynworld:slash", Shaders.billboard(2.6).seconds(0.46).color(ORCHID));
            level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 36, 0.38, 0.45, 0.38, 0.16);
        }
    }

    private static boolean blinkBehind(ServerLevel level, GdynNpc npc, LivingEntity enemy) {
        Vec3 behind = Vec3.directionFromRotation(0, enemy.getYRot()).scale(-2.1);
        for (float angle : new float[] {0, 0.65F, -0.65F, 1.25F, -1.25F}) {
            BlockPos base = BlockPos.containing(enemy.position().add(behind.yRot(angle)));
            for (int dy : new int[] {0, 1, -1}) {
                BlockPos feet = base.above(dy);
                if (!level.hasChunkAt(feet) || !level.getWorldBorder().isWithinBounds(feet)
                        || !level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP)) {
                    continue;
                }
                Vec3 point = Vec3.atBottomCenterOf(feet);
                AABB bounds = npc.getBoundingBox().move(point.subtract(npc.position()));
                if (level.noCollision(npc, bounds) && !level.containsAnyLiquid(bounds)
                        && npc.randomTeleport(point.x, point.y, point.z, false)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void helix(ServerLevel level, Vec3 center, int tick, Show show) {
        double time = tick * 0.28;
        double radius = show == Show.AURORA ? 1.38 : 0.82;
        for (int point = 0; point < 5; point++) {
            double angle = time + point * 0.87;
            double height = 0.18 + point * 0.37;
            Vec3 a = center.add(Math.cos(angle) * radius, height, Math.sin(angle) * radius);
            Vec3 b = center.add(-Math.cos(angle) * radius, 2.0 - height, -Math.sin(angle) * radius);
            level.sendParticles(CYAN, a.x, a.y, a.z, 2, 0.05, 0.05, 0.05, 0);
            level.sendParticles(show == Show.AURORA ? AMBER : VIOLET, b.x, b.y, b.z, 2, 0.05, 0.05, 0.05, 0);
        }
    }

    private static KeyframeAnim pose(Show show) {
        int end = show.length;
        int center = end / 2;
        int offset = show == Show.PHASE ? 37 : show == Show.AURORA ? 64 : 48;
        return KeyframeAnim.of(end, false, 34)
                .rotation("head", 0, 0, 0, 0).rotation("head", 13, -17, -12, 0)
                .rotation("head", center, -27, 18, 5).rotation("head", end, 0, 0, 0)
                .rotation("body", 0, 0, 0, 0).rotation("body", 13, -12, -18, -8)
                .rotation("body", center, 12, 20, 6).rotation("body", end, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 13, -145, 21, -offset)
                .rotation("right_arm", center - 6, -100, 38, -32)
                .rotation("right_arm", center, -165, -22, -offset)
                .rotation("right_arm", end - 14, -89, 9, -55).rotation("right_arm", end, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 13, -145, -21, offset)
                .rotation("left_arm", center - 6, -112, -36, 24)
                .rotation("left_arm", center, -165, 29, offset)
                .rotation("left_arm", end - 14, -102, -24, 57).rotation("left_arm", end, 0, 0, 0);
    }
}
