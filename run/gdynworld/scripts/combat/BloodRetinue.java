package combat;

import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Autonomy;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.ChunkCensus;
import com.gaodynasty.gdynworld.api.script.CustomProj;
import com.gaodynasty.gdynworld.api.script.Footing;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.ModelFx;
import com.gaodynasty.gdynworld.api.script.Modifiers;
import com.gaodynasty.gdynworld.api.script.NpcData;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Relation;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Targets;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.faction.Factions;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 鲜血之神进入半血阶段后，留在它身后的三个跟班。 */
public class BloodRetinue extends NpcScript {
    private static final String SCRIPT = "server:combat/BloodRetinue";
    private static final String OWNER = "gdynworld:blood_retinue_owner";
    private static final String ROLE = "gdynworld:blood_retinue_role";
    private static final String SIGIL = "server:blood_god_sigil";
    private static final String FIELD = "server:blood_retinue_field";
    private static final String STREAM = "server:blood_god_stream";
    private static final int PRIORITY = 13;
    private static final double TARGET_RANGE = 24;
    private static final DustParticleOptions BLOOD = new DustParticleOptions(new Vector3f(0.88F, 0.040F, 0.135F), 1.13F);
    private long tint;

    private enum Role {
        HEALER("npc.gdynworld.blood_retinue_healer", -2.1, 0xDA6175, 53),
        WARDEN("npc.gdynworld.blood_retinue_warden", 0, 0x9B1240, 108),
        GUNNER("npc.gdynworld.blood_retinue_gunner", 2.1, 0xEF2A52, 60);

        final String name;
        final double side;
        final int tint;
        final int interval;
        Role(String name, double side, int tint, int interval) {
            this.name = name;
            this.side = side;
            this.tint = tint;
            this.interval = interval;
        }
    }

    static boolean summon(ServerLevel level, GdynNpc boss) {
        List<GdynNpc> made = new ArrayList<>(3);
        Vec3 forward = Vec3.directionFromRotation(0, boss.getYRot());
        double rear = Math.atan2(-forward.z, -forward.x);
        for (Role role : Role.values()) {
            double angle = rear - Math.atan2(role.side, 4.5);
            if (!(boss.getType().create(level) instanceof GdynNpc aide)
                    || !BloodServant.place(level, aide, boss.position(), angle, 4.5)) break;
            aide.setOwner(boss.owner());
            aide.setFactionOverride(boss.faction());
            aide.setCustomName(Component.translatable(role.name));
            var health = aide.getAttribute(Attributes.MAX_HEALTH);
            if (health != null) {
                health.setBaseValue(18);
                aide.setHealth(aide.getMaxHealth());
            }
            BloodServant.setEmptyBackpack(aide);
            aide.getPersistentData().putUUID(OWNER, boss.getUUID());
            aide.getPersistentData().putString(ROLE, role.name());
            aide.attachments().add(level.getServer(), SCRIPT, false).on = true;
            if (!level.addFreshEntity(aide)) break;
            made.add(aide);
        }
        if (made.size() != Role.values().length) {
            made.forEach(aide -> aide.remove(Entity.RemovalReason.KILLED));
            return false;
        }
        for (GdynNpc aide : made) Shaders.at(level, aide.position(), SIGIL, Shaders.ground(1.6).y(0.075).ticks(23));
        return true;
    }

    private static UUID owner(GdynNpc npc) {
        var data = npc.getPersistentData();
        return data.hasUUID(OWNER) ? data.getUUID(OWNER) : null;
    }

    private static Role role(GdynNpc npc) {
        return switch (npc.getPersistentData().getString(ROLE)) {
            case "HEALER" -> Role.HEALER;
            case "WARDEN" -> Role.WARDEN;
            case "GUNNER" -> Role.GUNNER;
            default -> null;
        };
    }

    @Override
    public void onAttach(GdynNpc npc) {
        Role assigned = role(npc);
        if (assigned == null || owner(npc) == null) return;
        BloodServant.setEmptyBackpack(npc);
        Modifiers.disobey(npc, SCRIPT, 0);
        tint = ModelFx.tint(npc, 0, assigned.tint, 0.69);
    }

    @Override
    public void onDetach(GdynNpc npc) {
        if (owner(npc) != null) Modifiers.remove(npc, SCRIPT);
        if (tint != 0) {
            ModelFx.remove(npc, tint);
            tint = 0;
        }
    }

    @Override public boolean acceptsJob(GdynNpc npc, Res res, Channel channel) { return owner(npc) == null; }

    @Before("canPickUpLoot")
    public void ignorePickup(GdynNpc npc, Args args) {
        if (owner(npc) != null) args.cancel(false);
    }

    @Before(value = "doHurtTarget", params = Entity.class)
    public void blockMelee(GdynNpc npc, Args args) {
        if (owner(npc) != null) args.cancel(false);
    }

    @Before(value = "dropAllDeathLoot", params = {ServerLevel.class, DamageSource.class})
    public void ignoreDrops(GdynNpc npc, Args args) {
        if (owner(npc) != null) args.cancel(null);
    }

    @Update(interval = 5)
    public void drive(GdynNpc npc) {
        UUID leader = owner(npc);
        Role assigned = role(npc);
        if (leader == null || assigned == null || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)) return;
        if (!(level.getEntity(leader) instanceof GdynNpc boss)) {
            var data = NpcData.of(leader);
            if (data == null && npc.tickCount > 100) npc.remove(Entity.RemovalReason.KILLED);
            return;
        }
        if (!boss.isAlive()) {
            npc.remove(Entity.RemovalReason.KILLED);
            return;
        }
        if (BloodGod.isActive(boss) && Autonomy.beats(PRIORITY, Autonomy.busy(npc))) {
            Autonomy.propose(npc, PRIORITY, new Support(level, boss, assigned));
        }
    }

    private static final class Support implements NpcTask {
        private final ServerLevel level;
        private final GdynNpc boss;
        private final Role role;
        private long nextCast;

        Support(ServerLevel level, GdynNpc boss, Role role) {
            this.level = level;
            this.boss = boss;
            this.role = role;
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (!BloodGod.isActive(boss) || boss.level() != level) return true;
            long now = level.getGameTime();
            GdynNpc focus = lockedEnemy(boss);
            if ((now + npc.getId()) % 8 == 0) follow(npc, focus);
            if (now < nextCast) return false;
            boolean cast = switch (role) {
                case HEALER -> throwPotion(npc, boss, level);
                case WARDEN -> field(level, boss, focus == null ? nearestEnemy(level, boss) : focus);
                case GUNNER -> barrage(level, npc, boss, focus == null ? nearestEnemy(level, boss) : focus);
            };
            nextCast = now + (cast ? role.interval : 12);
            return false;
        }

        private void follow(GdynNpc npc, GdynNpc focus) {
            Vec3 forward = focus == null ? Vec3.directionFromRotation(0, boss.getYRot())
                    : focus.position().subtract(boss.position()).multiply(1, 0, 1).normalize();
            if (forward.horizontalDistanceSqr() < 0.01) forward = Vec3.directionFromRotation(0, boss.getYRot());
            Vec3 side = new Vec3(-forward.z, 0, forward.x);
            Vec3 guess = boss.position().subtract(forward.scale(4.5)).add(side.scale(role.side));
            if (!level.hasChunkAt(BlockPos.containing(guess))) return;
            Vec3 feet = Footing.snap(level, guess);
            if (feet == null) return;
            if (npc.position().distanceToSqr(feet) > 0.75 * 0.75) npc.getNavigation().moveTo(feet.x, feet.y, feet.z, 1.18);
            else npc.getNavigation().stop();
        }

        @Override public void stop(GdynNpc npc) { npc.getNavigation().stop(); }
        @Override public NpcActivity activity() { return NpcActivity.MOVING; }
        @Override public boolean automatic() { return true; }
    }

    private static GdynNpc lockedEnemy(GdynNpc boss) {
        return Targets.lockedBy(boss) instanceof GdynNpc enemy && Fight.isEnemy(boss, enemy)
                && boss.distanceToSqr(enemy) <= TARGET_RANGE * TARGET_RANGE ? enemy : null;
    }

    private static GdynNpc nearestEnemy(ServerLevel level, GdynNpc boss) {
        GdynNpc closest = null;
        double best = TARGET_RANGE * TARGET_RANGE;
        for (var candidate : ChunkCensus.around(level, boss.position(), TARGET_RANGE,
                enemy -> enemy instanceof GdynNpc && Fight.isEnemy(boss, enemy) && !enemy.isSpectator())) {
            if (!(candidate instanceof GdynNpc enemy)) continue;
            double distance = boss.distanceToSqr(enemy);
            if (distance > best) continue;
            best = distance;
            closest = enemy;
        }
        return closest;
    }

    private static boolean throwPotion(GdynNpc npc, GdynNpc boss, ServerLevel level) {
        if (boss.getHealth() >= boss.getMaxHealth() || npc.distanceToSqr(boss) > 12 * 12 || !npc.hasLineOfSight(boss)) return false;
        var potion = new ThrownPotion(level, npc);
        potion.setItem(PotionContents.createItemStack(Items.SPLASH_POTION, Potions.HEALING));
        Vec3 aim = boss.getBoundingBox().getCenter();
        Vec3 delta = aim.subtract(potion.position());
        double ticks = Math.clamp(Math.ceil(delta.horizontalDistance() / 0.69), 4, 16);
        potion.setDeltaMovement(delta.scale(1.0 / ticks).add(0, 0.025 * ticks, 0));
        if (!level.addFreshEntity(potion)) return false;
        npc.getLookControl().setLookAt(boss, 42, 40);
        npc.swing(InteractionHand.MAIN_HAND);
        npc.playSound(SoundEvents.SPLASH_POTION_THROW, 0.76F, 1.03F);
        return true;
    }

    private static boolean field(ServerLevel level, GdynNpc boss, GdynNpc enemy) {
        if (enemy == null || !level.hasChunkAt(enemy.blockPosition())) return false;
        Vec3 at = Footing.snap(level, enemy.position());
        if (at == null) return false;
        new BloodField(level, boss, at).start();
        return true;
    }

    private record BloodField(ServerLevel level, GdynNpc boss, Vec3 center) {
        private static final int LIFE = 96;
        private static final int PULSE = 16;
        private static final double RADIUS = 6;

        void start() {
            Shaders.at(level, center, FIELD, Shaders.ground(RADIUS).y(0.08).ticks(LIFE));
            Gdyn.later(level, PULSE, () -> tick(PULSE));
        }

        private void tick(int age) {
            if (age >= LIFE || !BloodGod.isActive(boss) || boss.level() != level || !level.hasChunkAt(BlockPos.containing(center))) return;
            AABB area = new AABB(center, center).inflate(RADIUS, 2.0, RADIUS);
            DamageSource source = boss.damageSources().source(DamageTypes.STARVE, boss);
            for (GdynNpc enemy : level.getEntitiesOfClass(GdynNpc.class, area, npc -> Fight.isEnemy(boss, npc))) {
                if (enemy.position().subtract(center).horizontalDistanceSqr() > RADIUS * RADIUS) continue;
                bleed(enemy, source);
            }
            if (level.getServer().isPvpAllowed()) {
                var factions = Factions.get(level.getServer());
                for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, area,
                        other -> other.isAlive() && !other.isSpectator() && !other.isCreative())) {
                    if (player.position().subtract(center).horizontalDistanceSqr() > RADIUS * RADIUS) continue;
                    var faction = factions.of(player.getUUID());
                    if (faction != null && factions.relation(boss.ownerKey(), Factions.sideOf(faction)) == Relation.HOSTILE) {
                        bleed(player, source);
                    }
                }
            }
            Gdyn.later(level, PULSE, () -> tick(age + PULSE));
        }

        private void bleed(LivingEntity enemy, DamageSource source) {
            if (!enemy.hurt(source, 2)) return;
            Vec3 at = enemy.getBoundingBox().getCenter();
            level.sendParticles(BLOOD, at.x, at.y, at.z, 5, 0.14, 0.20, 0.14, 0.016);
        }
    }

    private static boolean barrage(ServerLevel level, GdynNpc npc, GdynNpc boss, GdynNpc enemy) {
        if (enemy == null || npc.distanceToSqr(enemy) > 27 * 27) return false;
        Vec3 chest = npc.getEyePosition().add(0, -0.13, 0);
        Vec3 aim = enemy.getBoundingBox().getCenter().subtract(chest).normalize();
        if (aim.lengthSqr() < 0.01) return false;
        boolean any = false;
        for (int lane = -1; lane <= 1; lane++) {
            Vec3 direction = aim.yRot((float) Math.toRadians(lane * 30));
            var bolt = new VisualBolt(boss, direction);
            Vec3 from = chest.add(direction.scale(0.52));
            var projectile = bolt.launch(level, npc, from, direction.scale(VisualBolt.SPEED), new ItemStack(Items.RED_DYE), 0);
            if (projectile == null) continue;
            projectile.setNoGravity(true);
            bolt.travel(level, from);
            any = true;
        }
        if (any) {
            npc.getLookControl().setLookAt(enemy, 42, 40);
            npc.swing(InteractionHand.MAIN_HAND);
            npc.playSound(SoundEvents.EVOKER_CAST_SPELL, 0.62F, 0.82F);
        }
        return any;
    }

    private static final class VisualBolt extends CustomProj {
        private static final double SPEED = 0.92;
        private static final int LIFE = 24;
        private final GdynNpc boss;
        private final Vec3 direction;
        private long trail;
        private int age;

        VisualBolt(GdynNpc boss, Vec3 direction) {
            this.boss = boss;
            this.direction = direction;
        }

        void travel(ServerLevel level, Vec3 from) {
            Vec3 end = from.add(direction.scale(SPEED * LIFE));
            trail = Shaders.beam(level, end, from, STREAM, Shaders.beam(0.43).ticks(LIFE)
                    .param(0, 0.43 / (SPEED * LIFE)).param(1, level.random.nextDouble()).param(3, 1.0));
        }

        @Override
        public void onTick(ServerLevel level, ThrowableItemProjectile projectile) {
            if (++age >= LIFE) {
                finish(level, projectile);
                return;
            }
            projectile.setDeltaMovement(direction.scale(SPEED));
        }

        @Override
        public void onHit(ServerLevel level, ThrowableItemProjectile projectile, HitResult hit) {
            if (hit instanceof EntityHitResult entity && (!(entity.getEntity() instanceof GdynNpc npc) || !Fight.isEnemy(boss, npc))) return;
            Vec3 at = hit.getLocation();
            level.sendParticles(BLOOD, at.x, at.y, at.z, 13, 0.25, 0.26, 0.25, 0.047);
            Shaders.at(level, at, STREAM, Shaders.billboard(1.05).ticks(12).param(2, 1.0));
            finish(level, projectile);
        }

        private void finish(ServerLevel level, ThrowableItemProjectile projectile) {
            if (trail != 0) Shaders.stop(level, trail);
            projectile.discard();
        }
    }
}
