package combat;

import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.ChunkCensus;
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
import com.gaodynasty.gdynworld.api.script.Targets;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** 持续抽取敌人血量的首领。 */
public class BloodGod extends NpcScript {
    private static final String SCRIPT = "server:combat/BloodGod";
    private static final String STREAM = "server:blood_god_stream";
    private static final String SIGIL = "server:blood_god_sigil";
    private static final String RETINUE = "gdynworld:blood_god_retinue";
    private static final String RETINUE_READY = "gdynworld:blood_god_retinue_ready";
    private static final ResourceLocation HEALTH = ResourceLocation.fromNamespaceAndPath("gdynworld", "blood_god_health");
    private static final ResourceLocation OFFERING = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/blood_god_offering");
    private static final DustParticleOptions BLOOD = new DustParticleOptions(new Vector3f(0.74F, 0.024F, 0.078F), 1.2F);
    private static final int BAR_RANGE = 48;
    private static final int COLOR = 0xFFB71E35;
    private static final double DRAIN_RANGE = 10;
    private static final float DAMAGE = 4;
    private static final Map<GdynNpc, BloodGod> HOSTS = new WeakHashMap<>();
    private long material;
    private ServerBossEvent bar;
    private long retryRetinue;
    private long retryOffering;

    @Override
    public void onAttach(GdynNpc npc) {
        HOSTS.put(npc, this);
        var health = npc.getAttribute(Attributes.MAX_HEALTH);
        if (health != null && health.getModifier(HEALTH) == null) {
            float fraction = npc.getHealth() / npc.getMaxHealth();
            health.addPermanentModifier(new AttributeModifier(HEALTH, 100 - health.getBaseValue(), AttributeModifier.Operation.ADD_VALUE));
            npc.setHealth(npc.getMaxHealth() * fraction);
        }
        material = ModelFx.tint(npc, 0, COLOR, 0.52);
        bar = new ServerBossEvent(Component.translatable("boss.gdynworld.blood_god"), BossEvent.BossBarColor.RED,
                BossEvent.BossBarOverlay.NOTCHED_10);
        AnimationDefs.define(OFFERING, KeyframeAnim.of(OfferingCast.DURATION, false, 38)
                .rotation("body", 0, 0, 0, 0).rotation("body", 10, 19, 0, 0).rotation("body", 19, -11, 0, 0)
                .rotation("body", 24, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 10, -64, -23, 24)
                .rotation("right_arm", 19, -136, 18, -22).rotation("right_arm", 24, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 10, -64, 23, -24)
                .rotation("left_arm", 19, -136, -18, 22).rotation("left_arm", 24, 0, 0, 0));
        BloodSpikeField.defineAnimation();
        updateBar(npc);
    }

    @Override
    public void onDetach(GdynNpc npc) {
        clear(npc);
        var script = npc.attachments().find(SCRIPT);
        var health = npc.getAttribute(Attributes.MAX_HEALTH);
        if (health != null && (script == null || !script.on)) {
            health.removeModifier(HEALTH);
            npc.setHealth(Math.min(npc.getHealth(), npc.getMaxHealth()));
        }
    }

    @After(value = "die", params = DamageSource.class)
    public void onDeath(GdynNpc npc, Args args) {
        if (!npc.isAlive()) clear(npc);
    }

    @After(value = "actuallyHurt", params = {DamageSource.class, float.class})
    public void crossHalfHealth(GdynNpc npc, Args args) {
        var data = npc.getPersistentData();
        if (npc.isAlive() && npc.getHealth() <= npc.getMaxHealth() * 0.5F && !data.getBoolean(RETINUE)) {
            data.putBoolean(RETINUE_READY, true);
        }
    }

    @Before(value = "hurt", params = {DamageSource.class, float.class})
    public void divertToClone(GdynNpc npc, Args args) {
        if (!(npc.level() instanceof ServerLevel level) || !isActive(npc)) return;
        DamageSource source = args.get(0);
        float amount = args.get(1);
        if (amount <= 0 || npc.isInvulnerableTo(source)) return;
        Vec3 hitFrom = source.getSourcePosition();
        Vec3 reference = hitFrom == null ? npc.position() : hitFrom;
        GdynNpc closest = null;
        double best = Double.POSITIVE_INFINITY;
        for (GdynNpc candidate : level.getEntitiesOfClass(GdynNpc.class, npc.getBoundingBox().inflate(6),
                shadow -> BloodServant.protects(level, npc, shadow))) {
            double distance = candidate.position().distanceToSqr(reference);
            if (distance < best) {
                best = distance;
                closest = candidate;
            }
        }
        if (closest == null) return;
        args.cancel(false);
        closest.hurt(source, amount);
    }

    private void clear(GdynNpc npc) {
        HOSTS.remove(npc, this);
        if (bar != null) {
            bar.removeAllPlayers();
            bar = null;
        }
        if (material != 0) {
            ModelFx.remove(npc, material);
            material = 0;
        }
    }

    @Update(interval = 10)
    public void updateBar(GdynNpc npc) {
        if (!npc.isAlive() || npc.isRemoved()) {
            clear(npc);
            return;
        }
        if (bar == null || !(npc.level() instanceof ServerLevel level)) return;
        bar.setProgress(npc.getHealth() / npc.getMaxHealth());
        for (ServerPlayer player : Set.copyOf(bar.getPlayers())) {
            if (player.isRemoved() || player.level() != level || player.distanceToSqr(npc) > BAR_RANGE * BAR_RANGE) {
                bar.removePlayer(player);
            }
        }
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(npc) <= BAR_RANGE * BAR_RANGE) bar.addPlayer(player);
        }
    }

    private static boolean inCombat(GdynNpc npc) {
        if (!npc.isAlive() || npc.isRemoved()) return false;
        return npc.activity() == NpcActivity.ATTACKING
                || Targets.lockedBy(npc) instanceof GdynNpc target && Fight.isEnemy(npc, target);
    }

    @Around("tree:lordera:combat/utility")
    public Node addCombatSkills(GdynNpc npc, Orig<Node> orig) {
        Node tree = orig.call();
        var selector = UtilitySelector.as(tree, LivingEntity.class);
        if (selector == null) return tree;
        return selector.withTask(8.1, (actor, enemy) -> {
            var sacrifice = skill(BloodSacrifice.class);
            if (!hostileNpc(actor, enemy) || sacrifice == null || !sacrifice.isReady()
                    || actor.getHealth() <= offeringCost(actor) || actor.level().getGameTime() < retryOffering
                    || actor.distanceToSqr(enemy) > 22 * 22) return null;
            return Effects.task(actor, "BloodGod.BloodSacrifice", SkillTarget.none(actor.position()), true);
        }).withTask(6.8, (actor, enemy) -> {
            var spikes = skill(BloodSpikes.class);
            if (!hostileNpc(actor, enemy) || spikes == null || !spikes.isReady() || !enemy.onGround()
                    || actor.distanceToSqr(enemy) > spikes.range() * spikes.range() || !actor.hasLineOfSight(enemy)) return null;
            var target = new SkillTarget(TargetType.POINT, enemy.position(), null, null, null);
            return Effects.task(actor, "BloodGod.BloodSpikes", target, true);
        });
    }

    private static boolean hostileNpc(GdynNpc actor, LivingEntity target) {
        return target instanceof GdynNpc && Fight.isEnemy(actor, target);
    }

    @Effect(interval = 20, whileObeying = true, range = DRAIN_RANGE, body = {},
            tags = {"attack", "heal"}, color = COLOR, castFx = "")
    public static final class BloodDrain extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(inCombat(npc), "fail.gdynworld.blood_god.not_in_combat"));
        }

        @Override
        public NpcTask task(SkillTarget target) {
            GdynNpc npc = target.actor(GdynNpc.class);
            if (npc.level() instanceof ServerLevel level && inCombat(npc)) drain(npc, level);
            return null;
        }

        private void drain(GdynNpc npc, ServerLevel level) {
            if (!isActive(npc) || range() <= 0) return;
            // 与吸血鬼共用原版饥饿伤害和实际扣血计算。
            DamageSource damage = npc.damageSources().source(DamageTypes.STARVE, npc);
            boolean drawn = false;
            for (var enemy : ChunkCensus.around(level, npc.position(), range(),
                    candidate -> candidate instanceof GdynNpc && Fight.isEnemy(npc, candidate) && !candidate.isSpectator())) {
                if (!npc.hasLineOfSight(enemy)) continue;
                Vec3 from = enemy.getBoundingBox().getCenter();
                float stolen = Vampire.drainHealth(enemy, damage, DAMAGE);
                drawn |= sendBlood(level, npc, from, stolen);
            }
            if (drawn) npc.playSound(SoundEvents.BEACON_AMBIENT, 0.45F, 0.58F);
        }
    }

    @Effect(cooldown = 620, body = {"lordera:hands", "lordera:legs"}, tags = {"summon", "heal"}, color = COLOR, castFx = "")
    public static final class BloodSacrifice extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(npc.getHealth() > offeringCost(npc), "fail.gdynworld.blood_god.offering_health"));
        }

        @Override public NpcTask task(SkillTarget target) { return new OfferingCast(false); }
    }

    @Effect(cooldown = 560, tags = {"summon", "defense"}, color = 0xFFDD4050, castFx = "")
    public static final class BloodClones extends Skill<GdynNpc> {
        @Override public NpcTask task(SkillTarget target) { return new OfferingCast(true); }
    }

    @Effect(cooldown = 165, range = 18, body = "lordera:hands", tags = "attack", color = 0xFFD12F4A, castFx = "")
    public static final class BloodSpikes extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.point("at").within(range()));
        }

        @Override public NpcTask task(SkillTarget target) { return new BloodSpikeField.Cast(target.pos()); }
    }

    @Effect(interval = 5, whileObeying = true, body = {}, tags = "summon", color = 0xFFE33D50, castFx = "")
    public static final class CrimsonRetinue extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) -> {
                var data = npc.getPersistentData();
                if (data.getBoolean(RETINUE)) return Usable.disabled("fail.gdynworld.blood_god.retinue_called");
                return Usable.when(data.getBoolean(RETINUE_READY) || npc.getHealth() <= npc.getMaxHealth() * 0.5F,
                        "fail.gdynworld.blood_god.retinue_threshold");
            });
        }

        @Override
        public NpcTask task(SkillTarget target) {
            GdynNpc npc = target.actor(GdynNpc.class);
            BloodGod host = HOSTS.get(npc);
            if (host == null || !npc.isAlive() || npc.isRemoved() || !(npc.level() instanceof ServerLevel level)
                    || level.getGameTime() < host.retryRetinue) return null;
            if (BloodRetinue.summon(level, npc)) {
                npc.getPersistentData().putBoolean(RETINUE, true);
                npc.getPersistentData().remove(RETINUE_READY);
                npc.playSound(SoundEvents.EVOKER_PREPARE_SUMMON, 1.1F, 0.66F);
                Shaders.at(level, npc.position(), SIGIL, Shaders.ground(5.1).ticks(28));
            } else {
                host.retryRetinue = level.getGameTime() + 30;
            }
            return null;
        }
    }

    private static final class OfferingCast implements NpcTask {
        private static final int RELEASE = 17;
        private static final int DURATION = 24;
        private int age;
        private int animation;
        private boolean summoned;
        private final boolean copies;
        private String failure;
        private long circle;
        private ServerLevel level;

        OfferingCast(boolean copies) { this.copies = copies; }

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel server) || !isActive(npc)) return;
            if (!copies && npc.getHealth() <= offeringCost(npc)) {
                failure = "fail.gdynworld.blood_god.offering_health";
                return;
            }
            level = server;
            npc.getNavigation().stop();
            animation = NpcAnimation.play(npc, OFFERING, DURATION);
            circle = Shaders.at(level, npc.position(), SIGIL, Shaders.ground(4.2).ticks(29));
            npc.playSound(SoundEvents.EVOKER_PREPARE_SUMMON, 0.85F, 0.63F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (level == null || !isActive(npc) || npc.level() != level) return true;
            if (++age == RELEASE) {
                float cost = copies ? 0 : offeringCost(npc);
                if (npc.getHealth() <= cost) {
                    failure = "fail.gdynworld.blood_god.offering_health";
                    return true;
                }
                if (!BloodServant.summon(level, npc, copies)) {
                    BloodGod host = HOSTS.get(npc);
                    if (!copies && host != null) host.retryOffering = level.getGameTime() + 50;
                    failure = "fail.gdynworld.blood_god.offering_space";
                    return true;
                }
                if (cost > 0) npc.setHealth(npc.getHealth() - cost);
                npc.playSound(SoundEvents.EVOKER_CAST_SPELL, 1.04F, 0.57F);
                summoned = true;
            }
            return age >= RELEASE;
        }

        @Override public boolean succeeded() { return summoned; }
        @Override public String failReason() { return failure; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }

        @Override
        public void stop(GdynNpc npc) {
            if (animation != 0 && !summoned) NpcAnimation.stop(npc, animation);
            if (circle != 0 && !summoned) Shaders.stop(level, circle);
        }
    }

    private static float offeringCost(GdynNpc npc) { return npc.getMaxHealth() * 0.25F; }

    static boolean isActive(GdynNpc npc) { return npc.isAlive() && !npc.isRemoved() && HOSTS.containsKey(npc); }

    static boolean sendBlood(ServerLevel level, GdynNpc npc, Vec3 from, float amount) {
        BloodGod host = HOSTS.get(npc);
        if (amount <= 0 || host == null || !npc.isAlive() || npc.level() != level) return false;
        double chest = npc.getBbHeight() * 0.58;
        double separation = from.distanceTo(npc.position().add(0, chest, 0));
        int travel = (int) Math.clamp(Math.ceil(separation * 1.75), 7, 23);
        Shaders.beam(npc, from.subtract(0, chest, 0), STREAM, Shaders.beam(0.31).y(chest).ticks(travel)
                .param(0, Math.min(0.38, 0.31 / Math.max(0.01, separation)))
                .param(1, level.random.nextDouble()));
        level.sendParticles(BLOOD, from.x, from.y, from.z, 9, 0.17, 0.20, 0.17, 0.023);
        Gdyn.later(level, travel, () -> receive(host, level, npc, amount));
        return true;
    }

    private static void receive(BloodGod host, ServerLevel level, GdynNpc npc, float amount) {
        if (!npc.isAlive() || npc.isRemoved() || npc.level() != level || HOSTS.get(npc) != host) return;
        npc.heal(amount);
        Vec3 at = npc.getBoundingBox().getCenter();
        level.sendParticles(BLOOD, at.x, at.y, at.z, 5, 0.19, 0.29, 0.19, 0.018);
    }
}
