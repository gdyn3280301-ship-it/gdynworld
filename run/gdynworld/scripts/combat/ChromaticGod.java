package combat;

import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Autonomy;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.CustomBeam;
import com.gaodynasty.gdynworld.api.script.CustomProj;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.Footing;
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
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** 炫彩之神及其战斗技能。 */
public class ChromaticGod extends NpcScript {
    private static final String SCRIPT = "server:combat/ChromaticGod";
    private static final String MATERIAL = "server:chromatic_god";
    private static final String FUNNEL = "server:chromatic_tornado";
    private static final String WARNING = "server:chromatic_tornado_warning";
    private static final String TRAIL = "server:chromatic_trail";
    private static final String STRIKE_FX = "server:chromatic_strike";
    private static final String STRIKE_HALO = "server:chromatic_strike_halo";
    private static final String PIERCE_LINE = "server:chromatic_pierce_line";
    private static final String PIERCE_RIBBON = "server:chromatic_pierce_ribbon";
    private static final String PIERCE_RING = "server:chromatic_pierce_ring";
    private static final String BEAM_FIELD = "server:chromatic_beam_field";
    private static final String RECOVERY_DOME = "server:chromatic_recovery_dome";
    private static final String AIR_IMPACT = "server:chromatic_air_impact";
    private static final String CRASH_WAVE = "server:chromatic_crash_wave";
    private static final String LANCE_SHAFT = "server:chromatic_lance_shaft";
    private static final String LANCE_RING = "server:chromatic_lance_ring";
    private static final String AVATAR_PORTAL = "server:chromatic_avatar_portal";
    private static final String AVATAR_ARC = "server:chromatic_avatar_arc";
    private static final String AIR_CURVE = "server:chromatic_air_curve";
    private static final String NEBULA_SCAN = "server:chromatic_nebula_scan";
    private static final ResourceLocation HEALTH = ResourceLocation.fromNamespaceAndPath("gdynworld", "chromatic_god_health");
    private static final ResourceLocation CAST = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/chromatic_god_tornado");
    private static final ResourceLocation STRIKE_CAST = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/chromatic_god_strike");
    private static final ResourceLocation PIERCE_CAST = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/chromatic_god_pierce");
    private static final ResourceLocation BEAM_CAST = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/chromatic_god_beams");
    private static final ResourceLocation RECOVERY_CAST = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/chromatic_god_recovery");
    private static final ResourceLocation DOME_RESISTANCE = ResourceLocation.fromNamespaceAndPath("gdynworld", "chromatic_recovery_knockback");
    private static final ResourceLocation AIR_CAST = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/chromatic_god_air_scatter");
    private static final ResourceLocation AIR_GRAVITY = ResourceLocation.fromNamespaceAndPath("gdynworld", "chromatic_air_scatter_gravity");
    private static final ResourceLocation CRASH_CAST = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/chromatic_god_crash");
    private static final ResourceLocation AVATAR_GRAVITY = ResourceLocation.fromNamespaceAndPath("gdynworld", "chromatic_avatar_gravity");
    private static final ResourceLocation NEBULA_CAST = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/chromatic_god_nebula");
    private static final double HEALTH_BONUS = 140;
    private static final double RANGE = 18;
    private static final double STRIKE_RANGE = 22;
    private static final double PIERCE_RANGE = 19;
    private static final double BEAM_RANGE = 26;
    private static final double AVATAR_RANGE = 44;
    private static final double NEBULA_RANGE = 25;
    private static final double RADIUS = 3.7;
    private static final double HEIGHT = 13.0;
    private static final double BASE_RADIUS_FRACTION = 0.58;
    private static final double BEND_LIMIT = 1.80;
    private static final int WINDUP = 18;
    private static final int TORNADO_CAST_TICKS = 28;
    private static final int BEAM_CAST_TICKS = 29;
    private static final int RECOVERY_CAST_TICKS = 38;
    private static final int VORTEX_TICKS = 112;
    private static final double DRIFT_SPEED = 0.18;
    private static final DustParticleOptions[] CRASH_DUST = {
            new DustParticleOptions(new Vector3f(0.48F, 0.79F, 1.0F), 1.12F),
            new DustParticleOptions(new Vector3f(0.79F, 0.55F, 0.99F), 1.16F),
            new DustParticleOptions(new Vector3f(1.0F, 0.73F, 0.45F), 1.13F)
    };
    private static final Map<GdynNpc, DomeGuard> DOME_GUARDS = new WeakHashMap<>();
    private static final Map<GdynNpc, ChromaticGod> HOSTS = new WeakHashMap<>();
    private static final Set<GdynNpc> CONTINUING_PIERCES = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<GdynNpc> AIR_ACTIONS = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private long material;
    private ServerBossEvent healthBar;

    @Override
    public void onAttach(GdynNpc npc) {
        HOSTS.put(npc, this);
        var health = npc.getAttribute(Attributes.MAX_HEALTH);
        if (health != null && health.getModifier(HEALTH) == null) {
            float previous = npc.getMaxHealth();
            health.addPermanentModifier(new AttributeModifier(HEALTH, HEALTH_BONUS, AttributeModifier.Operation.ADD_VALUE));
            npc.heal(npc.getMaxHealth() - previous);
        }
        material = ModelFx.apply(npc, MATERIAL, ModelFx.Mode.REPLACE, 0, 0xFFFFFF, 0);
        healthBar = new ServerBossEvent(Component.translatableWithFallback("boss.gdynworld.chromatic_god", "炫彩之神"),
                BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.NOTCHED_12);
        AnimationDefs.define(CAST, KeyframeAnim.of(TORNADO_CAST_TICKS, false, 36)
                .rotation("body", 0, 0, 0, 0).rotation("body", 13, 8, -27, -7)
                .rotation("body", 19, -12, 22, 6).rotation("body", TORNADO_CAST_TICKS, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 12, -58, 31, -73)
                .rotation("right_arm", 19, -162, 6, -17).rotation("right_arm", TORNADO_CAST_TICKS, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 12, -71, -38, 56)
                .rotation("left_arm", 19, -152, -12, 21).rotation("left_arm", TORNADO_CAST_TICKS, 0, 0, 0));
        AnimationDefs.define(STRIKE_CAST, KeyframeAnim.of(36, false, 37)
                .rotation("body", 0, 0, 0, 0).rotation("body", 10, -8, -26, 0)
                .rotation("body", 14, 8, 14, -4).rotation("body", 23, 13, -14, 6).rotation("body", 36, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 10, -76, 38, -67)
                .rotation("right_arm", 14, -116, 8, -12).rotation("right_arm", 20, -150, 12, -32)
                .rotation("right_arm", 24, -108, -12, -19).rotation("right_arm", 36, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 10, -96, -27, 68)
                .rotation("left_arm", 14, -149, -6, 42).rotation("left_arm", 20, -114, 6, 12)
                .rotation("left_arm", 24, -97, 14, 32).rotation("left_arm", 36, 0, 0, 0));
        AnimationDefs.define(PIERCE_CAST, KeyframeAnim.of(25, false, 39)
                .rotation("body", 0, 0, 0, 0).rotation("body", 3, 10, -24, 0)
                .rotation("body", 5, 33, 13, -6).rotation("body", 17, 23, 10, -5).rotation("body", 25, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 3, -46, 19, -32)
                .rotation("right_arm", 5, -122, 3, -9).rotation("right_arm", 17, -104, 8, -11).rotation("right_arm", 25, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 3, -56, -25, 25)
                .rotation("left_arm", 5, 28, -7, 12).rotation("left_arm", 17, 12, -5, 20).rotation("left_arm", 25, 0, 0, 0));
        AnimationDefs.define(BEAM_CAST, KeyframeAnim.of(BEAM_CAST_TICKS, false, 37)
                .rotation("body", 0, 0, 0, 0).rotation("body", 12, -13, 0, 0).rotation("body", 19, 7, 0, 0)
                .rotation("body", BEAM_CAST_TICKS, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 12, -150, 17, -35)
                .rotation("right_arm", 19, -107, 29, -68).rotation("right_arm", BEAM_CAST_TICKS, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 12, -150, -17, 35)
                .rotation("left_arm", 19, -107, -29, 68).rotation("left_arm", BEAM_CAST_TICKS, 0, 0, 0));
        AnimationDefs.define(RECOVERY_CAST, recoveryPose());
        AnimationDefs.define(AIR_CAST, KeyframeAnim.of(36, true, 40)
                .rotation("body", 0, -7, -8, 0).rotation("body", 18, -13, 10, -4).rotation("body", 36, -7, -8, 0)
                .rotation("right_arm", 0, -94, 21, -37).rotation("right_arm", 10, -157, 8, -21)
                .rotation("right_arm", 21, -113, 20, -68).rotation("right_arm", 36, -94, 21, -37)
                .rotation("left_arm", 0, -99, -16, 45).rotation("left_arm", 11, -111, -21, 69)
                .rotation("left_arm", 23, -154, -10, 18).rotation("left_arm", 36, -99, -16, 45)
                .rotation("right_leg", 0, -14, 13, 0).rotation("right_leg", 18, -24, 13, 0).rotation("right_leg", 36, -14, 13, 0)
                .rotation("left_leg", 0, -23, -13, 0).rotation("left_leg", 18, -15, -13, 0).rotation("left_leg", 36, -23, -13, 0));
        AnimationDefs.define(CRASH_CAST, KeyframeAnim.of(19, false, 44)
                .rotation("body", 0, 5, 0, 0).rotation("body", 6, 39, 0, 0).rotation("body", 19, 0, 0, 0)
                .rotation("right_arm", 0, -137, 14, -25).rotation("right_arm", 7, -23, 16, -26).rotation("right_arm", 19, 0, 0, 0)
                .rotation("left_arm", 0, -137, -14, 25).rotation("left_arm", 7, -23, -16, 26).rotation("left_arm", 19, 0, 0, 0));
        AnimationDefs.define(NEBULA_CAST, KeyframeAnim.of(28, true, 42)
                .rotation("right_arm", 0, -89, 14, -41).rotation("right_arm", 14, -106, 2, -26).rotation("right_arm", 28, -89, 14, -41)
                .rotation("left_arm", 0, -89, -14, 41).rotation("left_arm", 14, -106, -2, 26).rotation("left_arm", 28, -89, -14, 41));
    }

    @Override
    public void onDetach(GdynNpc npc) {
        HOSTS.remove(npc, this);
        clearVisuals(npc);
        var attachment = npc.attachments().find(SCRIPT);
        var health = npc.getAttribute(Attributes.MAX_HEALTH);
        if (health != null && (attachment == null || !attachment.on)) {
            health.removeModifier(HEALTH);
            npc.setHealth(Math.min(npc.getHealth(), npc.getMaxHealth()));
        }
    }

    @Before("die")
    public void endAppearance(GdynNpc npc, Args args) {
        clearVisuals(npc);
    }

    private void clearVisuals(GdynNpc npc) {
        if (material != 0) {
            ModelFx.remove(npc, material);
            material = 0;
        }
        if (healthBar != null) {
            healthBar.removeAllPlayers();
            healthBar = null;
        }
    }

    private void avatarAppearance(GdynNpc npc, boolean avatar) {
        if (material != 0) ModelFx.remove(npc, material);
        material = ModelFx.apply(npc, MATERIAL, ModelFx.Mode.REPLACE, 0, 0xFFFFFF, avatar ? 1 : 0);
    }

    @Update(interval = 10)
    public void updateHealthBar(GdynNpc npc) {
        if (healthBar == null || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)) {
            return;
        }
        healthBar.setProgress(npc.getHealth() / npc.getMaxHealth());
        for (ServerPlayer player : Set.copyOf(healthBar.getPlayers())) {
            if (player.isRemoved() || player.level() != level || player.distanceToSqr(npc) > 48 * 48) {
                healthBar.removePlayer(player);
            }
        }
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(npc) <= 48 * 48) {
                healthBar.addPlayer(player);
            }
        }
    }

    @Update(interval = 4)
    public void checkForCrash(GdynNpc npc) {
        if (npc.onGround() || AIR_ACTIONS.contains(npc) || Autonomy.obeying(npc) || !Autonomy.beats(12, Autonomy.busy(npc))) return;
        NpcTask crash = aerialCast(npc, skill(RainbowCrash.class), "ChromaticGod.RainbowCrash", true);
        if (crash != null) Autonomy.propose(npc, 12, crash);
    }

    @Around("tree:lordera:combat/utility")
    public Node addCombat(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original : selector
                .withTask(6.2, (actor, enemy) -> aerialCast(actor, skill(RainbowCrash.class), "ChromaticGod.RainbowCrash", true))
                .withTask(6.6, (actor, enemy) -> avatarCast(actor, enemy, true))
                .withTask(5.7, (actor, enemy) -> recoveryCast(actor))
                .withTask(5.2, (actor, enemy) -> combatCast(actor, enemy, skill(Tornado.class), "ChromaticGod.Tornado"))
                .withTask(5.05, (actor, enemy) -> combatCast(actor, enemy, skill(BeamField.class), "ChromaticGod.BeamField"))
                .withTask(4.97, (actor, enemy) -> avatarCast(actor, enemy, false))
                .withTask(4.94, (actor, enemy) -> combatCast(actor, enemy, skill(Nebula.class), "ChromaticGod.Nebula"))
                .withTask(4.9, (actor, enemy) -> combatCast(actor, enemy, skill(Pierce.class), "ChromaticGod.Pierce"))
                .withTask(4.74, (actor, enemy) -> aerialCast(actor, skill(AirScatter.class), "ChromaticGod.AirScatter", false))
                .withTask(4.6, (actor, enemy) -> combatCast(actor, enemy, skill(Strike.class), "ChromaticGod.Strike"));
    }

    private NpcTask avatarCast(GdynNpc npc, LivingEntity enemy, boolean surrounded) {
        var avatar = skill(Avatar.class);
        if (avatar == null || !avatar.isReady() || !npc.onGround() || !validTarget(npc, enemy, avatar.range())) return null;
        Vec3 destination = enemy.position();
        if (surrounded) {
            Vec3 away = Vec3.ZERO;
            int enemies = 0;
            for (LivingEntity nearby : npc.level().getEntitiesOfClass(LivingEntity.class, npc.getBoundingBox().inflate(10),
                    candidate -> candidate.isAlive() && candidate.distanceToSqr(npc) <= 100 && isOpponent(npc, candidate))) {
                away = away.add(npc.position().subtract(nearby.position()).multiply(1, 0, 1).normalize());
                enemies++;
            }
            if (enemies < 3) return null;
            if (away.lengthSqr() < 0.1) away = npc.position().subtract(enemy.position()).multiply(1, 0, 1);
            if (away.lengthSqr() < 0.1) away = Vec3.directionFromRotation(0, npc.getYRot());
            destination = npc.position().add(away.normalize().scale(avatar.range()));
        } else if (npc.distanceToSqr(enemy) < 7 * 7) {
            return null;
        }
        var at = new SkillTarget(TargetType.POINT, destination, null, null, null);
        return Effects.task(npc, "ChromaticGod.Avatar", at, true);
    }

    private static NpcTask aerialCast(GdynNpc npc, Skill<GdynNpc> skill, String id, boolean crash) {
        if (skill == null || !skill.isReady() || !(npc.level() instanceof ServerLevel level)) return null;
        if (crash ? crashGround(level, npc) == null : !npc.onGround()) return null;
        return Effects.task(npc, id, SkillTarget.none(npc.position()), true);
    }

    private NpcTask recoveryCast(GdynNpc npc) {
        var recovery = skill(Recovery.class);
        if (recovery == null || !recovery.isReady() || !npc.onGround() || npc.getHealth() >= npc.getMaxHealth() * 0.65F) {
            return null;
        }
        return Effects.task(npc, "ChromaticGod.Recovery", SkillTarget.none(npc.position()), true);
    }

    private static NpcTask combatCast(GdynNpc npc, LivingEntity enemy, Skill<GdynNpc> skill, String id) {
        if (skill == null || !skill.isReady() || !validTarget(npc, enemy, skill.range())) {
            return null;
        }
        return Effects.task(npc, id, new SkillTarget(TargetType.UNIT, enemy.position(), enemy, null, null), true);
    }

    @Effect(target = TargetType.UNIT, range = RANGE, walkTo = false, cooldown = 180,
            tags = "attack", color = 0xFFD18DFF, castFx = "")
    public static final class Tornado extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.enemyUnits("enemy").alive());
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new TornadoCast(target.entity(), range());
        }
    }

    @Effect(target = TargetType.UNIT, range = STRIKE_RANGE, walkTo = false, cooldown = 112,
            tags = "attack", color = 0xFF7FF9EB, castFx = "")
    public static final class Strike extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.enemyUnits("enemy").alive());
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new StrikeCast(target.entity(), range());
        }
    }

    @Effect(target = TargetType.UNIT, range = PIERCE_RANGE, walkTo = false, cooldown = 136,
            tags = "attack", color = 0xFFFBB5E5, castFx = "")
    public static final class Pierce extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.enemyUnits("enemy").alive());
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new PierceCast(target.entity(), range());
        }
    }

    @Effect(target = TargetType.UNIT, range = BEAM_RANGE, walkTo = false, cooldown = 165,
            tags = "attack", color = 0xFFD5DAFF, castFx = "")
    public static final class BeamField extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.enemyUnits("enemy").alive());
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new BeamFieldCast(target.entity(), range());
        }
    }

    @Effect(cooldown = 310, tags = "heal", color = 0xFFD6F6F0, castFx = "")
    public static final class Recovery extends Skill<GdynNpc> {
        @Override
        public NpcTask task(SkillTarget target) {
            return new RecoveryCast();
        }
    }

    @Effect(cooldown = 285, tags = "attack", color = 0xFFE6C6FC, castFx = "")
    public static final class AirScatter extends Skill<GdynNpc> {
        @Override
        public NpcTask task(SkillTarget target) {
            return new AirScatterCast();
        }
    }

    @Effect(cooldown = 150, tags = "attack", color = 0xFFFFBFE2, castFx = "")
    public static final class RainbowCrash extends Skill<GdynNpc> {
        @Override
        public NpcTask task(SkillTarget target) {
            return new CrashCast();
        }
    }

    @Effect(target = TargetType.UNIT, range = NEBULA_RANGE, walkTo = false, cooldown = 760,
            tags = "attack", color = 0xFFE9D5FF, castFx = "")
    public static final class Nebula extends Skill<GdynNpc> {
        @Override public SelectionSpec selection() { return SelectionSpec.root().then(Select.enemyUnits("enemy").alive()); }
        @Override public NpcTask task(SkillTarget target) { return new NebulaCast(target.entity(), range()); }
    }

    private static final class NebulaCast implements NpcTask {
        private static final int TICKS = 112;
        private final LivingEntity target;
        private final double range;
        private final NebulaRay mainRay = new NebulaRay(true, 0.69);
        private ServerLevel level;
        private float startYaw;
        private int animation;
        private int tick;

        NebulaCast(LivingEntity target, double range) {
            this.target = target;
            this.range = range;
        }

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel server) || !validTarget(npc, target, range)) return;
            level = server;
            startYaw = npc.getYRot();
            npc.getNavigation().stop();
            animation = NpcAnimation.play(npc, NEBULA_CAST, TICKS);
            if (animation == 0) return;
            new NebulaSwarm(level, npc, target, mainRay.lastHit).summon();
            npc.playSound(SoundEvents.BEACON_ACTIVATE, 1.25F, 0.69F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0 || !npc.isAlive() || npc.level() != level) return true;
            tick++;
            float yaw = startYaw + 720.0F * tick / TICKS;
            npc.setYRot(yaw);
            npc.setYBodyRot(yaw);
            npc.setYHeadRot(yaw);
            npc.setDeltaMovement(0, npc.getDeltaMovement().y, 0);
            Vec3 from = npc.position().add(0, npc.getBbHeight() * 0.76, 0);
            float pitch = (float) (Math.sin(tick * 0.14) * 8.0);
            mainRay.age = tick;
            mainRay.pulse(level, npc, from, Vec3.directionFromRotation(pitch, yaw), 16);
            if (tick % 24 == 0) npc.playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 0.60F, 0.74F + tick * 0.003F);
            return tick >= TICKS;
        }

        @Override public boolean succeeded() { return animation != 0; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }

        @Override
        public void stop(GdynNpc npc) {
            if (animation != 0) NpcAnimation.stop(npc, animation);
            if (tick < TICKS) mainRay.stop(level);
        }
    }

    private static final class NebulaSwarm {
        private static final int LIFETIME = NebulaCast.TICKS + 600;
        private static final int CLOUDS = 6;
        private static final double SCAN_RANGE = 12;
        private final List<StarCloud> stars = new ArrayList<>(CLOUDS);
        private final ServerLevel level;
        private final GdynNpc owner;
        private final LivingEntity initialTarget;
        private final Map<UUID, Long> lastHit;
        private Vec3 goal;
        private int age;

        NebulaSwarm(ServerLevel level, GdynNpc owner, LivingEntity target, Map<UUID, Long> lastHit) {
            this.level = level;
            this.owner = owner;
            initialTarget = target;
            this.lastHit = lastHit;
            goal = strikeAim(target);
        }

        void summon() {
            Vec3 center = owner.position();
            for (int i = 0; i < CLOUDS; i++) {
                double angle = i * Math.TAU / CLOUDS;
                for (int attempt = 0; attempt < 5; attempt++) {
                    double phase = angle + attempt * 0.14;
                    double radius = 7.5 + (i % 3) * 0.65;
                    Vec3 origin = center.add(Math.cos(phase) * radius,
                            5.5 + (i % 3) * 0.75 + attempt * 1.15, Math.sin(phase) * radius);
                    if (!clear(origin)) continue;
                    stars.add(new StarCloud(origin, i, lastHit));
                    break;
                }
            }
            if (!stars.isEmpty()) advance();
        }

        private void advance() {
            if (++age > LIFETIME || !owner.isAlive() || owner.isRemoved() || owner.level() != level) {
                for (StarCloud star : stars) star.ray.stop(level);
                return;
            }
            if (initialTarget.level() == level && initialTarget.isAlive() && isOpponent(owner, initialTarget)) {
                goal = strikeAim(initialTarget);
            }
            for (StarCloud star : stars) {
                refreshTarget(star);
                Vec3 focus = star.target == null ? goal : strikeAim(star.target);
                move(star, focus);
                NebulaRay ray = star.ray;
                ray.age = age;
                if (star.target == null || !nearbyEnemy(star.position, star.target) || age >= LIFETIME - 9) {
                    ray.visual(level, owner, star.position, star.position, false);
                    continue;
                }
                Vec3 direction = focus.subtract(star.position).normalize()
                        .yRot((float) (Math.sin(age * 0.15 + star.index) * 0.58))
                        .add(0, Math.sin(age * 0.12 + star.index * 0.76) * 0.15, 0);
                ray.pulse(level, owner, star.position, direction, SCAN_RANGE);
            }
            Gdyn.later(level, 1, this::advance);
        }

        private void refreshTarget(StarCloud star) {
            if (star.target != null && !nearbyEnemy(star.position, star.target)) star.target = null;
            if (star.target != null || age != 1 && (age + star.index) % 8 != 0) return;
            Vec3 at = star.position;
            if (nearbyEnemy(at, initialTarget)) {
                star.target = initialTarget;
                return;
            }
            double best = SCAN_RANGE * SCAN_RANGE;
            for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(SCAN_RANGE),
                    candidate -> nearbyEnemy(at, candidate))) {
                double distance = strikeAim(enemy).distanceToSqr(at);
                if (distance >= best) continue;
                best = distance;
                star.target = enemy;
            }
        }

        private boolean nearbyEnemy(Vec3 at, LivingEntity enemy) {
            return enemy.level() == level && enemy.isAlive() && !enemy.isSpectator()
                    && strikeAim(enemy).distanceToSqr(at) <= SCAN_RANGE * SCAN_RANGE && isOpponent(owner, enemy);
        }

        private void move(StarCloud star, Vec3 focus) {
            double phase = star.index * Math.TAU / CLOUDS + age * 0.025;
            Vec3 destination = focus.add(Math.cos(phase) * 3.5, 3.1 + Math.sin(phase * 2.0) * 0.65, Math.sin(phase) * 3.5);
            Vec3 delta = destination.subtract(star.position);
            Vec3 step = delta.lengthSqr() > 0.115 * 0.115 ? delta.normalize().scale(0.115) : delta;
            Vec3 next = star.position.add(step);
            if (!clear(next)) next = star.position.add(step.yRot(0.88F));
            if (clear(next)) star.position = next;
        }

        private boolean clear(Vec3 position) {
            BlockPos block = BlockPos.containing(position);
            return !level.isOutsideBuildHeight(block) && level.hasChunkAt(block) && level.getWorldBorder().isWithinBounds(block)
                    && level.noCollision(null, new AABB(position, position).inflate(0.32));
        }
    }

    private static final class StarCloud {
        private final int index;
        private final NebulaRay ray;
        private Vec3 position;
        private LivingEntity target;

        StarCloud(Vec3 position, int index, Map<UUID, Long> lastHit) {
            this.position = position;
            this.index = index;
            ray = new NebulaRay(false, index / 6.0, lastHit);
        }
    }

    private static final class NebulaRay extends CustomBeam {
        private final Map<UUID, Long> lastHit;
        private final boolean main;
        private final int hue;
        private int age;
        private Vec3 endpoint;
        private boolean struckBlock;
        private boolean previousBlock;
        private Vec3 previousFrom;
        private Vec3 previousTo;
        private long visible;

        NebulaRay(boolean main, double color) {
            this(main, color, new HashMap<>());
        }

        NebulaRay(boolean main, double color, Map<UUID, Long> lastHit) {
            this.main = main;
            this.lastHit = lastHit;
            hue = (int) Math.round(color * 255);
        }

        @Override
        protected boolean accepts(LivingEntity owner, LivingEntity victim) {
            return isOpponent((GdynNpc) owner, victim);
        }

        void pulse(ServerLevel level, GdynNpc owner, Vec3 from, Vec3 direction, double range) {
            endpoint = from;
            struckBlock = false;
            fire(level, owner, from, direction, range);
            visual(level, owner, from, endpoint, struckBlock);
        }

        @Override
        protected void draw(ServerLevel level, Vec3 from, Vec3 to) {
            endpoint = to;
        }

        @Override
        protected void onHitBlock(ServerLevel level, LivingEntity owner, BlockHitResult hit) {
            struckBlock = true;
            if ((age + hue) % 8 == 0) {
                Vec3 spark = hit.getLocation().add(Vec3.atLowerCornerOf(hit.getDirection().getNormal()).scale(0.08));
                level.sendParticles(ParticleTypes.END_ROD, spark.x, spark.y, spark.z, 3, 0.09, 0.09, 0.09, 0.018);
            }
        }

        void visual(ServerLevel level, GdynNpc owner, Vec3 from, Vec3 to, boolean block) {
            if (previousFrom != null && (age - 1) % 3 != 0) return;
            if (previousFrom == null) {
                previousFrom = from;
                previousTo = to;
                previousBlock = block;
            }
            int state = (age >> 8) | (previousBlock ? 4 : 0) | (block ? 8 : 0);
            int color = (main ? 255 : 160) << 24 | hue << 16 | (age & 255) << 8 | state;
            Shaders.Look look = Shaders.ground(18).ticks(main && age >= NebulaCast.TICKS ? 3 : 6).color(color);
            long next;
            if (main) {
                // 光束起点使用客户端逐帧插值后的 NPC 位置，端点只同步相对向量。
                look.y(owner.getBbHeight() * 0.76)
                        .param(1, pack(previousTo.subtract(previousFrom))).param(3, pack(to.subtract(from)));
                next = Shaders.on(owner, NEBULA_SCAN, look);
            } else {
                Vec3 base = Vec3.atLowerCornerOf(BlockPos.containing(from));
                look.param(0, packVector(previousFrom.subtract(base), 64)).param(1, pack(previousTo.subtract(base)))
                        .param(2, packVector(from.subtract(base), 64)).param(3, pack(to.subtract(base)));
                next = Shaders.at(level, base, NEBULA_SCAN, look);
            }
            stop(level);
            visible = next;
            previousFrom = from;
            previousTo = to;
            previousBlock = block;
        }

        private static int pack(Vec3 offset) {
            return packVector(offset, 7);
        }

        void stop(ServerLevel level) {
            if (visible == 0) return;
            Shaders.stop(level, visible);
            visible = 0;
        }

        @Override
        protected void onHitEntity(ServerLevel level, LivingEntity owner, LivingEntity victim) {
            long now = level.getGameTime();
            if (now - lastHit.getOrDefault(victim.getUUID(), now - 11) < 11) return;
            lastHit.put(victim.getUUID(), now);
            victim.hurt(owner.damageSources().indirectMagic(owner, owner), main ? 6 : 3);
        }
    }

    @Effect(target = TargetType.POINT, range = AVATAR_RANGE, walkTo = false, cooldown = 420,
            tags = "movement", color = 0xFFF3D3FF, castFx = "")
    public static final class Avatar extends Skill<GdynNpc> {
        @Override public SelectionSpec selection() { return SelectionSpec.root().then(Select.point("destination")); }
        @Override public NpcTask task(SkillTarget target) { return new AvatarCast(target.pos(), range()); }
    }

    private static final class AvatarCast implements NpcTask {
        private static final int FLIGHT_TICKS = 54;
        private final Vec3 destination;
        private final double range;
        private Vec3 start;
        private Vec3 forward;
        private double distance;
        private double rise;
        private double landingDelta;
        private ChromaticGod appearance;
        private long light;
        private int tick;
        private boolean moving;

        AvatarCast(Vec3 destination, double range) {
            this.destination = destination;
            this.range = range;
        }

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || !npc.onGround()) return;
            start = npc.position();
            Vec3 horizontal = destination.subtract(start).multiply(1, 0, 1);
            double desired = Math.min(range, horizontal.length());
            if (desired < 3.5) return;
            forward = horizontal.normalize();
            var gravity = npc.getAttribute(Attributes.GRAVITY);
            if (gravity == null || !plan(level, npc, desired)) return;

            npc.getNavigation().stop();
            gravity.addOrUpdateTransientModifier(new AttributeModifier(AVATAR_GRAVITY, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            AIR_ACTIONS.add(npc);
            appearance = HOSTS.get(npc);
            if (appearance != null) appearance.avatarAppearance(npc, true);
            moving = true;
            drawArc(level);
            light = Shaders.on(npc, STRIKE_HALO, Shaders.billboard(1.85).y(0.85).ticks(FLIGHT_TICKS).param(0, 0.63));
            new SkyPortal(level, npc, start).open();
            npc.playSound(SoundEvents.BEACON_ACTIVATE, 1.1F, 1.48F);
        }

        private boolean plan(ServerLevel level, GdynNpc npc, double desired) {
            for (int attempt = 0; attempt < 3; attempt++) {
                distance = desired * (1.0 - 0.16 * attempt);
                rise = Math.max(4.5, distance * 0.55) + 0.85 * attempt;
                Vec3 end = start.add(forward.scale(distance));
                if (!level.hasChunkAt(BlockPos.containing(end))) continue;
                Vec3 footing = Footing.snap(level, end);
                if (footing == null) continue;
                landingDelta = footing.y - start.y;
                boolean clear = true;
                for (int i = 1; i <= FLIGHT_TICKS; i++) {
                    Vec3 at = route(i / (double) FLIGHT_TICKS);
                    if (!level.hasChunkAt(BlockPos.containing(at)) || !level.getWorldBorder().isWithinBounds(BlockPos.containing(at))
                            || !level.noCollision(npc, npc.getBoundingBox().move(at.subtract(start)))) {
                        clear = false;
                        break;
                    }
                }
                if (clear) return true;
            }
            return false;
        }

        private Vec3 route(double progress) {
            double angle = progress * Math.PI;
            double along = 0.5 * (1.0 - Math.cos(angle));
            return start.add(forward.scale(distance * along)).add(0, landingDelta * along + rise * Math.sin(angle), 0);
        }

        private void drawArc(ServerLevel level) {
            Vec3 previous = route(0).add(0, 0.88, 0);
            for (int i = 1; i <= 26; i++) {
                Vec3 point = route(i / 26.0).add(0, 0.88, 0);
                Vec3 padding = point.subtract(previous).normalize().scale(0.15);
                Shaders.beam(level, previous.subtract(padding), point.add(padding), AVATAR_ARC,
                        Shaders.beam(2.35).ticks(64).param(0, (i - 1) / 26.0).param(1, i / 26.0));
                previous = point;
            }
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (!moving || !npc.isAlive()) return true;
            Vec3 step = route(++tick / (double) FLIGHT_TICKS).subtract(npc.position());
            npc.setDeltaMovement(Vec3.ZERO);
            npc.fallDistance = 0;
            npc.move(MoverType.SELF, step);
            npc.fallDistance = 0;
            npc.hasImpulse = true;
            return tick >= FLIGHT_TICKS || npc.position().distanceToSqr(route(tick / (double) FLIGHT_TICKS)) > 0.75;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (!moving) return;
            AIR_ACTIONS.remove(npc);
            var gravity = npc.getAttribute(Attributes.GRAVITY);
            if (gravity != null) gravity.removeModifier(AVATAR_GRAVITY);
            if (appearance != null && HOSTS.get(npc) == appearance && npc.isAlive()) appearance.avatarAppearance(npc, false);
            if (npc.level() instanceof ServerLevel level && light != 0) Shaders.stop(level, light);
            if (npc.isAlive()) npc.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.92F, 1.58F);
        }

        @Override public boolean succeeded() { return moving; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.MOVING; }
    }

    private static final class SkyPortal {
        private static final int TICKS = 170;
        private static final double RADIUS = 15;
        private final ServerLevel level;
        private final Vec3 start;
        private final GdynNpc caster;
        private final Set<UUID> used = new HashSet<>();
        private final Map<UUID, Integer> retry = new HashMap<>();
        private boolean casterLeft;

        SkyPortal(ServerLevel level, GdynNpc caster, Vec3 start) {
            this.level = level;
            this.start = start;
            this.caster = caster;
        }

        void open() {
            Shaders.at(level, start, AVATAR_PORTAL, Shaders.ground(RADIUS * 1.10).y(0.24).ticks(TICKS).param(0, RADIUS));
            Gdyn.later(level, 12, () -> scan(12));
        }

        private void scan(int age) {
            if (age >= TICKS || !level.hasChunkAt(BlockPos.containing(start))) return;
            // 门是铺在起飞点附近的水平圆盘，只接收靠近门面的单位。
            double t = Math.min(1, age / (TICKS * 0.52));
            double radius = 1.4 + (RADIUS - 1.4) * (t * t * (3 - 2 * t));
            Vec3 center = start.add(0, 0.26, 0);
            AABB bounds = new AABB(center, center).inflate(radius, 0.94, radius);
            if (!AIR_ACTIONS.contains(caster) && (caster.level() != level
                    || caster.position().subtract(center).horizontalDistanceSqr() > RADIUS * RADIUS)) casterLeft = true;
            for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, bounds,
                    candidate -> candidate.isAlive() && !candidate.isSpectator() && !candidate.isPassenger()
                            && (candidate != caster || casterLeft && !AIR_ACTIONS.contains(caster))
                            && !used.contains(candidate.getUUID()) && retry.getOrDefault(candidate.getUUID(), 0) <= age)) {
                Vec3 delta = entity.position().subtract(center);
                if (Math.abs(delta.y) > 0.80 || delta.horizontalDistanceSqr() > radius * radius * 0.89) continue;
                Vec3 landing = randomSky(entity);
                if (landing == null) {
                    retry.put(entity.getUUID(), age + 20);
                    continue;
                }
                used.add(entity.getUUID());
                retry.remove(entity.getUUID());
                Shaders.at(level, entity.position().add(0, 0.70, 0), AIR_IMPACT, Shaders.billboard(1.30).ticks(12).param(0, 0.64));
                entity.teleportTo(landing.x, landing.y, landing.z);
                entity.setDeltaMovement(Vec3.ZERO);
                entity.fallDistance = 0;
                entity.hurtMarked = true;
                Shaders.at(level, landing.add(0, 0.70, 0), AIR_IMPACT, Shaders.billboard(1.5).ticks(15).param(0, 0.79));
                entity.playSound(SoundEvents.ENDERMAN_TELEPORT, 0.92F, 1.44F);
            }
            Gdyn.later(level, 3, () -> scan(age + 3));
        }

        private Vec3 randomSky(LivingEntity entity) {
            for (int attempt = 0; attempt < 10; attempt++) {
                double angle = level.random.nextDouble() * Math.TAU;
                double radius = 10 + level.random.nextDouble() * 17;
                BlockPos column = BlockPos.containing(start.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
                if (!level.hasChunkAt(column) || !level.getWorldBorder().isWithinBounds(column)) continue;
                int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
                double y = Math.min(level.getMaxBuildHeight() - 3, Math.max(start.y + 10, surface + 13) + level.random.nextInt(7));
                if (y < surface + 8) continue;
                Vec3 at = new Vec3(column.getX() + 0.5, y, column.getZ() + 0.5);
                if (level.noCollision(entity, entity.getBoundingBox().move(at.subtract(entity.position())))) return at;
            }
            return null;
        }
    }

    private static Vec3 crashGround(ServerLevel level, GdynNpc npc) {
        if (npc.onGround() || npc.isPassenger() || npc.isInWater() || npc.isInLava()) return null;
        Vec3 feet = npc.position().add(0, 0.05, 0);
        var hit = level.clip(new ClipContext(feet, feet.add(0, -22, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc));
        return hit.getType() == HitResult.Type.BLOCK && feet.y - hit.getLocation().y >= 1.55 ? hit.getLocation() : null;
    }

    private static final class CrashCast implements NpcTask {
        private int animation;
        private int tick;
        private boolean landed;

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || crashGround(level, npc) == null) return;
            npc.getNavigation().stop();
            AIR_ACTIONS.add(npc);
            animation = NpcAnimation.play(npc, CRASH_CAST, 19);
            npc.playSound(SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.15F, 0.67F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0 || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)) return true;
            if (++tick > 17) return true;
            npc.setDeltaMovement(Vec3.ZERO);
            npc.fallDistance = 0;
            npc.move(MoverType.SELF, new Vec3(0, -Math.min(2.85, 0.95 + tick * 0.34), 0));
            npc.fallDistance = 0;
            npc.hasImpulse = true;
            if (!npc.onGround()) return false;
            landed = true;
            new CrashWave(level, npc).start();
            return true;
        }

        @Override public void stop(GdynNpc npc) {
            if (animation != 0) {
                AIR_ACTIONS.remove(npc);
                if (!landed) NpcAnimation.stop(npc, animation);
            }
        }
        @Override public boolean succeeded() { return landed; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static final class CrashWave {
        private static final double REACH = 8.5;
        private static final int TICKS = 24;
        private final ServerLevel level;
        private final GdynNpc owner;
        private final Vec3 center;
        private final Set<UUID> hit = new HashSet<>();

        CrashWave(ServerLevel level, GdynNpc owner) {
            this.level = level;
            this.owner = owner;
            center = owner.position();
        }

        void start() {
            Shaders.at(level, center, CRASH_WAVE, Shaders.ground(REACH + 0.85).y(0.11).ticks(TICKS).param(0, REACH / (REACH + 0.85)));
            Shaders.at(level, center.add(0, 0.72, 0), STRIKE_FX, Shaders.billboard(3.8).ticks(12).param(0, 2).param(1, 0.73));
            for (DustParticleOptions dust : CRASH_DUST) {
                level.sendParticles(dust, center.x, center.y + 0.24, center.z, 28, 0.90, 0.30, 0.90, 0.19);
            }
            owner.playSound(SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.8F, 0.43F);
            owner.playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.35F, 0.80F);
            spread(0);
        }

        private void spread(int age) {
            if (owner.level() != level) return;
            double t = Math.min(1, (double) age / 20);
            double radius = REACH * (1 - (1 - t) * (1 - t));
            AABB area = new AABB(center, center).inflate(radius + 0.60, 2.0, radius + 0.60);
            for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, area,
                    candidate -> !hit.contains(candidate.getUUID()) && isOpponent(owner, candidate))) {
                Vec3 delta = enemy.position().subtract(center).multiply(1, 0, 1);
                if (delta.lengthSqr() > (radius + 0.55) * (radius + 0.55)
                        || level.clip(new ClipContext(center.add(0, 0.85, 0), strikeAim(enemy), ClipContext.Block.COLLIDER,
                                ClipContext.Fluid.NONE, owner)).getType() != HitResult.Type.MISS) continue;
                hit.add(enemy.getUUID());
                float health = enemy.getHealth();
                if (enemy.hurt(owner.damageSources().indirectMagic(owner, owner), 15)) {
                    if (enemy.isAlive() && enemy.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) < 1) {
                        Vec3 push = delta.normalize().scale(0.29);
                        enemy.push(push.x, 0.10, push.z);
                        enemy.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 32, 0, false, true, false));
                        enemy.hurtMarked = true;
                    }
                    float drained = Math.max(0, health - enemy.getHealth());
                    if (drained > 0) {
                        Vec3 contact = strikeAim(enemy);
                        Gdyn.later(level, 5, () -> new ReturningLife(level, owner, drained)
                                .launch(enemy.level() == level && enemy.isAlive() ? strikeAim(enemy) : contact));
                    }
                }
            }
            if (age > 0 && age % 4 == 0) {
                for (int i = 0; i < 12; i++) {
                    double a = i * Math.TAU / 12 + age * 0.065;
                    Vec3 at = center.add(Math.cos(a) * radius, 0.36, Math.sin(a) * radius);
                    level.sendParticles(CRASH_DUST[i % CRASH_DUST.length], at.x, at.y, at.z, 3, 0.21, 0.14, 0.21, 0.15);
                }
            }
            if (age < 20) Gdyn.later(level, 2, () -> spread(age + 2));
        }
    }

    private static final class ReturningLife {
        private final ServerLevel level;
        private final GdynNpc receiver;
        private final float health;
        private AreaEffectCloud orb;
        private long glow;
        private int age;

        ReturningLife(ServerLevel level, GdynNpc receiver, float health) {
            this.level = level;
            this.receiver = receiver;
            this.health = health;
        }

        void launch(Vec3 origin) {
            if (!receiver.isAlive() || receiver.level() != level) return;
            orb = new AreaEffectCloud(level, origin.x, origin.y + 0.22, origin.z);
            orb.setRadius(0.5F);
            orb.setWaitTime(0);
            orb.setDuration(56);
            orb.setParticle(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.AIR.defaultBlockState()));
            if (level.addFreshEntity(orb)) Gdyn.later(level, 1, this::tick);
        }

        private void tick() {
            if (orb.isRemoved() || !receiver.isAlive() || receiver.level() != level || age >= 52) {
                finish();
                return;
            }
            if (age == 0) {
                double size = 0.59 + Math.min(0.36, health * 0.022);
                glow = Shaders.on(orb, STRIKE_FX, Shaders.billboard(size).ticks(54).param(0, 1).param(1, 0.43));
            }
            age++;
            Vec3 goal = strikeAim(receiver);
            Vec3 delta = goal.subtract(orb.position());
            double remaining = delta.length();
            if (remaining < 0.68) {
                if (age < 3) {
                    Gdyn.later(level, 1, this::tick);
                    return;
                }
                receiver.heal(health);
                Shaders.at(level, goal, AIR_IMPACT, Shaders.billboard(1.28).ticks(12).param(0, 0.46));
                receiver.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.68F, 1.73F);
                finish();
                return;
            }
            Vec3 direction = delta.scale(1.0 / remaining);
            Vec3 side = new Vec3(-direction.z, 0, direction.x);
            double speed = Math.min(remaining, Math.min(1.72, 0.39 + age * 0.115));
            Vec3 from = orb.position();
            Vec3 next = from.add(direction.scale(speed)).add(side.scale(Math.sin(age * 0.60) * 0.12 * Math.min(1, remaining)));
            if (!level.hasChunkAt(BlockPos.containing(next))) {
                finish();
                return;
            }
            orb.setPos(next.x, next.y, next.z);
            orb.hasImpulse = true;
            if (age % 4 == 0) level.sendParticles(CRASH_DUST[0], from.x, from.y, from.z, 3, 0.10, 0.10, 0.10, 0.04);
            Gdyn.later(level, 1, this::tick);
        }

        private void finish() {
            if (glow != 0) Shaders.stop(level, glow);
            orb.discard();
        }
    }

    @After(value = "doHurtTarget", params = Entity.class)
    public boolean lanceOnMelee(GdynNpc npc, Args args, boolean hit) {
        if (!hit || !(npc.level() instanceof ServerLevel level) || !(args.get(0) instanceof LivingEntity victim)
                || victim.level() != level) return hit;
        Vec3 from = npc.position().add(0, npc.getBbHeight() * 0.65, 0);
        Vec3 direction = strikeAim(victim).subtract(from).normalize();
        if (direction.lengthSqr() < 0.001) direction = Vec3.directionFromRotation(0, npc.getYRot());
        Vec3 end = from.add(direction.scale(10));
        Vec3 to = level.clip(new ClipContext(from, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc)).getLocation();
        double length = to.distanceTo(from);
        if (length >= 0.16) {
            Shaders.beam(level, from, to, LANCE_SHAFT, Shaders.beam(0.98).ticks(23));
            int rings = Math.max(2, Math.min(6, (int) Math.ceil(length / 2.4)));
            for (int i = 0; i < rings; i++) {
                double step = (i + 0.68) / (rings + 0.36);
                Shaders.at(level, from.lerp(to, step), LANCE_RING, Shaders.ground(3.70).ticks(25)
                        .param(0, direction.x).param(1, direction.y).param(2, direction.z).param(3, step));
            }
        }
        if (victim.isAlive()) {
            Vec3 horizontal = direction.multiply(1, 0, 1).normalize();
            double knockback = 1 - Math.min(1, victim.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
            victim.push(horizontal.x * 3.35 * knockback, 1.25 * knockback, horizontal.z * 3.35 * knockback);
            victim.hurtMarked = true;
            Shaders.at(level, strikeAim(victim), AIR_IMPACT, Shaders.billboard(1.9).ticks(16).param(0, 0.69));
        }
        npc.playSound(SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 0.94F, 1.46F);
        return hit;
    }

    private static boolean isOpponent(GdynNpc npc, LivingEntity enemy) {
        return enemy instanceof GdynNpc && Fight.isEnemy(npc, enemy);
    }

    private static boolean validTarget(GdynNpc npc, LivingEntity enemy, double range) {
        return enemy != null && npc.level() == enemy.level() && isOpponent(npc, enemy)
                && npc.distanceToSqr(enemy) <= range * range && npc.hasLineOfSight(enemy);
    }

    private static final class AirScatterCast implements NpcTask {
        private static final int LIFETIME = 176;
        private static final int ASCENT = 15;
        private static final int SPOKES = 12;
        private static final int MAX_SHOTS = 36;
        private static final double[] HEIGHTS = {-0.24, 0.0, 0.24};
        private static final double[] SPEEDS = {0.83, 0.66, 0.51};
        private final List<AirSeed> shots = new ArrayList<>(MAX_SHOTS);
        private List<LivingEntity> targets = List.of();
        private Vec3 launchCenter;
        private double orientation;
        private double launchY;
        private int tick;
        private int animation;
        private int projectileTick;
        private long ring;
        private boolean fired;
        private boolean hovering;
        private NpcTask crash;

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel) || !npc.onGround()) return;
            var gravity = npc.getAttribute(Attributes.GRAVITY);
            if (gravity == null) return;
            gravity.addOrUpdateTransientModifier(new AttributeModifier(AIR_GRAVITY, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            hovering = true;
            AIR_ACTIONS.add(npc);
            launchY = npc.getY();
            orientation = npc.getRandom().nextDouble();
            npc.getNavigation().stop();
            animation = NpcAnimation.play(npc, AIR_CAST, LIFETIME);
            ring = Shaders.on(npc, STRIKE_FX, Shaders.ground(2.05).y(0.72).ticks(LIFETIME).param(1, 0.72).color(0xACFFFFFF));
            npc.playSound(SoundEvents.BEACON_ACTIVATE, 1.1F, 1.08F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0 || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)) return true;
            if (crash != null) return crash.tick(npc);
            tick++;
            npc.setDeltaMovement(Vec3.ZERO);
            if (tick <= ASCENT) {
                npc.move(MoverType.SELF, new Vec3(0, 0.31, 0));
                npc.hasImpulse = true;
                return false;
            }
            if (npc.getY() < launchY + 0.80) return true;
            if (tick >= LIFETIME) {
                endAir(level, npc, false);
                if (crashGround(level, npc) != null) {
                    crash = Effects.task(npc, "ChromaticGod.RainbowCrash", SkillTarget.none(npc.position()), true);
                }
                if (crash == null) return true;
                crash.start(npc);
                return false;
            }
            int firingTick = tick - ASCENT - 1;
            if (firingTick % 2 == 0) shoot(level, npc, firingTick / 2);
            return false;
        }

        private void shoot(ServerLevel level, GdynNpc npc, int round) {
            boolean first = shots.isEmpty();
            launchCenter = npc.position().add(0, npc.getBbHeight() * 0.56, 0);
            var random = npc.getRandom();
            for (int i = 0; i < HEIGHTS.length && shots.size() < MAX_SHOTS; i++) {
                int layer = (i + round) % HEIGHTS.length;
                int spoke = (round * 5 + layer * 3) % SPOKES;
                double yaw = Math.TAU * (orientation + (double) spoke / SPOKES)
                        + Math.toRadians(random.nextDouble() * 24.0 - 12.0);
                double pitch = Math.toRadians(random.nextDouble() * 12.0 - 6.0);
                Vec3 radial = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
                Vec3 heading = radial.scale(Math.cos(pitch)).add(0, Math.sin(pitch), 0);
                Vec3 start = launchCenter.add(radial.scale(0.16)).add(0, HEIGHTS[layer], 0);
                shots.add(new AirSeed(npc, start, heading, SPEEDS[layer], layer));
                fired = true;
            }
            if (first && !shots.isEmpty()) {
                projectileTick = 0;
                Gdyn.later(level, 1, () -> tickShots(level, npc));
            }
            if (round % 6 == 0) npc.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.65F, 1.48F);
        }

        private void tickShots(ServerLevel level, GdynNpc npc) {
            if (projectileTick++ % 8 == 0) {
                targets = level.getEntitiesOfClass(LivingEntity.class, new AABB(launchCenter, launchCenter).inflate(26),
                        enemy -> enemy != npc && isOpponent(npc, enemy));
            }
            shots.removeIf(seed -> seed.advance(level, targets));
            if (!shots.isEmpty()) Gdyn.later(level, 1, () -> tickShots(level, npc));
        }

        private void endAir(ServerLevel level, GdynNpc npc, boolean early) {
            if (!hovering) return;
            hovering = false;
            AIR_ACTIONS.remove(npc);
            var gravity = npc.getAttribute(Attributes.GRAVITY);
            if (gravity != null) gravity.removeModifier(AIR_GRAVITY);
            NpcAnimation.stop(npc, animation);
            if (early) Shaders.stop(level, ring);
        }

        @Override
        public void stop(GdynNpc npc) {
            if (animation == 0) return;
            if (npc.level() instanceof ServerLevel level) endAir(level, npc, tick < LIFETIME);
            if (crash != null) crash.stop(npc);
        }

        @Override public boolean succeeded() { return fired; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static final class AirSeed {
        private static final int ARM_TICKS = 6;
        private static final int FLIGHT_TICKS = 76;
        // 半径由亮核的外观决定。外侧柔光不计入接触范围。
        private static final double[] RADII = {0.09, 0.21, 0.41};
        private static final int[] COLORS = {0x808FDDFF, 0xACDDB3FF, 0xE0FFD7A0};
        private final GdynNpc owner;
        private final int size;
        private final double speed;
        private final OrbTrace trace;
        private Vec3 heading;
        private Vec3 position;
        private LivingEntity target;
        private int age;

        AirSeed(GdynNpc owner, Vec3 start, Vec3 heading, double speed, int size) {
            this.owner = owner;
            this.heading = heading;
            this.speed = speed;
            this.size = size;
            position = start;
            trace = new OrbTrace(start, COLORS[size], 32);
        }

        boolean advance(ServerLevel level, List<LivingEntity> candidates) {
            Vec3 from = position;
            age++;
            if (age >= ARM_TICKS) {
                if ((target == null || target.level() != level || !isOpponent(owner, target)) && (age - ARM_TICKS) % 8 == 0) {
                    target = pickTarget(level, from, candidates);
                }
                if (target != null && target.level() == level && isOpponent(owner, target)) {
                    Vec3 desired = strikeAim(target).add(target.getDeltaMovement().scale(1.05)).subtract(from).normalize();
                    heading = heading.lerp(desired, 0.18 + size * 0.042).normalize();
                }
            }
            Vec3 next = from.add(heading.scale(speed));
            if (!level.hasChunkAt(BlockPos.containing(next)) || !level.getWorldBorder().isWithinBounds(BlockPos.containing(next))) {
                trace.sample(from);
                trace.finish(level, age);
                return true;
            }
            SeedHit hit = collide(level, from, next);
            position = hit == null ? next : hit.position();
            trace.sample(position);
            if (hit != null) {
                if (hit.entity() != null && owner.level() == level && isOpponent(owner, hit.entity())) {
                    hit.entity().hurt(owner.damageSources().indirectMagic(owner, owner), 1.6F + 0.75F * size);
                }
                finishFlight(level, hit.position());
                return true;
            }
            if (age >= FLIGHT_TICKS) {
                finishFlight(level, null);
                return true;
            }
            if (age % 2 == 0) trace.draw(level, false);
            return false;
        }

        private SeedHit collide(ServerLevel level, Vec3 from, Vec3 to) {
            double radius = RADII[size];
            AABB sweep = new AABB(from, to).inflate(radius);
            SeedHit hit = null;
            double closest = Double.POSITIVE_INFINITY;
            for (var shape : level.getBlockCollisions(null, sweep)) {
                for (AABB box : shape.toAabbs()) {
                    Vec3 point = firstContact(box.inflate(radius), from, to);
                    if (point == null) continue;
                    double distance = from.distanceToSqr(point);
                    if (distance < closest) {
                        closest = distance;
                        hit = new SeedHit(point, null);
                    }
                }
            }
            for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, sweep,
                    candidate -> candidate != owner && candidate.isAlive() && !candidate.isSpectator())) {
                Vec3 point = firstContact(entity.getBoundingBox().inflate(radius), from, to);
                if (point == null) continue;
                double distance = from.distanceToSqr(point);
                if (distance < closest) {
                    closest = distance;
                    hit = new SeedHit(point, entity);
                }
            }
            return hit;
        }

        private static Vec3 firstContact(AABB box, Vec3 from, Vec3 to) {
            return box.contains(from) ? from : box.clip(from, to).orElse(null);
        }

        private LivingEntity pickTarget(ServerLevel level, Vec3 at, List<LivingEntity> candidates) {
            LivingEntity nearest = null;
            LivingEntity forward = null;
            double best = 17 * 17;
            double facingBest = best;
            for (LivingEntity enemy : candidates) {
                if (enemy.level() != level || !isOpponent(owner, enemy)) continue;
                Vec3 delta = enemy.position().subtract(at);
                double distance = delta.lengthSqr();
                if (distance < best) {
                    best = distance;
                    nearest = enemy;
                }
                if (distance < facingBest && heading.dot(delta) > 0) {
                    facingBest = distance;
                    forward = enemy;
                }
            }
            return forward == null ? nearest : forward;
        }

        private void finishFlight(ServerLevel level, Vec3 impact) {
            trace.finish(level, age);
            if (impact != null) Gdyn.later(level, OrbTrace.PLAYBACK_DELAY + age % 2, () -> bloom(level, impact));
        }

        private void bloom(ServerLevel level, Vec3 at) {
            Shaders.at(level, at, AIR_IMPACT, Shaders.billboard(0.53 + size * 0.33).ticks(13).param(0, 0.52 + size * 0.145));
        }
    }

    private static final class OrbTrace {
        // 两刻的轨迹，加两刻等候下一份网络样本的余量。
        private static final int PLAYBACK_DELAY = 4;
        private final Vec3[] points = new Vec3[5];
        private final int color;
        private final int precision;

        OrbTrace(Vec3 start, int color, int precision) {
            this.color = color;
            this.precision = precision;
            java.util.Arrays.fill(points, quantize(start));
        }

        void sample(Vec3 point) {
            System.arraycopy(points, 0, points, 1, points.length - 1);
            points[0] = quantize(point);
        }

        private Vec3 quantize(Vec3 point) {
            return new Vec3(Math.round(point.x * precision) / (double) precision,
                    Math.round(point.y * precision) / (double) precision, Math.round(point.z * precision) / (double) precision);
        }

        void finish(ServerLevel level, int age) {
            if (age % 2 == 0) {
                draw(level, true);
            } else {
                Gdyn.later(level, 1, () -> {
                    sample(points[0]);
                    draw(level, true);
                });
            }
        }

        void draw(ServerLevel level, boolean last) {
            Vec3 current = points[0];
            // 用四个参数的符号位传输采样刻；偏移本身仍保留全部 24 位。
            int sampleTick = (int) (level.getGameTime() & 15);
            var look = Shaders.ground(8).ticks(last ? 7 : 5).color(color | (last ? 1 << 24 : 0));
            for (int i = 0; i < 4; i++) {
                int packed = packVector(points[i + 1].subtract(current), precision) + 1;
                look.param(i, (sampleTick & (1 << i)) == 0 ? packed : -packed);
            }
            // 相邻实例由着色器按游戏时间交接，提前收到的实例也会等到自己的播放区间。
            Shaders.at(level, current, AIR_CURVE, look);
        }
    }

    private static int packVector(Vec3 offset, int precision) {
        return signedByte(offset.x, precision) | signedByte(offset.y, precision) << 8 | signedByte(offset.z, precision) << 16;
    }

    private static int signedByte(double coordinate, int precision) {
        return (int) Math.clamp(Math.round(coordinate * precision) + 128, 0, 255);
    }

    private record SeedHit(Vec3 position, LivingEntity entity) {}

    private static KeyframeAnim recoveryPose() {
        KeyframeAnim pose = KeyframeAnim.of(RECOVERY_CAST_TICKS, false, 41)
                .position("body", 0, 0, 0, 0).position("body", 9, 0, -5, 0)
                .position("body", 30, 0, -5, 0).position("body", RECOVERY_CAST_TICKS, 0, 0, 0)
                .position("head", 0, 0, 0, 0).position("head", 9, 0, -5, 0)
                .position("head", 30, 0, -5, 0).position("head", RECOVERY_CAST_TICKS, 0, 0, 0)
                .rotation("head", 0, 0, 0, 0).rotation("head", 9, 17, 0, 0)
                .rotation("head", 30, 13, 0, 0).rotation("head", RECOVERY_CAST_TICKS, 0, 0, 0);
        for (String side : List.of("right", "left")) {
            int sign = side.equals("right") ? 1 : -1;
            String arm = side + "_arm";
            String leg = side + "_leg";
            pose.position(arm, 0, 0, 0, 0).position(arm, 9, 0, -5, 0)
                    .position(arm, 30, 0, -5, 0).position(arm, RECOVERY_CAST_TICKS, 0, 0, 0)
                    .rotation(arm, 0, 0, 0, 0).rotation(arm, 9, -43, sign * 12, -sign * 15)
                    .rotation(arm, 30, -37, sign * 12, -sign * 15).rotation(arm, RECOVERY_CAST_TICKS, 0, 0, 0)
                    .position(leg, 0, 0, 0, 0).position(leg, 9, 0, -5, 0)
                    .position(leg, 30, 0, -5, 0).position(leg, RECOVERY_CAST_TICKS, 0, 0, 0)
                    .rotation(leg, 0, 0, 0, 0).rotation(leg, 9, -86, sign * 15, 0)
                    .rotation(leg, 30, -86, sign * 15, 0).rotation(leg, RECOVERY_CAST_TICKS, 0, 0, 0);
        }
        return pose;
    }

    private static final class RecoveryCast implements NpcTask {
        private int animation;
        private int tick;

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || !npc.onGround()) {
                return;
            }
            npc.getNavigation().stop();
            animation = NpcAnimation.play(npc, RECOVERY_CAST, RECOVERY_CAST_TICKS);
            new RecoveryDome(level, npc).place();
            npc.playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.15F, 0.67F);
        }

        @Override public boolean tick(GdynNpc npc) { return animation == 0 || !npc.isAlive() || ++tick >= RECOVERY_CAST_TICKS; }
        @Override public boolean succeeded() { return animation != 0; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
        @Override public String phase() { return "phase.gdynworld.chromatic_recovery"; }

        @Override
        public void stop(GdynNpc npc) {
            if (animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
        }
    }

    private static final class DomeGuard {
        private int domes;
        private long nextHeal;

        private static void changeKnockback(GdynNpc npc, boolean enabled) {
            for (var key : List.of(Attributes.KNOCKBACK_RESISTANCE, Attributes.EXPLOSION_KNOCKBACK_RESISTANCE)) {
                var value = npc.getAttribute(key);
                if (value == null) continue;
                if (enabled) value.addOrUpdateTransientModifier(new AttributeModifier(DOME_RESISTANCE, 0.65,
                        AttributeModifier.Operation.ADD_VALUE));
                else value.removeModifier(DOME_RESISTANCE);
            }
        }
    }

    private static final class RecoveryDome {
        private static final double RADIUS = 4.15;
        private static final int LIFETIME = 160;
        private static final int PULSE_INTERVAL = 5;
        private final ServerLevel level;
        private final Vec3 center;
        private final String side;
        private final UUID caster;
        private final long expires;
        private final AABB area;
        private final Set<GdynNpc> inside = new HashSet<>();

        RecoveryDome(ServerLevel level, GdynNpc npc) {
            this.level = level;
            center = npc.position();
            side = npc.ownerKey();
            caster = npc.getUUID();
            expires = level.getGameTime() + LIFETIME;
            area = new AABB(center.x - RADIUS, center.y - 0.6, center.z - RADIUS,
                    center.x + RADIUS, center.y + RADIUS, center.z + RADIUS);
        }

        private void place() {
            double bounds = RADIUS + 0.40;
            Shaders.at(level, center, RECOVERY_DOME, Shaders.ground(bounds).y(RADIUS * 0.5).ticks(LIFETIME)
                    .param(0, RADIUS).param(3, bounds));
            pulse();
        }

        private void pulse() {
            long now = level.getGameTime();
            if (now >= expires) {
                inside.forEach(RecoveryDome::leave);
                inside.clear();
                return;
            }
            var factions = Factions.get(level.getServer());
            var present = new HashSet<>(level.getEntitiesOfClass(GdynNpc.class, area,
                    npc -> npc.isAlive() && (npc.getUUID().equals(caster) || factions.relation(side, npc.ownerKey()).friendly())
                            && npc.getBoundingBox().getCenter().y >= center.y
                            && center.distanceToSqr(npc.getBoundingBox().getCenter()) <= RADIUS * RADIUS));
            inside.removeIf(npc -> {
                if (present.contains(npc)) return false;
                leave(npc);
                return true;
            });
            for (GdynNpc npc : present) {
                DomeGuard guard = DOME_GUARDS.computeIfAbsent(npc, ignored -> new DomeGuard());
                if (inside.add(npc) && guard.domes++ == 0) {
                    DomeGuard.changeKnockback(npc, true);
                }
                npc.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 8, 0, false, false, false));
                if (now >= guard.nextHeal) {
                    npc.heal(2.0F);
                    guard.nextHeal = now + 10;
                }
            }
            Gdyn.later(level, PULSE_INTERVAL, this::pulse);
        }

        private static void leave(GdynNpc npc) {
            DomeGuard guard = DOME_GUARDS.get(npc);
            if (guard != null && --guard.domes == 0) {
                DOME_GUARDS.remove(npc);
                DomeGuard.changeKnockback(npc, false);
            }
        }
    }

    private static final class BeamFieldCast implements NpcTask {
        private static final int FIRST_WAVE = 15;
        private static final int WAVES = 3;
        private static final int WAVE_INTERVAL = 4;
        private static final double HARM_RADIUS = 0.34;
        private final LivingEntity target;
        private final double range;
        private final List<LightPillar> pillars = new ArrayList<>(14);
        private final Set<UUID> struck = new HashSet<>();
        private int tick;
        private int animation;
        private boolean fired;

        BeamFieldCast(LivingEntity target, double range) {
            this.target = target;
            this.range = range;
        }

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || !validTarget(npc, target, range)) {
                return;
            }
            Vec3 center = target.position();
            double orientation = npc.getRandom().nextDouble() * Math.TAU;
            addPillar(level, npc, center, orientation, 0);
            for (int i = 0; i < 5; i++) {
                double angle = orientation + Math.TAU * i / 5;
                addPillar(level, npc, center.add(3.4 * Math.cos(angle), 0, 3.4 * Math.sin(angle)), angle, i + 1);
            }
            for (int i = 0; i < 8; i++) {
                double angle = orientation + Math.TAU * (i + 0.34) / 8;
                double radius = 7.1 + (i % 2 == 0 ? 0.36 : -0.36);
                addPillar(level, npc, center.add(radius * Math.cos(angle), 0, radius * Math.sin(angle)), angle, i + 6);
            }
            if (pillars.isEmpty()) {
                return;
            }
            npc.getNavigation().stop();
            npc.getLookControl().setLookAt(target, 50, 45);
            animation = NpcAnimation.play(npc, BEAM_CAST, BEAM_CAST_TICKS);
            npc.playSound(SoundEvents.BEACON_ACTIVATE, 1.0F, 1.72F);
        }

        private void addPillar(ServerLevel level, GdynNpc npc, Vec3 guess, double angle, int index) {
            BlockPos column = BlockPos.containing(guess);
            if (!level.hasChunkAt(column) || !level.getWorldBorder().isWithinBounds(column)) {
                return;
            }
            Vec3 ground = Footing.snap(level, guess);
            if (ground == null) {
                ground = Footing.snap(level, new Vec3(guess.x, npc.getY(), guess.z));
            }
            if (ground == null) {
                return;
            }
            Vec3 bottom = ground.add(0, 0.07, 0);
            double lean = index % 5 == 0 ? 0.35 : (index % 2 == 0 ? 2.8 : -2.15);
            Vec3 top = bottom.add(Math.cos(angle + 0.8) * lean, 7.2 + (index % 4) * 1.14, Math.sin(angle + 0.8) * lean);
            top = level.clip(new ClipContext(bottom, top, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc)).getLocation();
            if (bottom.distanceToSqr(top) < 2.0) {
                return;
            }
            int wave = index % WAVES;
            double hue = 0.51 + index * 0.13;
            long warning = Shaders.at(level, ground, BEAM_FIELD,
                    Shaders.ground(0.74).ticks(FIRST_WAVE + wave * WAVE_INTERVAL + 1).param(0, hue).param(1, 1));
            pillars.add(new LightPillar(bottom, top, wave, hue, warning));
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0 || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)) {
                return true;
            }
            int elapsed = ++tick - FIRST_WAVE;
            if (elapsed >= 0 && elapsed % WAVE_INTERVAL == 0 && elapsed / WAVE_INTERVAL < WAVES) {
                int wave = elapsed / WAVE_INTERVAL;
                for (LightPillar pillar : pillars) {
                    if (pillar.wave() == wave) {
                        light(level, npc, pillar);
                    }
                }
                npc.playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.10F, 1.08F + 0.16F * wave);
            }
            return tick >= BEAM_CAST_TICKS;
        }

        private void light(ServerLevel level, GdynNpc npc, LightPillar pillar) {
            Vec3 bottom = pillar.bottom();
            // 预警后地形仍有可能变化，点亮时按当前方块重新裁切。
            Vec3 top = level.clip(new ClipContext(bottom, pillar.top(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc)).getLocation();
            if (bottom.distanceToSqr(top) < 0.16) {
                return;
            }
            fired = true;
            Shaders.beam(level, bottom, top, BEAM_FIELD, Shaders.beam(0.34).ticks(18).param(0, pillar.hue()));
            Shaders.at(level, bottom, BEAM_FIELD, Shaders.ground(1.05).ticks(13).param(0, pillar.hue()).param(1, 2));
            AABB area = new AABB(bottom, top).inflate(HARM_RADIUS);
            for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, area,
                    candidate -> !struck.contains(candidate.getUUID()) && isOpponent(npc, candidate))) {
                AABB bounds = enemy.getBoundingBox().inflate(HARM_RADIUS);
                if (bounds.contains(bottom) || bounds.clip(bottom, top).isPresent()) {
                    struck.add(enemy.getUUID());
                    enemy.hurt(npc.damageSources().indirectMagic(npc, npc), 8);
                }
            }
        }

        @Override
        public void stop(GdynNpc npc) {
            if (animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
            if (tick < BEAM_CAST_TICKS && npc.level() instanceof ServerLevel level) {
                for (LightPillar pillar : pillars) {
                    if (tick < FIRST_WAVE + pillar.wave() * WAVE_INTERVAL) {
                        Shaders.stop(level, pillar.warning());
                    }
                }
            }
        }

        @Override public boolean succeeded() { return fired; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private record LightPillar(Vec3 bottom, Vec3 top, int wave, double hue, long warning) {}

    private static final class PierceCast implements NpcTask {
        private static final int START_DASH = 4;
        private static final int DASH_STEPS = 14;
        private static final int TOTAL_TICKS = 25;
        private static final int SUBDIVISIONS = 3;
        private static final double SPEED = 1.62;
        private static final double HALF_WIDTH = 0.92;
        private final LivingEntity target;
        private final double range;
        private final List<Vec3> path = new ArrayList<>(DASH_STEPS + 1);
        private final Set<UUID> hit = new HashSet<>();
        private Vec3 forward;
        private Vec3 side;
        private int tick;
        private int animation;
        private int stepsTaken;
        private boolean continuation;
        private boolean moved;

        PierceCast(LivingEntity target, double range) {
            this.target = target;
            this.range = range;
        }

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel) || CONTINUING_PIERCES.contains(npc) || !validTarget(npc, target, range)) {
                return;
            }
            forward = target.position().subtract(npc.position()).multiply(1, 0, 1).normalize();
            if (forward.lengthSqr() < 0.01) {
                forward = Vec3.directionFromRotation(0, npc.getYRot());
            }
            side = new Vec3(-forward.z, 0, forward.x);
            npc.getNavigation().stop();
            npc.getLookControl().setLookAt(target, 90, 60);
            animation = NpcAnimation.play(npc, PIERCE_CAST, TOTAL_TICKS);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0 || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)) {
                return true;
            }
            int step = ++tick - START_DASH;
            if (step == 0) {
                path.add(dashPoint(npc.position()));
                npc.playSound(SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.10F, 1.38F);
            }
            if (step >= 0 && step < DASH_STEPS) {
                dash(level, npc);
                stepsTaken++;
            }
            if (tick == START_DASH + DASH_STEPS - 1) {
                drawRibbon(level);
            }
            return tick >= TOTAL_TICKS;
        }

        private void dash(ServerLevel level, GdynNpc npc) {
            Vec3 before = npc.position();
            Vec3 step = forward.scale(SPEED);
            if (!level.hasChunkAt(BlockPos.containing(before.add(step)))) {
                return;
            }
            npc.getNavigation().stop();
            npc.setDeltaMovement(0, npc.getDeltaMovement().y, 0);
            npc.move(MoverType.SELF, step);
            Vec3 after = npc.position();
            if (after.subtract(before).dot(forward) < 0.05) {
                return;
            }
            moved = true;
            npc.hasImpulse = true;
            path.add(dashPoint(after));
            Shaders.beam(level, dashPoint(before), dashPoint(after), PIERCE_LINE, Shaders.beam(0.12).ticks(8).param(0, path.size() * 0.12));
            sweep(level, npc, before, after);
        }

        private void sweep(ServerLevel level, GdynNpc npc, Vec3 start, Vec3 end) {
            Vec3 delta = end.subtract(start).multiply(1, 0, 1);
            AABB area = new AABB(start, end).inflate(HALF_WIDTH, 1.35, HALF_WIDTH);
            for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, area,
                    candidate -> !hit.contains(candidate.getUUID()) && isOpponent(npc, candidate))) {
                Vec3 offset = enemy.position().subtract(start).multiply(1, 0, 1);
                double progress = Math.max(0, Math.min(1, offset.dot(delta) / delta.lengthSqr()));
                Vec3 nearest = start.lerp(end, progress);
                double width = HALF_WIDTH + enemy.getBbWidth() * 0.5;
                if (offset.subtract(delta.scale(progress)).lengthSqr() > width * width
                        || level.clip(new ClipContext(dashPoint(nearest), strikeAim(enemy), ClipContext.Block.COLLIDER,
                                ClipContext.Fluid.NONE, npc)).getType() != HitResult.Type.MISS) {
                    continue;
                }
                hit.add(enemy.getUUID());
                enemy.hurt(npc.damageSources().indirectMagic(npc, npc), 13);
                double lateral = offset.dot(side);
                double sign = Math.abs(lateral) > 0.08 ? Math.signum(lateral) : ((enemy.getId() & 1) == 0 ? -1 : 1);
                if (enemy.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) < 1) {
                    enemy.push(side.x * sign * 1.28, 0.38, side.z * sign * 1.28);
                    enemy.hurtMarked = true;
                }
                double radius = enemy.getBbWidth() * 0.65 + 0.58;
                double height = enemy.getBbHeight();
                Shaders.on(enemy, PIERCE_RING, Shaders.ground(radius).y(height * 0.25).ticks(21).param(0, 0.10));
                Shaders.on(enemy, PIERCE_RING, Shaders.ground(radius * 0.94).y(height * 0.54).ticks(21).param(0, 0.39));
                Shaders.on(enemy, PIERCE_RING, Shaders.ground(radius * 0.82).y(height * 0.83).ticks(21).param(0, 0.73));
            }
        }

        private static Vec3 dashPoint(Vec3 feet) {
            return feet.add(0, 0.90, 0);
        }

        private void drawRibbon(ServerLevel level) {
            for (int i = 1; i < path.size(); i++) {
                Vec3 start = path.get(i - 1);
                Vec3 end = path.get(i);
                Vec3 before = path.get(Math.max(0, i - 2));
                Vec3 after = path.get(Math.min(path.size() - 1, i + 1));
                Vec3 tangentA = end.subtract(before).scale(0.5);
                Vec3 tangentB = after.subtract(start).scale(0.5);
                Vec3 previous = start;
                for (int sub = 1; sub <= SUBDIVISIONS; sub++) {
                    double t = (double) sub / SUBDIVISIONS;
                    double squared = t * t;
                    double cubed = squared * t;
                    Vec3 point = start.scale(2 * cubed - 3 * squared + 1).add(tangentA.scale(cubed - 2 * squared + t))
                            .add(end.scale(-2 * cubed + 3 * squared)).add(tangentB.scale(cubed - squared));
                    Vec3 delta = point.subtract(previous);
                    double along = i - 1 + (sub - 1.0) / SUBDIVISIONS;
                    if (delta.horizontalDistanceSqr() > 0.0001) {
                        Shaders.at(level, previous.lerp(point, 0.5), PIERCE_RIBBON, Shaders.ground(2.5).ticks(25)
                                .param(0, delta.x).param(1, delta.y).param(2, delta.z).param(3, along));
                    }
                    previous = point;
                }
            }
            path.clear();
        }

        private void continuePierce(ServerLevel level, GdynNpc npc) {
            if (npc.isAlive() && npc.level() == level && stepsTaken < DASH_STEPS) {
                dash(level, npc);
                stepsTaken++;
                Gdyn.later(level, 1, () -> continuePierce(level, npc));
                return;
            }
            CONTINUING_PIERCES.remove(npc);
            if (npc.level() == level) drawRibbon(level);
        }

        @Override
        public void stop(GdynNpc npc) {
            if (continuation) return;
            if (stepsTaken > 0 && stepsTaken < DASH_STEPS && npc.isAlive() && npc.level() instanceof ServerLevel level) {
                continuation = true;
                CONTINUING_PIERCES.add(npc);
                Gdyn.later(level, 1, () -> continuePierce(level, npc));
                return;
            }
            if (animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
            if (npc.level() instanceof ServerLevel level) {
                drawRibbon(level);
            }
        }

        @Override public boolean succeeded() { return moved; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static final class StrikeCast implements NpcTask {
        private static final int FIRST_BOLT = 13;
        private static final int BOLT_INTERVAL = 5;
        private static final int CAST_TICKS = 36;
        private final LivingEntity target;
        private final double range;
        private int tick;
        private int animation;
        private long circle;
        private long raisedRing;
        private boolean launched;

        StrikeCast(LivingEntity target, double range) {
            this.target = target;
            this.range = range;
        }

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || !validTarget(npc, target, range)) {
                return;
            }
            npc.getNavigation().stop();
            animation = NpcAnimation.play(npc, STRIKE_CAST, CAST_TICKS);
            circle = Shaders.at(level, npc.position(), STRIKE_FX, Shaders.ground(2.95).ticks(CAST_TICKS).param(1, 0.08));
            raisedRing = Shaders.at(level, npc.position(), STRIKE_FX,
                    Shaders.ground(1.65).y(0.88).ticks(CAST_TICKS - 4).param(1, 0.53).color(0xA0FFFFFF));
            npc.playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 0.9F, 1.45F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0 || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)
                    || target.level() != level || !isOpponent(npc, target)) {
                return true;
            }
            npc.getLookControl().setLookAt(target, 50, 45);
            int fireTick = ++tick - FIRST_BOLT;
            if (fireTick >= 0 && fireTick < 3 * BOLT_INTERVAL && fireTick % BOLT_INTERVAL == 0) {
                launched |= launch(level, npc, target, fireTick / BOLT_INTERVAL);
            }
            return tick >= CAST_TICKS;
        }

        private static boolean launch(ServerLevel level, GdynNpc npc, LivingEntity target, int index) {
            Vec3 aim = strikeAim(target);
            Vec3 forward = aim.subtract(npc.position()).multiply(1, 0, 1).normalize();
            if (forward.lengthSqr() < 0.01) {
                forward = Vec3.directionFromRotation(0, npc.getYRot());
            }
            Vec3 side = new Vec3(-forward.z, 0, forward.x);
            Vec3 origin = npc.getEyePosition().add(forward.scale(0.72)).add(side.scale(0.48 * (index - 1)))
                    .add(0, index == 1 ? 0.28 : -0.12, 0);
            var bolt = new PrismaticBolt(npc, target, index, origin, aim, side);
            var projectile = bolt.launch(level, npc, origin, bolt.route(1).subtract(origin), new ItemStack(Items.AMETHYST_SHARD), 0);
            if (projectile == null) {
                return false;
            }
            projectile.setNoGravity(true);
            Shaders.at(level, origin, STRIKE_FX, Shaders.billboard(0.90).ticks(9).param(0, 2).param(1, bolt.hue));
            npc.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.05F, 0.95F + 0.23F * index);
            return true;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
            if (tick < CAST_TICKS && circle != 0 && npc.level() instanceof ServerLevel level) {
                Shaders.stop(level, circle);
                Shaders.stop(level, raisedRing);
            }
        }

        @Override public boolean succeeded() { return launched; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static Vec3 strikeAim(LivingEntity target) {
        return target.getBoundingBox().getCenter().add(0, target.getBbHeight() * 0.09, 0);
    }

    private static final class PrismaticBolt extends CustomProj {
        private final GdynNpc caster;
        private final LivingEntity target;
        private final int index;
        private final Vec3 origin;
        private final Vec3 side;
        private final int duration;
        private final double hue;
        private final OrbTrace trace;
        private Vec3 aim;
        private int age;

        PrismaticBolt(GdynNpc caster, LivingEntity target, int index, Vec3 origin, Vec3 aim, Vec3 side) {
            this.caster = caster;
            this.target = target;
            this.index = index;
            this.origin = origin;
            this.aim = aim;
            this.side = side;
            this.hue = switch (index) {
                case 0 -> 0.55;
                case 1 -> 0.77;
                default -> 0.11;
            };
            int color = switch (index) {
                case 0 -> 0x408FE5FF;
                case 1 -> 0x40D6AFFE;
                default -> 0x40FFCDAB;
            };
            trace = new OrbTrace(origin, color, 16);
            this.duration = 20 + (int) (origin.distanceTo(aim) * 0.40) + index * 7;
        }

        private Vec3 route(int tick) {
            double progress = Math.min(1, (double) tick / duration);
            double open = Math.sin(Math.PI * progress);
            double phase = progress * (index == 1 ? 3.8 : 2.65) * Math.PI + index * 1.7;
            double lateral = open * ((index - 1) * 2.25 + 1.5 * Math.sin(phase));
            double lift = open * (1.55 + index * 0.47 + 0.75 * Math.sin(phase + 0.85));
            return origin.lerp(aim, progress).add(side.scale(lateral)).add(0, lift, 0);
        }

        @Override
        public void onTick(ServerLevel level, ThrowableItemProjectile projectile) {
            age++;
            Vec3 at = projectile.position();
            trace.sample(at);
            if (age >= duration + 2) {
                finish(level, projectile, at, 0.78, 9);
                return;
            }
            if (age % 2 == 0) trace.draw(level, false);
            if (target.level() == level && target.isAlive()) {
                // 先保留清楚的回旋轨迹，靠近落点时加快修正，减少目标移动造成的打空。
                double tracking = age >= duration - 5 ? 0.82 : 0.24;
                aim = aim.lerp(strikeAim(target).add(target.getDeltaMovement()), tracking);
            }
            Vec3 velocity = route(age + 1).subtract(projectile.position());
            if (velocity.lengthSqr() > 1.85 * 1.85) {
                velocity = velocity.normalize().scale(1.85);
            }
            projectile.setDeltaMovement(velocity);
            projectile.hasImpulse = true;
        }

        @Override
        public void onHit(ServerLevel level, ThrowableItemProjectile projectile, HitResult hit) {
            Vec3 at = hit.getLocation();
            age++;
            trace.sample(at);
            if (hit instanceof EntityHitResult entityHit && entityHit.getEntity() instanceof LivingEntity victim
                    && caster.level() == level && isOpponent(caster, victim)) {
                victim.hurt(caster.damageSources().indirectMagic(projectile, caster), 9);
                Shaders.at(level, victim.position(), STRIKE_FX, Shaders.ground(2.15).ticks(17).param(0, 3).param(1, hue + 0.11));
            }
            finish(level, projectile, at, 2.25, 19);
        }

        private void finish(ServerLevel level, ThrowableItemProjectile projectile, Vec3 at, double radius, int ticks) {
            trace.finish(level, age);
            Gdyn.later(level, OrbTrace.PLAYBACK_DELAY + age % 2, () -> {
                Shaders.at(level, at, STRIKE_FX, Shaders.billboard(radius).ticks(ticks).param(0, 2).param(1, hue));
                if (ticks > 9) level.playSound(null, BlockPos.containing(at), SoundEvents.AMETHYST_BLOCK_RESONATE,
                        SoundSource.HOSTILE, 1.1F, 1.05F + 0.19F * index);
            });
            projectile.discard();
        }
    }

    private static final class TornadoCast implements NpcTask {
        private final LivingEntity target;
        private final double range;
        private final Set<UUID> lifted = new HashSet<>();
        private Vec3 center;
        private Vec3 heading;
        private AreaEffectCloud anchor;
        private int tick;
        private int animation;
        private long warning;
        private long funnel;
        private boolean released;

        private TornadoCast(LivingEntity target, double range) {
            this.target = target;
            this.range = range;
        }

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || !validTarget(npc, target, range)) {
                return;
            }
            center = target.position();
            heading = center.subtract(npc.position()).multiply(1, 0, 1).normalize();
            if (heading.lengthSqr() < 0.01) {
                heading = Vec3.directionFromRotation(0, npc.getYRot());
            }
            anchor = new AreaEffectCloud(level, center.x, center.y, center.z);
            anchor.setRadius(0.5F);
            anchor.setWaitTime(0);
            anchor.setDuration(WINDUP + VORTEX_TICKS + 5);
            anchor.setParticle(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.AIR.defaultBlockState()));
            if (!level.addFreshEntity(anchor)) {
                center = null;
                anchor = null;
                return;
            }
            npc.getNavigation().stop();
            npc.getLookControl().setLookAt(center.x, center.y + 1, center.z, 45, 45);
            animation = NpcAnimation.play(npc, CAST, TORNADO_CAST_TICKS);
            warning = Shaders.at(level, center, WARNING, Shaders.ground(RADIUS + 0.25).ticks(WINDUP + 3));
            npc.playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.05F, 0.75F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (center == null || anchor.isRemoved() || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)) {
                return true;
            }
            int active = ++tick - WINDUP;
            if (active < 0) {
                return false;
            }
            if (active == 0) {
                double bounds = Math.max(RADIUS + BEND_LIMIT, HEIGHT * 0.5) + 0.5;
                funnel = Shaders.on(anchor, FUNNEL, Shaders.ground(bounds).y(HEIGHT * 0.5).ticks(VORTEX_TICKS)
                        .param(0, RADIUS).param(1, HEIGHT).param(2, BASE_RADIUS_FRACTION).param(3, bounds));
                npc.playSound(SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.6F, 0.65F);
                released = true;
                Gdyn.later(level, 1, () -> tickVortex(level, npc, 1));
            }
            return tick >= TORNADO_CAST_TICKS;
        }

        private void tickVortex(ServerLevel level, GdynNpc npc, int active) {
            if (anchor.isRemoved() || !npc.isAlive() || npc.level() != level || active >= VORTEX_TICKS) {
                if (active < VORTEX_TICKS) {
                    Shaders.stop(level, funnel);
                }
                anchor.discard();
                return;
            }
            advance(level, npc);
            if (active % 2 == 0 && active >= 4 && active < VORTEX_TICKS - 12) {
                liftEnemies(level, npc, active / 20.0);
            }
            Gdyn.later(level, 1, () -> tickVortex(level, npc, active + 1));
        }

        private void advance(ServerLevel level, GdynNpc npc) {
            if (target.level() == level && target.isAlive() && !lifted.contains(target.getUUID())) {
                Vec3 toward = target.position().subtract(center).multiply(1, 0, 1);
                if (toward.lengthSqr() > 2.25) {
                    heading = heading.scale(0.86).add(toward.normalize().scale(0.14)).normalize();
                }
            }
            Vec3 next = nextCenter(level, npc, heading);
            if (next == null) {
                Vec3 turn = heading.yRot(0.84F);
                next = nextCenter(level, npc, turn);
                if (next == null) {
                    turn = heading.yRot(-0.84F);
                    next = nextCenter(level, npc, turn);
                }
                heading = next == null ? heading.yRot(0.22F) : turn;
            }
            if (next != null) {
                center = next;
                anchor.setPos(center.x, center.y, center.z);
                anchor.hasImpulse = true;
            }
        }

        private Vec3 nextCenter(ServerLevel level, GdynNpc npc, Vec3 direction) {
            Vec3 next = center.add(direction.scale(DRIFT_SPEED));
            if (!level.hasChunkAt(BlockPos.containing(next))) {
                return null;
            }
            var floor = level.clip(new ClipContext(next.add(0, 1.0, 0), next.add(0, -2.0, 0),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc));
            if (floor.getType() == HitResult.Type.BLOCK) {
                next = new Vec3(next.x, floor.getLocation().y, next.z);
            }
            Vec3 throat = center.add(0, 0.8, 0);
            return level.clip(new ClipContext(throat, next.add(0, 0.8, 0),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc)).getType() == HitResult.Type.MISS ? next : null;
        }

        private void liftEnemies(ServerLevel level, GdynNpc npc, double seconds) {
            double reach = RADIUS + BEND_LIMIT;
            AABB area = new AABB(center.x - reach, center.y - 0.65, center.z - reach,
                    center.x + reach, center.y + HEIGHT, center.z + reach);
            for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, area,
                    candidate -> !lifted.contains(candidate.getUUID()) && isOpponent(npc, candidate))) {
                Vec3 at = enemy.position();
                double y = at.y - center.y;
                if (y < -0.65 || y > HEIGHT) {
                    continue;
                }
                double height = Math.max(0, y / HEIGHT);
                Vec3 axis = center.add(funnelBend(height, seconds));
                double dx = at.x - axis.x;
                double dz = at.z - axis.z;
                double width = funnelRadius(height);
                double suctionWidth = Math.min(RADIUS, width + 0.9);
                double distanceSqr = dx * dx + dz * dz;
                if (distanceSqr > suctionWidth * suctionWidth
                        || level.clip(new ClipContext(axis.add(0, Math.max(0, y) + 0.7, 0), enemy.getBoundingBox().getCenter(),
                                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc)).getType() != HitResult.Type.MISS) {
                    continue;
                }
                if (enemy.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) >= 1) continue;
                if (distanceSqr > width * width) {
                    enemy.push(-dx * 0.11 - dz * 0.045, 0, -dz * 0.11 + dx * 0.045);
                    enemy.hurtMarked = true;
                    continue;
                }
                lifted.add(enemy.getUUID());
                Vec3 tangent = new Vec3(-dz, 0, dx).normalize().scale(0.68);
                enemy.setDeltaMovement(tangent.x - dx * 0.07, Math.max(2.10, enemy.getDeltaMovement().y), tangent.z - dz * 0.07);
                enemy.fallDistance = 0;
                enemy.hurtMarked = true;
                Shaders.beam(enemy, at, TRAIL, Shaders.beam(1.10).ticks(46).y(enemy.getBbHeight() * 0.45));
            }
        }

        private static double funnelRadius(double height) {
            return RADIUS * (BASE_RADIUS_FRACTION + (1 - BASE_RADIUS_FRACTION) * Math.max(0, Math.min(1, height)));
        }

        /** 与 chromatic_tornado.vsh 的 bendAt 保持一致。 */
        private static Vec3 funnelBend(double h, double seconds) {
            double amplitude = h * (0.65 + 0.85 * h) + 0.44 * Math.sin(Math.PI * h);
            double angle = seconds * 2.8 - h * 4.4;
            double ripple = h * 9.0 + seconds * 1.7;
            return new Vec3(amplitude * Math.sin(angle) + 0.24 * h * Math.sin(ripple), 0,
                    amplitude * Math.cos(angle) + 0.24 * h * Math.cos(ripple));
        }

        @Override
        public void stop(GdynNpc npc) {
            if (animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
            if (!released) {
                if (warning != 0 && npc.level() instanceof ServerLevel level) {
                    Shaders.stop(level, warning);
                }
                if (anchor != null) {
                    anchor.discard();
                }
            }
        }

        @Override public boolean succeeded() { return released; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }
}
