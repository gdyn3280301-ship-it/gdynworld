package combat;

import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.Cost;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.Fx;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.KeyframeAnim;
import com.gaodynasty.gdynworld.api.script.NpcAnimation;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.windcharge.WindCharge;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public class MountainSlam extends NpcScript {
    private static final double RANGE = 11;
    private static final double THROW_RANGE = 20;
    private static final double MACE_REACH = 3.5;
    private static final String WIND_CHARGE = "minecraft:wind_charge";
    private static final float RADIUS = 6;
    private static final int WINDUP = 6;
    private static final int LANDING_TICKS = 12;
    private static final int COLOR = 0xFFFF9B45;
    private static final String CRATER = "MountainSlam:impact";
    private static final String MACE_IMPACT = "MountainSlam:mace_impact";
    private static final ResourceLocation JUMP = ResourceLocation.parse("gdynworld:npc/mountain_slam_jump");
    private static final ResourceLocation DIVE = ResourceLocation.parse("gdynworld:npc/mountain_slam_dive");
    private static final ResourceLocation LAND = ResourceLocation.parse("gdynworld:npc/mountain_slam_land");
    private static final ResourceLocation THROW = ResourceLocation.parse("gdynworld:npc/mountain_throw_wind");
    private static final ResourceLocation MACE_RIGHT = ResourceLocation.parse("gdynworld:npc/mountain_mace_right");
    private static final ResourceLocation MACE_LEFT = ResourceLocation.parse("gdynworld:npc/mountain_mace_left");

    @Override
    public void onAttach(GdynNpc npc) {
        AnimationDefs.define(JUMP, KeyframeAnim.of(28, false, 30)
                .rotation("body", 0, 0, 0, 0).rotation("body", 4, 27, 0, 0)
                .rotation("body", 8, -19, 0, 0).rotation("body", 28, -8, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 4, 55, 0, -12)
                .rotation("right_arm", 8, -155, 0, -24).rotation("right_arm", 28, -148, 0, -24)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 4, 55, 0, 12)
                .rotation("left_arm", 8, -155, 0, 24).rotation("left_arm", 28, -148, 0, 24)
                .rotation("right_leg", 0, 0, 0, 0).rotation("right_leg", 4, -33, 0, 0)
                .rotation("right_leg", 8, -25, 0, 0).rotation("right_leg", 28, -18, 0, 0)
                .rotation("left_leg", 0, 0, 0, 0).rotation("left_leg", 4, -33, 0, 0)
                .rotation("left_leg", 8, 20, 0, 0).rotation("left_leg", 28, 14, 0, 0));
        AnimationDefs.define(DIVE, KeyframeAnim.of(10, true, 30)
                .rotation("body", 0, 28, 0, 0)
                .rotation("right_arm", 0, -92, -12, -16)
                .rotation("left_arm", 0, -92, 12, 16)
                .rotation("right_leg", 0, -20, 0, -7)
                .rotation("left_leg", 0, 10, 0, 7));
        AnimationDefs.define(LAND, KeyframeAnim.of(LANDING_TICKS, false, 30)
                .position("body", 0, 0, -3, 0).position("body", LANDING_TICKS, 0, 0, 0)
                .rotation("body", 0, 42, 0, 0).rotation("body", LANDING_TICKS, 0, 0, 0)
                .rotation("right_arm", 0, -55, 0, -28).rotation("right_arm", LANDING_TICKS, 0, 0, 0)
                .rotation("left_arm", 0, -55, 0, 28).rotation("left_arm", LANDING_TICKS, 0, 0, 0)
                .rotation("right_leg", 0, -32, 0, 0).rotation("right_leg", LANDING_TICKS, 0, 0, 0)
                .rotation("left_leg", 0, -32, 0, 0).rotation("left_leg", LANDING_TICKS, 0, 0, 0));
        AnimationDefs.define(THROW, KeyframeAnim.of(11, false, 22)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 3, -142, -12, -24)
                .rotation("right_arm", 5, -85, 0, 0).rotation("right_arm", 11, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 3, -125, 12, 24)
                .rotation("left_arm", 5, -85, 0, 0).rotation("left_arm", 11, 0, 0, 0));
        AnimationDefs.define(MACE_RIGHT, maceAnimation("right_arm", "left_arm", 1));
        AnimationDefs.define(MACE_LEFT, maceAnimation("left_arm", "right_arm", -1));
        Fx.define(MACE_IMPACT, Fx.create()
                .ring().size(0.35F, 3.4F).alpha(1, 0).time(0, 360).thickness(0.17F)
                .diamond().size(0.45F, 2.5F).alpha(0.96F, 0).time(0, 430).spin(130));
        Fx.define(CRATER, Fx.create()
                .ring().size(0.5F, RADIUS).alpha(1, 0).time(0, 460).thickness(0.23F)
                .ring().size(1, RADIUS * 1.12F).alpha(0.85F, 0).time(85, 600).thickness(0.12F).color(0xFFFFDDA0)
                .diamond().size(0.9F, RADIUS * 0.85F).alpha(0.8F, 0).time(0, 560).spin(100));
    }

    private static KeyframeAnim maceAnimation(String mainArm, String otherArm, int sign) {
        return KeyframeAnim.of(14, false, 31)
                .rotation("body", 0, 0, 0, 0).rotation("body", 5, -8, 30 * sign, 0)
                .rotation("body", 8, 20, -30 * sign, 0).rotation("body", 14, 0, 0, 0)
                .rotation(mainArm, 0, 0, 0, 0).rotation(mainArm, 5, -172, 25 * sign, -22 * sign)
                .rotation(mainArm, 8, -55, -28 * sign, 12 * sign).rotation(mainArm, 14, 0, 0, 0)
                .rotation(otherArm, 0, 0, 0, 0).rotation(otherArm, 5, -45, 22 * sign, 28 * sign)
                .rotation(otherArm, 8, -12, -10 * sign, 20 * sign).rotation(otherArm, 14, 0, 0, 0);
    }

    @Around("tree:lordera:combat/utility")
    public Node addSlam(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original
                : selector.withTask(4.5, this::slamTask).withTask(4.3, this::maceTask).withTask(2.35, this::throwTask);
    }

    private NpcTask slamTask(GdynNpc npc, LivingEntity enemy) {
        var slam = skill(Slam.class);
        if (slam == null || !slam.isReady() || !hasCharge(npc) || !readyToJump(npc)
                || npc.distanceToSqr(enemy) > slam.range() * slam.range() || !npc.hasLineOfSight(enemy)) {
            return null;
        }
        var target = new SkillTarget(TargetType.POINT, enemy.position(), enemy, null, null);
        return Effects.task(npc, "MountainSlam.Slam", target, true);
    }

    private NpcTask throwTask(GdynNpc npc, LivingEntity enemy) {
        var throwWind = skill(ThrowWind.class);
        if (throwWind == null || !throwWind.isReady() || !hasCharge(npc) || !npc.hasLineOfSight(enemy)
                || npc.distanceToSqr(enemy) > throwWind.range() * throwWind.range()) {
            return null;
        }
        return Effects.task(npc, "MountainSlam.ThrowWind",
                new SkillTarget(TargetType.UNIT, enemy.position(), enemy, null, null), true);
    }

    private NpcTask maceTask(GdynNpc npc, LivingEntity enemy) {
        var mace = skill(MaceStrike.class);
        if (mace == null || !mace.isReady() || !canStrike(npc, enemy, mace.range())) {
            return null;
        }
        return Effects.task(npc, "MountainSlam.MaceStrike",
                new SkillTarget(TargetType.UNIT, enemy.position(), enemy, null, null), true);
    }

    @Effect(target = TargetType.POINT, range = RANGE, walkTo = false, cooldown = 180,
            costs = @Cost(item = WIND_CHARGE, amount = 1),
            tags = "attack", color = COLOR, castFx = "")
    public static final class Slam extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(readyToJump(npc), "fail.gdynworld.mountain_slam.no_takeoff"))
                    .point("at");
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new Leap(target);
        }
    }

    @Effect(target = TargetType.UNIT, range = THROW_RANGE, walkTo = false, cooldown = 32,
            costs = @Cost(item = WIND_CHARGE, amount = 1), body = "lordera:hands",
            tags = "attack", color = 0xFFBCEAFF, castFx = "")
    public static final class ThrowWind extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.enemyUnits("enemy").alive());
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new WindThrow(target.entity(), range());
        }
    }

    @Effect(target = TargetType.UNIT, range = MACE_REACH, cooldown = 42, body = "lordera:hands",
            tags = "attack", color = 0xFFFFD784, castFx = "")
    public static final class MaceStrike extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(npc.getMainHandItem().is(Items.MACE), "fail.gdynworld.mountain_slam.no_mace"))
                    .then(Select.enemyUnits("enemy").alive());
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new HeavyStrike(target.entity(), range());
        }
    }

    private static final class HeavyStrike implements NpcTask {
        private final LivingEntity enemy;
        private final double range;
        private int elapsed;
        private int animation;
        private boolean hit;

        private HeavyStrike(LivingEntity enemy, double range) {
            this.enemy = enemy;
            this.range = range;
        }

        @Override
        public void start(GdynNpc npc) {
            if (canStrike(npc, enemy, range)) {
                var pose = npc.getMainArm() == HumanoidArm.LEFT ? MACE_LEFT : MACE_RIGHT;
                animation = NpcAnimation.play(npc, pose, 14);
            }
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0 || !canStrike(npc, enemy, range)) {
                return true;
            }
            npc.getLookControl().setLookAt(enemy, 40, 40);
            if (++elapsed < 8) {
                return false;
            }
            if (npc.level() instanceof ServerLevel level && npc.doHurtTarget(enemy)) {
                hit = true;
                maceImpact(level, npc, enemy);
            }
            return true;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (!hit && animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
        }

        @Override public boolean succeeded() { return hit; }
        @Override public long body() { return BodyParts.HANDS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static final class WindThrow implements NpcTask {
        private final LivingEntity enemy;
        private final double range;
        private int elapsed;
        private int animation;
        private boolean thrown;

        private WindThrow(LivingEntity enemy, double range) {
            this.enemy = enemy;
            this.range = range;
        }

        @Override
        public void start(GdynNpc npc) {
            animation = NpcAnimation.play(npc, THROW, 11);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (enemy == null || !Fight.isEnemy(npc, enemy) || enemy.level() != npc.level()) {
                return true;
            }
            npc.getLookControl().setLookAt(enemy, 40, 40);
            if (++elapsed < 5) {
                return false;
            }
            if (npc.level() instanceof ServerLevel level && hasCharge(npc) && npc.hasLineOfSight(enemy)
                    && npc.distanceToSqr(enemy) <= range * range) {
                Vec3 eyes = npc.getEyePosition();
                Vec3 direction = enemy.getBoundingBox().getCenter().subtract(eyes).normalize();
                var charge = new WindCharge(level, eyes.x, eyes.y - 0.1, eyes.z, direction);
                charge.setOwner(npc);
                charge.shoot(direction.x, direction.y, direction.z, 1.5F, 0.45F);
                thrown = level.addFreshEntity(charge);
                if (thrown) {
                    npc.playSound(SoundEvents.WIND_CHARGE_THROW, 0.9F, 1.12F);
                    level.sendParticles(ParticleTypes.CLOUD, eyes.x, eyes.y, eyes.z, 12, 0.18, 0.18, 0.18, 0.12);
                }
            }
            return true;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (!thrown) {
                NpcAnimation.stop(npc, animation);
            }
        }

        @Override public boolean succeeded() { return thrown; }
        @Override public long body() { return BodyParts.HANDS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static final class Leap implements NpcTask {
        private final SkillTarget target;
        private Vec3 aim;
        private double takeoffY;
        private double highestY;
        private int elapsed;
        private int animation;
        private boolean diving;
        private boolean impacted;

        private Leap(SkillTarget target) {
            this.target = target;
        }

        @Override
        public void start(GdynNpc npc) {
            if (readyToJump(npc)) {
                npc.getNavigation().stop();
                aim = target.currentPos();
                takeoffY = npc.getY();
                highestY = takeoffY;
                animation = NpcAnimation.play(npc, JUMP, 28);
            }
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (aim == null || !(npc.level() instanceof ServerLevel level) || npc.isInWater() || npc.isInLava()) {
                return true;
            }
            if (++elapsed < WINDUP) {
                return false;
            }
            if (elapsed == WINDUP) {
                if (!readyToJump(npc)) {
                    return true;
                }
                puff(level, npc.position(), 40);
                npc.playSound(SoundEvents.BREEZE_JUMP, 1.1F, 0.75F);
                steer(npc, 1.8);
                return false;
            }
            highestY = Math.max(highestY, npc.getY());
            if (npc.onGround()) {
                if (highestY - takeoffY < 1 || !hasCharge(npc)) {
                    return true;
                }
                impact(level, npc);
                NpcAnimation.stop(npc, animation);
                animation = NpcAnimation.play(npc, LAND, LANDING_TICKS);
                impacted = true;
                return true;
            }
            if (elapsed >= 65) {
                return true;
            }
            npc.fallDistance = 0;
            if (!diving && (npc.getDeltaMovement().y <= 0.09 || elapsed >= 27)) {
                diving = true;
                NpcAnimation.stop(npc, animation);
                animation = NpcAnimation.play(npc, DIVE, 0);
                npc.playSound(SoundEvents.BREEZE_WHIRL, 1.0F, 0.55F);
            }
            steer(npc, diving ? -2.7 : npc.getDeltaMovement().y);
            if (elapsed % 2 == 0) {
                Vec3 p = npc.getBoundingBox().getCenter();
                level.sendParticles(ParticleTypes.CLOUD, p.x, p.y, p.z, diving ? 15 : 6, 0.34, 0.48, 0.34, 0.09);
                if (diving) {
                    level.sendParticles(ParticleTypes.CRIT, p.x, p.y, p.z, 16, 0.38, 0.48, 0.38, 0.23);
                }
            }
            return false;
        }

        private void steer(GdynNpc npc, double lift) {
            Vec3 horizontal = aim.subtract(npc.position()).multiply(1, 0, 1);
            Vec3 travel = horizontal.normalize().scale(Math.min(0.58, horizontal.length() * 0.22));
            npc.setDeltaMovement(travel.x, lift, travel.z);
            npc.hasImpulse = true;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (!impacted && animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
        }

        @Override public boolean succeeded() { return impacted; }
        @Override public long body() { return BodyParts.HANDS.bit() | BodyParts.LEGS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static boolean readyToJump(GdynNpc npc) {
        return npc.onGround() && !npc.isInWater() && !npc.isInLava() && !npc.isPassenger()
                && npc.level().noCollision(npc, npc.getBoundingBox().expandTowards(0, 1.25, 0));
    }

    private static boolean hasCharge(GdynNpc npc) {
        return Gdyn.Items.count(npc.backpack(), Items.WIND_CHARGE) > 0;
    }

    private static boolean canStrike(GdynNpc npc, LivingEntity enemy, double range) {
        return enemy != null && enemy.level() == npc.level() && npc.getMainHandItem().is(Items.MACE)
                && Fight.isEnemy(npc, enemy) && npc.distanceToSqr(enemy) <= range * range && npc.hasLineOfSight(enemy);
    }

    private static void maceImpact(ServerLevel level, GdynNpc npc, LivingEntity enemy) {
        Vec3 p = enemy.getBoundingBox().getCenter();
        Fx.at(level, enemy.position().add(0, 0.1, 0), MACE_IMPACT, 0xFFFFD784);
        npc.playSound(SoundEvents.MACE_SMASH_GROUND_HEAVY, 1.2F, 0.79F);
        level.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.CRIT, p.x, p.y, p.z, 42, 0.4, 0.47, 0.4, 0.32);
        level.sendParticles(ParticleTypes.CLOUD, p.x, p.y, p.z, 36, 0.52, 0.32, 0.52, 0.21);
        if (enemy.isAlive() && enemy.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) < 1) {
            Vec3 away = enemy.position().subtract(npc.position()).multiply(1, 0, 1).normalize();
            if (away.lengthSqr() < 0.01) {
                away = Vec3.directionFromRotation(0, npc.getYRot());
            }
            enemy.setDeltaMovement(away.x * 2.5, Math.max(0.72, enemy.getDeltaMovement().y), away.z * 2.5);
            enemy.hasImpulse = true;
            enemy.hurtMarked = true;
            Gdyn.later(level, 2, () -> maceTrail(level, enemy, 4));
        }
    }

    private static void maceTrail(ServerLevel level, LivingEntity enemy, int pulses) {
        if (enemy.isRemoved() || !enemy.isAlive() || enemy.level() != level) {
            return;
        }
        Vec3 p = enemy.getBoundingBox().getCenter();
        level.sendParticles(ParticleTypes.CLOUD, p.x, p.y, p.z, 12, 0.22, 0.26, 0.22, 0.08);
        if (pulses > 1 && !enemy.onGround()) {
            Gdyn.later(level, 2, () -> maceTrail(level, enemy, pulses - 1));
        }
    }

    private static void impact(ServerLevel level, GdynNpc npc) {
        Vec3 p = npc.position();
        npc.setDeltaMovement(Vec3.ZERO);
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, npc.getBoundingBox().inflate(RADIUS),
                candidate -> Fight.isEnemy(npc, candidate) && npc.distanceToSqr(candidate) <= RADIUS * RADIUS
                        && npc.hasLineOfSight(candidate))) {
            float damage = (float) (26 - 12 * npc.distanceTo(enemy) / RADIUS);
            if (enemy.hurt(npc.damageSources().mobAttack(npc), damage) && enemy.isAlive()) {
                if (enemy instanceof GdynNpc) {
                    enemy.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 1), npc);
                }
                if (enemy.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) < 1) {
                    Vec3 away = enemy.position().subtract(p).multiply(1, 0, 1).normalize();
                    enemy.push(away.x * 0.85, 0.38, away.z * 0.85);
                    enemy.hurtMarked = true;
                }
            }
        }
        Fx.at(level, p.add(0, 0.1, 0), CRATER, COLOR);
        npc.playSound(SoundEvents.GENERIC_EXPLODE.value(), 1.55F, 0.65F);
        npc.playSound(SoundEvents.IRON_GOLEM_ATTACK, 1.2F, 0.6F);
        var state = level.getBlockState(npc.blockPosition().below());
        var debris = new BlockParticleOption(ParticleTypes.BLOCK, state.isAir() ? Blocks.STONE.defaultBlockState() : state);
        level.sendParticles(debris, p.x, p.y + 0.25, p.z, 135, 2.2, 0.36, 2.2, 0.19);
        level.sendParticles(ParticleTypes.CRIT, p.x, p.y + 0.35, p.z, 75, 1.6, 0.3, 1.6, 0.48);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, p.x, p.y + 0.5, p.z, 1, 0, 0, 0, 0);
        puff(level, p, 100);
        for (int i = 0; i < 16; i++) {
            double angle = i * (Math.PI * 2 / 16);
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            level.sendParticles(ParticleTypes.CLOUD, p.x + dx * 1.6, p.y + 0.24, p.z + dz * 1.6,
                    0, dx, 0.11, dz, 0.68);
        }
    }

    private static void puff(ServerLevel level, Vec3 p, int count) {
        level.sendParticles(ParticleTypes.POOF, p.x, p.y + 0.25, p.z, count, 1.2, 0.28, 1.2, 0.22);
    }
}
