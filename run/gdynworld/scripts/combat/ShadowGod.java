package combat;

import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BodyParts;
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
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** 血红与黑色的暗影首领。 */
public class ShadowGod extends NpcScript {
    private static final String SCRIPT = "server:combat/ShadowGod";
    private static final ResourceLocation HEALTH = ResourceLocation.fromNamespaceAndPath("gdynworld", "shadow_god_health");
    private static final ResourceLocation NOTICE = ResourceLocation.fromNamespaceAndPath("gdynworld", "shadow_god_notice");
    private static final ResourceLocation STABILITY = ResourceLocation.fromNamespaceAndPath("gdynworld", "shadow_god_stability");
    private static final ResourceLocation DIVE = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/shadow_god_dive");
    private static final ResourceLocation RIP = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/shadow_god_rip");
    private static final ResourceLocation SUMMON = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/shadow_god_summon");
    private static final String MATERIAL = "server:shadow_god_material";
    private static final String POOL = "server:shadow_god_pool";
    private static final String RIFT = "server:shadow_god_rift";
    private static final String GUARDED = "server:shadow_god_guarded";
    private static final String AFTERIMAGE = "server:shadow_god_afterimage";
    private static final String SUMMONS = "gdynworld:shadow_god_summons";
    private static final String ORBIT = "server:shadow_god_orb";
    private static final String SKULL_WISP = "server:shadow_skull_wisp";
    private static final String RETREAT_WISP = "server:shadow_retreat_wisp";
    private static final double BLADE_RANGE = 36;
    private static final double REVIVAL_RANGE = 16;
    private static final int PARRY_WINDOW = 80;
    private static final int PARRY_COOLDOWN = 260;
    private static final DustParticleOptions BLACK = new DustParticleOptions(new Vector3f(0.035F, 0.019F, 0.025F), 1.4F);
    private static final DustParticleOptions BLOOD = new DustParticleOptions(new Vector3f(0.77F, 0.055F, 0.10F), 1.02F);
    private static final Map<GdynNpc, ShadowGod> HOSTS = new WeakHashMap<>();
    private final Set<UUID> phantoms = new HashSet<>();
    private final long[] afterimages = new long[4];
    private final ArrayDeque<ThrowableItemProjectile> skulls = new ArrayDeque<>();
    private long material;
    private long parryUntil;
    private long nextParry;
    private long retreatRetry;
    private boolean guarded;
    private ServerBossEvent healthBar;
    private DarknessCast active;
    private RiftCast activeRift;
    private SummonCast activeSummon;

    @Override
    public void onAttach(GdynNpc npc) {
        HOSTS.put(npc, this);
        var health = npc.getAttribute(Attributes.MAX_HEALTH);
        if (health != null) {
            double bonus = 100 - health.getBaseValue();
            var previous = health.getModifier(HEALTH);
            if (previous == null || previous.amount() != bonus) {
                float fraction = npc.getHealth() / npc.getMaxHealth();
                health.removeModifier(HEALTH);
                health.addPermanentModifier(new AttributeModifier(HEALTH, bonus, AttributeModifier.Operation.ADD_VALUE));
                npc.setHealth(npc.getMaxHealth() * fraction);
            }
        }
        var notice = npc.getAttribute(Attributes.FOLLOW_RANGE);
        if (notice != null) {
            double extraRange = Math.max(0, 48 - notice.getBaseValue());
            notice.addOrUpdateTransientModifier(new AttributeModifier(NOTICE, extraRange, AttributeModifier.Operation.ADD_VALUE));
        }
        setStability(npc, true);
        applyAppearance(npc);
        healthBar = new ServerBossEvent(Component.translatable("boss.gdynworld.shadow_god"),
                BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_10);
        nextParry = npc.level().getGameTime() + 100;
        if (npc.level() instanceof ServerLevel level) {
            var roster = npc.getPersistentData().getCompound(SUMMONS);
            for (String key : roster.getAllKeys()) {
                if (roster.hasUUID(key)) phantoms.add(roster.getUUID(key));
            }
            prunePhantoms(level, npc);
            refreshBossBar(level, npc);
        }
        AnimationDefs.define(DIVE, KeyframeAnim.of(DarknessCast.TICKS, false, 37)
                .rotation("body", 0, 0, 0, 0).rotation("body", 12, 30, 0, 0)
                .rotation("body", 44, 30, 0, 0).rotation("body", 56, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 11, -85, 15, 40)
                .rotation("right_arm", 44, -85, 15, 40).rotation("right_arm", 51, -122, 10, -38)
                .rotation("right_arm", 56, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 11, -85, -15, -40)
                .rotation("left_arm", 44, -85, -15, -40).rotation("left_arm", 51, -122, -10, 38)
                .rotation("left_arm", 56, 0, 0, 0));
        AnimationDefs.define(RIP, KeyframeAnim.of(RiftCast.OPEN_TICK, false, 38)
                .rotation("body", 0, 0, 0, 0).rotation("body", 7, 15, -14, 0)
                .rotation("body", 16, 12, 14, 0).rotation("body", 29, 8, 0, 0)
                .rotation("body", 35, -12, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 7, -57, -32, 24)
                .rotation("right_arm", 29, -62, -43, 25).rotation("right_arm", 35, -92, 55, -50)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 7, -57, 32, -24)
                .rotation("left_arm", 29, -62, 43, -25).rotation("left_arm", 35, -92, -55, 50));
        AnimationDefs.define(SUMMON, KeyframeAnim.of(SummonCast.TICKS, false, 38)
                .rotation("body", 0, 0, 0, 0).rotation("body", 10, 27, 0, 0)
                .rotation("body", 19, 21, 0, 0).rotation("body", 23, -11, 0, 0)
                .rotation("body", 29, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 10, -67, -28, 28)
                .rotation("right_arm", 19, -96, -32, 40).rotation("right_arm", 23, -151, 20, -44)
                .rotation("right_arm", 29, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 10, -67, 28, -28)
                .rotation("left_arm", 19, -96, 32, -40).rotation("left_arm", 23, -151, -20, 44)
                .rotation("left_arm", 29, 0, 0, 0));
        ShadowBlade.definePose();
    }

    @Override
    public void onDetach(GdynNpc npc) {
        cleanup(npc);
        var attachment = npc.attachments().find(SCRIPT);
        var health = npc.getAttribute(Attributes.MAX_HEALTH);
        if (health != null && (attachment == null || !attachment.on)) {
            health.removeModifier(HEALTH);
            npc.setHealth(Math.min(npc.getHealth(), npc.getMaxHealth()));
        }
    }

    @Before(value = "die", params = DamageSource.class)
    public void reviveFromCrimson(GdynNpc npc, Args args) {
        if (HOSTS.get(npc) != this || !npc.isDeadOrDying() || npc.isRemoved() || !(npc.level() instanceof ServerLevel level)) return;
        GdynNpc sacrifice = ShadowPhantom.nearestCrimson(level, npc, REVIVAL_RANGE);
        if (sacrifice == null) return;
        npc.setHealth(Math.min(sacrifice.getHealth(), npc.getMaxHealth()));
        npc.deathTime = 0;
        args.cancel(null);
        ShadowPhantom.consumeCrimson(level, sacrifice);
        Vec3 at = npc.position();
        Shaders.at(level, at, POOL, Shaders.ground(3.4).y(0.08).ticks(27));
        level.sendParticles(BLOOD, at.x, at.y + 0.83, at.z, 30, 0.56, 0.64, 0.56, 0.055);
        npc.playSound(SoundEvents.BEACON_POWER_SELECT, 1.13F, 0.53F);
        refreshBossBar(level, npc);
    }

    @After(value = "die", params = DamageSource.class)
    public void onDeath(GdynNpc npc, Args args) {
        if (!npc.isAlive()) cleanup(npc);
    }

    @Before(value = "remove", params = Entity.RemovalReason.class)
    public void onRemove(GdynNpc npc, Args args) {
        clearBossBar();
    }

    private void cleanup(GdynNpc npc) {
        clearBossBar();
        HOSTS.remove(npc, this);
        if (active != null) active.stop(npc);
        if (activeRift != null) activeRift.stop(npc);
        if (activeSummon != null) activeSummon.stop(npc);
        skulls.forEach(ThrowableItemProjectile::discard);
        skulls.clear();
        if (npc.level() instanceof ServerLevel level) clearParry(level);
        setStability(npc, false);
        var notice = npc.getAttribute(Attributes.FOLLOW_RANGE);
        if (notice != null) notice.removeModifier(NOTICE);
        clearAppearance(npc);
    }

    private void applyAppearance(GdynNpc npc) {
        material = ModelFx.apply(npc, guarded ? GUARDED : MATERIAL,
                guarded ? ModelFx.Mode.REPLACE : ModelFx.Mode.OVERLAY, 0, 0xFFE52239, 0);
    }

    private void clearAppearance(GdynNpc npc) {
        if (material == 0) return;
        ModelFx.remove(npc, material);
        material = 0;
    }

    private void clearBossBar() {
        if (healthBar == null) return;
        healthBar.removeAllPlayers();
        healthBar = null;
    }

    private static void setStability(GdynNpc npc, boolean enabled) {
        for (var attribute : List.of(Attributes.KNOCKBACK_RESISTANCE, Attributes.EXPLOSION_KNOCKBACK_RESISTANCE)) {
            var resistance = npc.getAttribute(attribute);
            if (resistance == null) continue;
            if (enabled) resistance.addOrUpdateTransientModifier(new AttributeModifier(STABILITY, 1, AttributeModifier.Operation.ADD_VALUE));
            else resistance.removeModifier(STABILITY);
        }
    }

    static void phantomReady(ServerLevel level, GdynNpc phantom) {
        changePhantom(level, phantom, true);
    }

    static void phantomGone(ServerLevel level, GdynNpc phantom) {
        changePhantom(level, phantom, false);
    }

    private static void changePhantom(ServerLevel level, GdynNpc phantom, boolean present) {
        UUID source = ShadowPhantom.source(phantom);
        if (source == null || !(level.getEntity(source) instanceof GdynNpc boss)) return;
        var roster = boss.getPersistentData().getCompound(SUMMONS);
        UUID id = phantom.getUUID();
        if (present) roster.putUUID(id.toString(), id);
        else roster.remove(id.toString());
        boss.getPersistentData().put(SUMMONS, roster);
        ShadowGod host = HOSTS.get(boss);
        if (host == null) return;
        if (present) host.phantoms.add(id);
        else host.phantoms.remove(id);
        host.refreshGuard(boss);
    }

    private void prunePhantoms(ServerLevel level, GdynNpc npc) {
        if (phantoms.isEmpty()) return;
        var roster = npc.getPersistentData().getCompound(SUMMONS);
        phantoms.removeIf(id -> {
            if (level.getEntity(id) instanceof GdynNpc phantom && ShadowPhantom.alive(level, phantom)) return false;
            roster.remove(id.toString());
            return true;
        });
        if (roster.isEmpty()) npc.getPersistentData().remove(SUMMONS);
        refreshGuard(npc);
    }

    private void refreshGuard(GdynNpc npc) {
        boolean protectedByPhantoms = !phantoms.isEmpty();
        if (guarded == protectedByPhantoms) return;
        guarded = protectedByPhantoms;
        if (active == null) {
            clearAppearance(npc);
            applyAppearance(npc);
        }
    }

    private void refreshBossBar(ServerLevel level, GdynNpc npc) {
        if (healthBar == null) return;
        healthBar.setProgress(npc.getHealth() / npc.getMaxHealth());
        for (ServerPlayer player : Set.copyOf(healthBar.getPlayers())) {
            if (player.isRemoved() || player.level() != level || player.distanceToSqr(npc) > 48 * 48) healthBar.removePlayer(player);
        }
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(npc) <= 48 * 48) healthBar.addPlayer(player);
        }
    }

    @Update(interval = 5)
    public void updateDefense(GdynNpc npc) {
        if (!npc.isAlive() || !(npc.level() instanceof ServerLevel level)) return;
        prunePhantoms(level, npc);
        long now = level.getGameTime();
        if (parryUntil > 0 && now >= parryUntil) clearParry(level);
        if (now >= nextParry && parryUntil == 0 && active == null && npc.activity() == NpcActivity.ATTACKING) {
            parryUntil = now + PARRY_WINDOW;
            nextParry = now + PARRY_COOLDOWN;
            for (int i = 0; i < afterimages.length; i++) {
                afterimages[i] = Shaders.on(npc, AFTERIMAGE, Shaders.ground(3.6).ticks(PARRY_WINDOW)
                        .param(0, i * Math.TAU / afterimages.length));
            }
        }
    }

    @Update(interval = 10)
    public void updateHealthBar(GdynNpc npc) {
        if (npc.isAlive() && !npc.isRemoved() && npc.level() instanceof ServerLevel level) {
            refreshBossBar(level, npc);
        } else {
            clearBossBar();
        }
    }

    @Before(value = "hurt", params = {DamageSource.class, float.class})
    public void defend(GdynNpc npc, Args args) {
        if (!(npc.level() instanceof ServerLevel level) || !npc.isAlive()) return;
        if (active != null && active.inTransit()) {
            args.cancel(false);
            return;
        }
        float amount = args.get(1);
        DamageSource source = args.get(0);
        if (amount > 2 && level.getGameTime() < parryUntil && !npc.isInvulnerableTo(source)) {
            clearParry(level);
            Vec3 at = npc.position().add(0, 0.9, 0);
            level.sendParticles(BLOOD, at.x, at.y, at.z, 24, 0.81, 0.45, 0.81, 0.08);
            level.sendParticles(BLACK, at.x, at.y, at.z, 18, 0.71, 0.63, 0.71, 0.055);
            npc.playSound(SoundEvents.SHIELD_BLOCK, 1.0F, 0.71F);
            args.cancel(false);
        } else if (guarded) {
            args.set(1, amount * 0.5F);
        }
    }

    @After(value = "actuallyHurt", params = {DamageSource.class, float.class})
    public void releaseSkull(GdynNpc npc, Args args) {
        float amount = args.get(1);
        if (amount <= 0 || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)) return;
        DamageSource source = args.get(0);
        if (!(source.getEntity() instanceof GdynNpc attacker) || attacker == npc) return;
        GdynNpc target = Fight.isEnemy(npc, attacker) ? attacker : SkullShot.nearest(level, npc, npc.position(), 48);
        Vec3 chest = npc.position().add(0, npc.getBbHeight() * 0.71, 0);
        Vec3 direction = target == null ? npc.getLookAngle() : SkullShot.aim(target).subtract(chest).normalize();
        if (direction.lengthSqr() < 0.01) direction = npc.getLookAngle();
        var skull = new SkullShot(npc, target);
        var entity = skull.launch(level, npc, chest.add(direction.scale(0.48)), direction.scale(SkullShot.SPEED),
                new ItemStack(Items.WITHER_SKELETON_SKULL), 1.10F);
        if (entity == null) return;
        entity.setNoGravity(true);
        skulls.removeIf(Entity::isRemoved);
        if (skulls.size() >= 24) skulls.removeFirst().discard();
        skulls.addLast(entity);
        npc.playSound(SoundEvents.WITHER_SHOOT, 0.37F, 0.66F);
    }

    private static final class SkullShot extends CustomProj {
        private static final int TICKS = 100;
        private static final double SPEED = 0.35;
        private final GdynNpc caster;
        private GdynNpc target;
        private long glow;
        private int age;

        SkullShot(GdynNpc caster, GdynNpc target) {
            this.caster = caster;
            this.target = target;
        }

        @Override
        public void onTick(ServerLevel level, ThrowableItemProjectile projectile) {
            if (++age >= TICKS || !caster.isAlive() || caster.level() != level) {
                finish(level, projectile);
                return;
            }
            if (glow == 0) glow = Shaders.on(projectile, SKULL_WISP, Shaders.billboard(0.73).ticks(TICKS));
            Vec3 at = projectile.position();
            if ((target == null || target.level() != level || !Fight.isEnemy(caster, target)) && age % 8 == 0) {
                target = nearest(level, caster, at, 23);
            }
            Vec3 direction = projectile.getDeltaMovement().normalize();
            if (target != null && target.level() == level && Fight.isEnemy(caster, target)) {
                Vec3 desired = aim(target).subtract(at).normalize();
                Vec3 eased = direction.lerp(desired, 0.19).normalize();
                if (eased.lengthSqr() > 0.01) direction = eased;
            }
            projectile.setDeltaMovement(direction.scale(SPEED));
            if (age % 3 == 0) {
                level.sendParticles(BLACK, at.x, at.y, at.z, 4, 0.12, 0.12, 0.12, 0.016);
                level.sendParticles(BLOOD, at.x, at.y, at.z, 1, 0.105, 0.105, 0.105, 0.018);
            }
        }

        @Override
        public void onHit(ServerLevel level, ThrowableItemProjectile projectile, HitResult hit) {
            if (hit instanceof EntityHitResult contact) {
                if (!(contact.getEntity() instanceof GdynNpc victim) || !Fight.isEnemy(caster, victim)) return;
                victim.hurt(caster.damageSources().indirectMagic(projectile, caster), 5);
            }
            Vec3 p = hit.getLocation();
            level.sendParticles(BLOOD, p.x, p.y, p.z, 10, 0.23, 0.24, 0.23, 0.045);
            finish(level, projectile);
        }

        private void finish(ServerLevel level, ThrowableItemProjectile projectile) {
            if (glow != 0) Shaders.stop(level, glow);
            projectile.discard();
        }

        static GdynNpc nearest(ServerLevel level, GdynNpc caster, Vec3 at, double range) {
            GdynNpc best = null;
            double shortest = range * range;
            for (GdynNpc npc : level.getEntitiesOfClass(GdynNpc.class, new AABB(at, at).inflate(range),
                    candidate -> Fight.isEnemy(caster, candidate) && !candidate.isSpectator())) {
                double distance = at.distanceToSqr(npc.position());
                if (distance >= shortest) continue;
                shortest = distance;
                best = npc;
            }
            return best;
        }

        static Vec3 aim(GdynNpc enemy) { return enemy.position().add(0, enemy.getBbHeight() * 0.58, 0); }
    }

    @Before(value = "killedEntity", params = {ServerLevel.class, LivingEntity.class})
    public void awakenShadow(GdynNpc npc, Args args) {
        ServerLevel level = args.get(0);
        LivingEntity victim = args.get(1);
        if (npc.isAlive() && victim instanceof GdynNpc fallen && fallen != npc && fallen.level() == level
                && fallen.isDeadOrDying() && Fight.hostile(npc, fallen)) {
            ShadowPhantom.raiseCrimson(level, npc, fallen);
        }
    }

    @Before(value = "knockback", params = {double.class, double.class, double.class})
    public void resistKnockback(GdynNpc npc, Args args) {
        args.cancel(null);
    }

    @Before("isPushable")
    public void resistBodyPush(GdynNpc npc, Args args) {
        args.cancel(false);
    }

    private void clearParry(ServerLevel level) {
        for (int i = 0; i < afterimages.length; i++) {
            if (afterimages[i] != 0) Shaders.stop(level, afterimages[i]);
            afterimages[i] = 0;
        }
        parryUntil = 0;
    }

    @Update(interval = 5)
    public void shadowParticles(GdynNpc npc) {
        if (active != null || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)) return;
        Vec3 at = npc.position().add(0, npc.getBbHeight() * 0.55, 0);
        level.sendParticles(BLACK, at.x, at.y, at.z, 6, 0.41, 0.46, 0.41, 0.014);
        level.sendParticles(BLOOD, at.x, at.y, at.z, 2, 0.33, 0.36, 0.33, 0.006);
    }

    @Around("tree:lordera:combat/utility")
    public Node addCombat(GdynNpc npc, Orig<Node> orig) {
        Node tree = orig.call();
        var selector = UtilitySelector.as(tree, LivingEntity.class);
        if (selector == null) return tree;
        return selector.withTask(7.2, (actor, enemy) -> {
            var darkness = skill(IntoDarkness.class);
            if (darkness == null || !darkness.isReady() || !actor.onGround()
                    || actor.level().getGameTime() < retreatRetry
                    || actor.getHealth() > actor.getMaxHealth() * 0.58F) return null;
            return Effects.task(actor, "ShadowGod.IntoDarkness", SkillTarget.none(actor.position()), true);
        }).withTask(6.4, (actor, enemy) -> {
            var rift = skill(ShadowRift.class);
            if (rift == null || !rift.isReady() || !actor.onGround() || !(enemy instanceof GdynNpc)
                    || !Fight.isEnemy(actor, enemy) || actor.distanceToSqr(enemy) > 13 * 13) return null;
            return Effects.task(actor, "ShadowGod.ShadowRift", SkillTarget.none(actor.position()), true);
        }).withTask(6.8, (actor, enemy) -> {
            var summon = skill(SummonShadows.class);
            if (summon == null || !summon.isReady() || !actor.onGround() || !(enemy instanceof GdynNpc)
                    || !Fight.isEnemy(actor, enemy) || actor.distanceToSqr(enemy) > 17 * 17) return null;
            return Effects.task(actor, "ShadowGod.SummonShadows", SkillTarget.none(actor.position()), true);
        }).withTask(7.0, (actor, enemy) -> {
            var exile = skill(PowerfulShadows.class);
            if (exile == null || !exile.isReady() || actor.getHealth() > actor.getMaxHealth() * 0.62F
                    || !actor.onGround() || !(actor.level() instanceof ServerLevel level)
                    || !(enemy instanceof GdynNpc) || !Fight.isEnemy(actor, enemy) || !ShadowExile.canBegin(level, actor)) return null;
            return Effects.task(actor, "ShadowGod.PowerfulShadows", SkillTarget.none(actor.position()), true);
        }).withTask(5.9, (actor, enemy) -> {
            var blades = skill(PhantomBlades.class);
            if (blades == null || !blades.isReady() || !(enemy instanceof GdynNpc) || !Fight.isEnemy(actor, enemy)) return null;
            double distance = actor.distanceToSqr(enemy);
            if (distance < 5 * 5 || distance > blades.range() * blades.range()) return null;
            var at = new SkillTarget(TargetType.POINT, enemy.position(), null, null, null);
            return Effects.task(actor, "ShadowGod.PhantomBlades", at, true);
        }).withTask(7.4, (actor, enemy) -> {
            var orbit = skill(PhantomRing.class);
            if (orbit == null || !orbit.isReady() || !(enemy instanceof GdynNpc) || !Fight.isEnemy(actor, enemy)
                    || actor.distanceToSqr(enemy) > 3.6 * 3.6) return null;
            return Effects.task(actor, "ShadowGod.PhantomRing", SkillTarget.none(actor.position()), true);
        });
    }

    @Effect(cooldown = 440, tags = "heal", color = 0xFFBD1835, castFx = "")
    public static final class IntoDarkness extends Skill<GdynNpc> {
        @Override
        public NpcTask task(SkillTarget target) {
            return new DarknessCast();
        }
    }

    @Effect(cooldown = 220, tags = "attack", color = 0xFFA71430, castFx = "")
    public static final class ShadowRift extends Skill<GdynNpc> {
        @Override
        public NpcTask task(SkillTarget target) {
            return new RiftCast();
        }
    }

    @Effect(cooldown = 400, tags = "attack", color = 0xFF8F2452, castFx = "")
    public static final class SummonShadows extends Skill<GdynNpc> {
        @Override
        public NpcTask task(SkillTarget target) {
            return new SummonCast();
        }
    }

    @Effect(cooldown = 660, tags = "attack", color = 0xFFD63257, castFx = "")
    public static final class PowerfulShadows extends Skill<GdynNpc> {
        @Override
        public NpcTask task(SkillTarget target) {
            return new ExileCast();
        }
    }

    @Effect(target = TargetType.POINT, range = BLADE_RANGE, walkTo = false,
            cooldown = 175, tags = "attack", color = 0xFFD24A59, castFx = "")
    public static final class PhantomBlades extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.point("destination"));
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new BladeCast(target.pos());
        }
    }

    @Effect(cooldown = 125, tags = "attack", color = 0xFFA5345D, body = {}, castFx = "")
    public static final class PhantomRing extends Skill<GdynNpc> {
        @Override
        public NpcTask task(SkillTarget target) {
            return new NpcTask() {
                private boolean placed;
                @Override public boolean tick(GdynNpc npc) {
                    if (npc.isAlive() && npc.level() instanceof ServerLevel level) {
                        new RingSweep(level, npc).start();
                        placed = true;
                    }
                    return true;
                }
                @Override public boolean succeeded() { return placed; }
                @Override public long body() { return 0; }
                @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
            };
        }
    }

    private static final class ExileCast implements NpcTask {
        private int age;
        private int animation;
        private boolean exiled;

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || !npc.isAlive() || !npc.onGround()
                    || npc.isPassenger() || !ShadowExile.canBegin(level, npc)) return;
            npc.getNavigation().stop();
            animation = NpcAnimation.play(npc, SUMMON, SummonCast.TICKS);
            npc.playSound(SoundEvents.ENDER_DRAGON_FLAP, 1.17F, 0.52F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0 || !(npc.level() instanceof ServerLevel level) || !npc.isAlive()) return true;
            if (++age < SummonCast.REVEAL) return false;
            exiled = ShadowExile.begin(level, npc);
            return true;
        }

        @Override public boolean succeeded() { return exiled; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
        @Override public void stop(GdynNpc npc) {
            if (animation != 0) NpcAnimation.stop(npc, animation);
        }
    }

    private static final class BladeCast implements NpcTask {
        private final Vec3 aim;
        private Vec3 heading;
        private int animation;
        private int age;
        private boolean launched;

        BladeCast(Vec3 aim) { this.aim = aim; }

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel) || aim == null) return;
            Vec3 delta = aim.subtract(npc.position());
            if (delta.horizontalDistanceSqr() < 0.04) return;
            heading = new Vec3(delta.x, Math.clamp(delta.y, -3, 3), delta.z).normalize();
            npc.getNavigation().stop();
            animation = NpcAnimation.play(npc, RIP, 23);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0 || !(npc.level() instanceof ServerLevel level) || !npc.isAlive()) return true;
            npc.getLookControl().setLookAt(aim.x, aim.y + 1, aim.z);
            age++;
            if (age >= 9 && age <= 18 && (age - 9) % 3 == 0) {
                boolean upper = ((age - 9) / 3) % 2 == 0;
                Vec3 side = new Vec3(-heading.z, 0, heading.x).normalize();
                Vec3 front = npc.position().add(heading.scale(0.94));
                for (int lane = 0; lane < 4; lane++) {
                    double spread = lane - 1.5;
                    Vec3 at = front.add(side.scale(spread * 0.93))
                            .add(0, upper == (lane % 2 == 0) ? 0.20 : -0.12, 0);
                    Vec3 direction = heading.add(side.scale(0.083 * spread)).normalize();
                    launched |= ShadowBlade.launch(level, npc, at, direction);
                }
                npc.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.83F, upper ? 0.67F : 0.87F);
            }
            return age >= 23;
        }

        @Override public boolean succeeded() { return launched; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
        @Override public void stop(GdynNpc npc) { if (animation != 0) NpcAnimation.stop(npc, animation); }
    }

    private static final class RingSweep {
        private static final int ORBS = 8;
        private static final int TICKS = 64;
        private static final double TURN_RATE = 5.6;
        private final ServerLevel level;
        private final GdynNpc owner;
        private final long[] handles = new long[ORBS];
        private final Vec3[] positions = new Vec3[ORBS];
        private final Map<UUID, Integer> hit = new HashMap<>();
        private int age;

        RingSweep(ServerLevel level, GdynNpc owner) {
            this.level = level;
            this.owner = owner;
        }

        void start() {
            Vec3 center = owner.position();
            for (int i = 0; i < ORBS; i++) {
                double phase = initialPhase(i);
                handles[i] = Shaders.on(owner, ORBIT, Shaders.ground(4.2).ticks(TICKS).param(0, phase));
                positions[i] = orbPosition(center, phase, 0);
            }
            owner.playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 0.97F, 0.60F);
            Gdyn.later(level, 1, this::sweep);
        }

        private void sweep() {
            if (++age >= TICKS || !owner.isAlive() || owner.isRemoved() || owner.level() != level) {
                for (long handle : handles) Shaders.stop(level, handle);
                return;
            }
            Vec3 center = owner.position();
            List<GdynNpc> enemies = level.getEntitiesOfClass(GdynNpc.class, new AABB(center, center).inflate(3.5, 1.6, 3.5),
                    other -> Fight.isEnemy(owner, other) && !other.isSpectator());
            for (int i = 0; i < ORBS; i++) {
                Vec3 to = orbPosition(center, initialPhase(i), age / 20.0);
                Vec3 from = positions[i].distanceToSqr(to) > 9 ? to : positions[i];
                positions[i] = to;
                for (GdynNpc enemy : enemies) {
                    UUID id = enemy.getUUID();
                    if (age - hit.getOrDefault(id, -12) < 12) continue;
                    AABB box = enemy.getBoundingBox().inflate(0.35);
                    if (!box.contains(from) && box.clip(from, to).isEmpty()) continue;
                    hit.put(id, age);
                    Vec3 outward = enemy.position().subtract(center);
                    if (outward.horizontalDistanceSqr() < 0.02) outward = to.subtract(center);
                    enemy.knockback(2.85, -outward.x, -outward.z);
                    level.sendParticles(BLOOD, to.x, to.y, to.z, 8, 0.19, 0.21, 0.19, 0.048);
                }
            }
            Gdyn.later(level, 1, this::sweep);
        }

        private static double initialPhase(int index) { return index * Math.TAU / ORBS; }

        private static Vec3 orbPosition(Vec3 center, double phase, double time) {
            double angle = phase + time * TURN_RATE;
            double radius = 2.25 + 0.25 * Math.sin(time * 2.3 + phase * 2);
            return center.add(Math.cos(angle) * radius, 0.86 + 0.27 * Math.sin(angle * 2 + phase), Math.sin(angle) * radius);
        }
    }

    private static final class SummonCast implements NpcTask {
        private static final int REVEAL = 21;
        private static final int TICKS = 29;
        private static final int COUNT = 8;
        private ServerLevel level;
        private ShadowGod host;
        private Vec3 center;
        private long circle;
        private int animation;
        private int age;
        private int summoned;

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel server) || !npc.isAlive() || !npc.onGround()) return;
            host = HOSTS.get(npc);
            if (host == null || host.activeSummon != null) return;
            host.activeSummon = this;
            level = server;
            center = npc.position();
            npc.getNavigation().stop();
            animation = NpcAnimation.play(npc, SUMMON, TICKS);
            circle = Shaders.at(level, center, POOL, Shaders.ground(4.6).y(0.06).ticks(TICKS + 7));
            npc.playSound(SoundEvents.BEACON_ACTIVATE, 0.92F, 0.60F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (host == null || host.activeSummon != this || npc.level() != level || !npc.isAlive()) return true;
            if (++age == REVEAL) summon(npc);
            return age >= TICKS;
        }

        private void summon(GdynNpc caster) {
            if (caster.position().distanceToSqr(center) > 4.0) center = caster.position();
            double offset = level.random.nextDouble() * Math.TAU;
            for (int i = 0; i < COUNT; i++) {
                double angle = offset + i * Math.TAU / COUNT;
                for (int attempt = 0; attempt < 5; attempt++) {
                    double drift = (attempt % 2 == 0 ? 1.0 : -1.0) * attempt * 0.13;
                    double radius = 2.4 + attempt * 0.85;
                    Vec3 at = center.add(Math.cos(angle + drift) * radius, 0, Math.sin(angle + drift) * radius);
                    BlockPos column = BlockPos.containing(at);
                    if (!level.hasChunkAt(column) || !level.getWorldBorder().isWithinBounds(column)) continue;
                    Vec3 feet = Footing.snap(level, at);
                    if (feet == null || Math.abs(feet.y - center.y) > 2
                            || !level.getFluidState(BlockPos.containing(feet.add(0, 0.06, 0))).isEmpty()) continue;
                    if (!ShadowPhantom.spawn(level, caster, feet)) continue;
                    summoned++;
                    break;
                }
            }
            if (summoned > 0) caster.playSound(SoundEvents.ENDER_DRAGON_FLAP, 1.05F, 0.71F);
        }

        @Override public boolean succeeded() { return summoned > 0; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }

        @Override
        public void stop(GdynNpc npc) {
            if (host == null || host.activeSummon != this) return;
            host.activeSummon = null;
            if (animation != 0) NpcAnimation.stop(npc, animation);
            if (summoned == 0) Shaders.stop(level, circle);
        }
    }

    private record RiftSegment(Vec3 from, Vec3 to, double phase) {
        long draw(ServerLevel level, boolean opened) {
            Vec3 span = to.subtract(from);
            return Shaders.at(level, from.lerp(to, 0.5), RIFT, Shaders.ground(10).ticks(opened ? 22 : 46)
                    .param(0, span.x).param(1, span.y).param(2, span.z).param(3, opened ? phase : -phase));
        }

        Vec3 nearest(Vec3 point) {
            Vec3 span = to.subtract(from);
            double horizontalLength = span.horizontalDistanceSqr();
            double t = Math.clamp(((point.x - from.x) * span.x + (point.z - from.z) * span.z) / horizontalLength, 0, 1);
            return from.add(span.scale(t));
        }
    }

    private static final class RiftCast implements NpcTask {
        private static final int FIRST_BLINK = 8;
        private static final int BLINK_INTERVAL = 7;
        private static final int BLINKS = 4;
        private static final int OPEN_TICK = 35;
        private static final int IMPACT_DELAY = 3;
        private static final double HALF_WIDTH = 0.90;
        private static final float DAMAGE = 28;

        private final List<RiftSegment> segments = new ArrayList<>();
        private final List<RiftSegment> curtains = new ArrayList<>();
        private final List<Long> warnings = new ArrayList<>();
        private ServerLevel level;
        private ShadowGod host;
        private Vec3 center;
        private int animation;
        private int age;
        private double curtainPhase = 1;
        private boolean torn;

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel server) || !npc.isAlive() || !npc.onGround() || npc.isPassenger()) return;
            host = HOSTS.get(npc);
            if (host == null || host.active != null || host.activeRift != null) return;
            host.activeRift = this;
            level = server;
            center = encounterCenter(npc);
            npc.getNavigation().stop();
            animation = NpcAnimation.play(npc, RIP, OPEN_TICK);
            npc.playSound(SoundEvents.ENDER_DRAGON_FLAP, 0.95F, 0.58F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (host == null || host.activeRift != this || !npc.isAlive() || npc.level() != level) return true;
            npc.setDeltaMovement(0, npc.getDeltaMovement().y, 0);
            age++;
            int sinceFirst = age - FIRST_BLINK;
            if (sinceFirst >= 0 && sinceFirst % BLINK_INTERVAL == 0 && sinceFirst / BLINK_INTERVAL < BLINKS) {
                blink(npc);
            }
            if (age < OPEN_TICK) return false;
            if (!segments.isEmpty()) open(npc);
            return true;
        }

        private Vec3 encounterCenter(GdynNpc npc) {
            GdynNpc nearest = null;
            double best = 13 * 13;
            for (GdynNpc other : level.getEntitiesOfClass(GdynNpc.class, npc.getBoundingBox().inflate(13),
                    candidate -> Fight.isEnemy(npc, candidate))) {
                double distance = npc.distanceToSqr(other);
                if (distance >= best) continue;
                best = distance;
                nearest = other;
            }
            return nearest == null ? npc.position() : nearest.position();
        }

        private void blink(GdynNpc npc) {
            Vec3 from = npc.position();
            Vec3 relative = from.subtract(center);
            double angle = relative.horizontalDistanceSqr() > 0.25
                    ? Math.atan2(relative.z, relative.x) + Math.PI : level.random.nextDouble() * Math.TAU;
            for (int i = 0; i < 10; i++) {
                double direction = angle + (level.random.nextDouble() - 0.5) * (i < 6 ? 2.30 : Math.TAU);
                double radius = 3.5 + level.random.nextDouble() * 3.0;
                Vec3 guess = new Vec3(center.x + Math.cos(direction) * radius, from.y, center.z + Math.sin(direction) * radius);
                double distance = guess.distanceToSqr(from);
                if (distance < 4 * 4 || distance > 15 * 15) continue;
                Vec3 landing = groundAt(guess);
                if (landing == null || Math.abs(landing.y - from.y) > 2.1
                        || !level.noCollision(npc, npc.getBoundingBox().move(landing.subtract(from)))) continue;
                List<RiftSegment> trace = groundTrace(npc, from, landing);
                if (trace.isEmpty()) continue;
                npc.teleportTo(landing.x, landing.y, landing.z);
                if (npc.position().distanceToSqr(landing) > 0.01) return;
                trace.forEach(segment -> warnings.add(segment.draw(level, false)));
                segments.addAll(trace);
                connectCurtains(from, landing);
                burst(from);
                npc.setDeltaMovement(Vec3.ZERO);
                npc.fallDistance = 0;
                npc.hurtMarked = true;
                burst(landing);
                npc.playSound(SoundEvents.ENDERMAN_TELEPORT, 0.86F, 0.59F + age * 0.008F);
                return;
            }
        }

        private Vec3 groundAt(Vec3 point) {
            BlockPos column = BlockPos.containing(point);
            if (!level.hasChunkAt(column) || !level.getWorldBorder().isWithinBounds(column)) return null;
            Vec3 feet = Footing.snap(level, point);
            if (feet == null || !level.getFluidState(BlockPos.containing(feet.add(0, 0.07, 0))).isEmpty()) return null;
            return feet;
        }

        private void connectCurtains(Vec3 from, Vec3 to) {
            Vec3 previous = curtains.isEmpty() ? from : curtains.getLast().to();
            int samples = (int) Math.ceil(from.subtract(to).horizontalDistance() / 2.25);
            for (int i = 1; i <= samples; i++) {
                Vec3 sample = from.lerp(to, i / (double) samples);
                Vec3 ground = i == samples ? to : groundAt(sample);
                Vec3 point = ground != null && Math.abs(ground.y - sample.y) <= 2 ? ground : sample;
                double distance = point.subtract(previous).horizontalDistance();
                if (distance < 0.01) continue;
                curtains.add(new RiftSegment(previous, point, curtainPhase));
                curtainPhase += distance;
                previous = point;
            }
        }

        private List<RiftSegment> groundTrace(GdynNpc npc, Vec3 from, Vec3 to) {
            double length = from.subtract(to).horizontalDistance();
            int samples = (int) Math.ceil(length / 0.75);
            List<RiftSegment> trace = new ArrayList<>();
            Vec3 previous = groundAt(from);
            Vec3 start = previous;
            double phase = 1.0 + age * 0.31;
            for (int i = 1; i <= samples; i++) {
                Vec3 at = i == samples ? to : groundAt(from.lerp(to, i / (double) samples));
                boolean connects = previous != null && at != null && Math.abs(at.y - previous.y) <= 1.05
                        && clearLine(npc, previous.add(0, 0.10, 0), at.add(0, 0.10, 0));
                if (!connects || Math.abs(at.y - previous.y) > 0.02) {
                    addSegment(trace, start, previous, phase, from);
                    if (connects) addSegment(trace, previous, at, phase, from);
                    start = at;
                }
                previous = at;
            }
            addSegment(trace, start, previous, phase, from);
            return trace;
        }

        private static void addSegment(List<RiftSegment> trace, Vec3 start, Vec3 end, double phase, Vec3 origin) {
            if (start != null && end != null && start.subtract(end).horizontalDistanceSqr() > 0.01) {
                trace.add(new RiftSegment(start, end, phase + start.subtract(origin).horizontalDistance()));
            }
        }

        private boolean clearLine(GdynNpc npc, Vec3 from, Vec3 to) {
            return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc))
                    .getType() == HitResult.Type.MISS;
        }

        private void burst(Vec3 at) {
            level.sendParticles(BLACK, at.x, at.y + 0.7, at.z, 15, 0.44, 0.53, 0.44, 0.035);
            level.sendParticles(BLOOD, at.x, at.y + 0.33, at.z, 6, 0.32, 0.29, 0.32, 0.018);
        }

        private void open(GdynNpc npc) {
            torn = true;
            clearWarnings();
            for (RiftSegment segment : curtains) {
                segment.draw(level, true);
                Vec3 at = segment.from().lerp(segment.to(), 0.5).add(0, 0.55, 0);
                level.sendParticles(BLOOD, at.x, at.y, at.z, 5,
                        Math.abs(segment.to().x - segment.from().x) * 0.23, 0.70,
                        Math.abs(segment.to().z - segment.from().z) * 0.23, 0.035);
            }
            npc.playSound(SoundEvents.ENDER_DRAGON_HURT, 1.30F, 0.62F);
            Gdyn.later(level, IMPACT_DELAY, () -> strike(npc));
        }

        private void strike(GdynNpc npc) {
            if (npc.level() != level) return;
            Vec3 first = segments.getFirst().from();
            AABB bounds = new AABB(first, first);
            for (RiftSegment segment : segments) {
                bounds = bounds.minmax(new AABB(segment.from(), segment.to()));
            }
            for (GdynNpc enemy : level.getEntitiesOfClass(GdynNpc.class, bounds.inflate(1.40, 1.10, 1.40),
                    candidate -> Fight.isEnemy(npc, candidate) && !candidate.isSpectator())) {
                Vec3 feet = enemy.position();
                double width = HALF_WIDTH + Math.min(0.45, enemy.getBbWidth() * 0.50);
                for (RiftSegment segment : segments) {
                    Vec3 contact = segment.nearest(feet);
                    if (Math.abs(contact.y - feet.y) > 0.90 || contact.subtract(feet).horizontalDistanceSqr() > width * width
                            || !clearLine(npc, contact.add(0, 0.18, 0), feet.add(0, 0.18, 0))) continue;
                    enemy.hurt(npc.damageSources().indirectMagic(npc, npc), DAMAGE);
                    burst(feet);
                    break;
                }
            }
        }

        private void clearWarnings() {
            warnings.forEach(handle -> Shaders.stop(level, handle));
            warnings.clear();
        }

        @Override public boolean succeeded() { return torn; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }

        @Override
        public void stop(GdynNpc npc) {
            if (host == null || host.activeRift != this) return;
            host.activeRift = null;
            if (animation != 0) NpcAnimation.stop(npc, animation);
            clearWarnings();
        }
    }

    private static final class DarknessCast implements NpcTask {
        private static final int TICKS = 56;
        private static final int VANISH = 15;
        private static final int ARRIVE = 46;
        private static final double[] DISTANCES = {22, 18, 14, 10};
        private static final float[] ANGLES = {0, 0.28F, -0.28F, 0.58F, -0.58F, 0.96F, -0.96F};
        private ShadowGod host;
        private ServerLevel level;
        private Vec3 origin;
        private Vec3 destination;
        private Vec3 lastSmoke;
        private long disguise;
        private long pool;
        private long trail;
        private int animation;
        private int age;
        private boolean emerged;

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel server) || !npc.onGround() || !npc.isAlive()) return;
            host = HOSTS.get(npc);
            if (host == null) return;
            level = server;
            origin = npc.position();
            destination = chooseDestination(npc);
            if (destination == null) {
                host.retreatRetry = level.getGameTime() + 40;
                return;
            }
            if (host.active != null) host.active.stop(npc);
            host.active = this;
            npc.getNavigation().stop();
            animation = NpcAnimation.play(npc, DIVE, TICKS);
            host.clearAppearance(npc);
            disguise = ModelFx.apply(npc, MATERIAL, ModelFx.Mode.REPLACE, TICKS / 20.0, 0xFFE52239, 1);
            pool = Shaders.at(level, origin, POOL, Shaders.ground(3.2).y(0.09).ticks(30));
            npc.playSound(SoundEvents.ENDER_DRAGON_FLAP, 0.7F, 0.66F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (host == null || host.active != this || !npc.isAlive() || npc.level() != level) return true;
            npc.setDeltaMovement(0, npc.getDeltaMovement().y, 0);
            if (++age == VANISH) {
                host.clearParry(level);
                Vec3 span = destination.subtract(origin);
                trail = Shaders.at(level, origin, RETREAT_WISP, Shaders.ground(25).ticks(ARRIVE - VANISH)
                        .param(0, span.x).param(1, span.y).param(2, span.z));
                lastSmoke = smokeAt(0);
            }
            if (age >= VANISH && age <= ARRIVE) traceSmoke();
            if (age == ARRIVE) appear(npc);
            if ((age < VANISH || age > ARRIVE) && age % 4 == 0) puff(npc.position(), 12);
            if (age < TICKS) return false;
            npc.heal(npc.getMaxHealth() * 0.25F);
            npc.playSound(SoundEvents.BEACON_POWER_SELECT, 0.86F, 0.72F);
            emerged = true;
            return true;
        }

        boolean inTransit() { return age >= VANISH && age < ARRIVE; }

        private Vec3 chooseDestination(GdynNpc npc) {
            GdynNpc threat = SkullShot.nearest(level, npc, origin, 20);
            Vec3 forward = threat == null ? npc.getLookAngle() : origin.subtract(threat.position());
            forward = forward.multiply(1, 0, 1).normalize();
            if (forward.lengthSqr() < 0.01) forward = Vec3.directionFromRotation(0, npc.getYRot());
            for (double distance : DISTANCES) {
                for (float angle : ANGLES) {
                    Vec3 safe = landing(npc, origin.add(forward.yRot(angle).scale(distance)));
                    if (safe != null) return safe;
                }
            }
            return null;
        }

        private Vec3 landing(GdynNpc npc, Vec3 guess) {
            BlockPos column = BlockPos.containing(guess);
            if (!level.hasChunkAt(column) || !level.getWorldBorder().isWithinBounds(column)) return null;
            Vec3 feet = Footing.snap(level, guess);
            if (feet == null || !level.getFluidState(BlockPos.containing(feet.add(0, 0.07, 0))).isEmpty()
                    || !level.noCollision(npc, npc.getBoundingBox().move(feet.subtract(npc.position())))) return null;
            return feet;
        }

        private void appear(GdynNpc npc) {
            Vec3 feet = landing(npc, destination);
            for (int i = 0; feet == null && i < 8; i++) {
                double angle = i * Math.TAU / 8;
                feet = landing(npc, destination.add(1.6 * Math.cos(angle), 0, 1.6 * Math.sin(angle)));
            }
            if (feet == null) feet = chooseDestination(npc);
            if (feet != null) {
                npc.teleportTo(feet.x, feet.y, feet.z);
                npc.setDeltaMovement(Vec3.ZERO);
                npc.fallDistance = 0;
                npc.hurtMarked = true;
            }
            Vec3 at = npc.position();
            puff(at, 28);
            Shaders.at(level, at, POOL, Shaders.ground(2.7).y(0.08).ticks(20));
            npc.playSound(SoundEvents.ENDERMAN_TELEPORT, 1.06F, 0.58F);
        }

        private Vec3 smokeAt(double t) {
            double eased = t * t * (3.0 - 2.0 * t);
            return origin.lerp(destination, eased).add(0, 0.48 + 1.18 * Math.sin(t * Math.PI), 0);
        }

        private void traceSmoke() {
            Vec3 at = smokeAt((age - VANISH) / (double) (ARRIVE - VANISH));
            int density = Math.max(1, (int) Math.ceil(lastSmoke.distanceTo(at) / 0.29));
            for (int i = 1; i <= density; i++) {
                Vec3 p = lastSmoke.lerp(at, i / (double) density);
                level.sendParticles(BLACK, p.x, p.y, p.z, 3, 0.19, 0.15, 0.19, 0.034);
            }
            if (age % 2 == 0) level.sendParticles(BLOOD, at.x, at.y, at.z, 3, 0.21, 0.18, 0.21, 0.042);
            lastSmoke = at;
        }

        private void puff(Vec3 feet, int density) {
            Vec3 at = feet.add(0, 0.55, 0);
            level.sendParticles(BLACK, at.x, at.y, at.z, density, 0.59, 0.32, 0.59, 0.041);
            level.sendParticles(BLOOD, at.x, at.y, at.z, density / 3, 0.49, 0.24, 0.49, 0.032);
        }

        @Override public boolean succeeded() { return emerged; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }

        @Override
        public void stop(GdynNpc npc) {
            if (host == null || host.active != this) return;
            host.active = null;
            if (animation != 0) NpcAnimation.stop(npc, animation);
            if (disguise != 0) ModelFx.remove(npc, disguise);
            if (pool != 0 && !emerged) Shaders.stop(level, pool);
            if (trail != 0 && !emerged) Shaders.stop(level, trail);
            if (npc.isAlive() && HOSTS.get(npc) == host) host.applyAppearance(npc);
        }
    }
}
