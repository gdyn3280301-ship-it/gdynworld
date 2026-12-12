package combat;

import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Effects;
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
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public class SuperArcher extends NpcScript {
    private static final double RETREAT_DISTANCE = 6;
    private static final double RANGE = 20;
    private static final double MIN_ARROW_BASE_DAMAGE = 6.0;
    private static final double ARROW_DAMAGE_MULTIPLIER = 2.5;
    private static final ResourceLocation RIGHT_ANIMATION = ResourceLocation.parse("gdynworld:npc/super_archer_right");
    private static final ResourceLocation LEFT_ANIMATION = ResourceLocation.parse("gdynworld:npc/super_archer_left");
    private long retryRetreatAt;

    @Override
    public void onAttach(GdynNpc npc) {
        AnimationDefs.define(RIGHT_ANIMATION, volleyAnimation("right_arm", "left_arm", 1));
        AnimationDefs.define(LEFT_ANIMATION, volleyAnimation("left_arm", "right_arm", -1));
    }

    private static KeyframeAnim volleyAnimation(String bowArm, String drawArm, int side) {
        return KeyframeAnim.of(4, true, 24)
                .rotation(bowArm, 0, -90, -6 * side, 0)
                .rotation(bowArm, 4, -90, -6 * side, 0)
                .rotation(drawArm, 0, -90, 27 * side, 0)
                .rotation(drawArm, 2, -96, 34 * side, 0)
                .rotation(drawArm, 4, -90, 27 * side, 0);
    }

    @Around("tree:lordera:combat/utility")
    public Node addArchery(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original
                : selector.withCandidate(this::retreatChoice).withTask(2.8, this::volleyTask);
    }

    private UtilitySelector.Choice retreatChoice(GdynNpc npc, LivingEntity enemy) {
        if (!equipped(npc) || npc.distanceToSqr(enemy) >= RETREAT_DISTANCE * RETREAT_DISTANCE
                || npc.level().getGameTime() < retryRetreatAt) {
            return null;
        }
        return new UtilitySelector.Choice(3.2, () -> new Retreat(enemy));
    }

    private NpcTask volleyTask(GdynNpc npc, LivingEntity enemy) {
        var volley = skill(Volley.class);
        if (volley == null || !volley.isReady() || !equipped(npc) || !canShoot(npc, enemy, volley.range())) {
            return null;
        }
        var target = new SkillTarget(TargetType.UNIT, enemy.position(), enemy, null, null);
        return Effects.task(npc, "SuperArcher.Volley", target, true);
    }

    @Effect(target = TargetType.UNIT, range = RANGE, walkTo = false,
            tags = "attack", body = "lordera:hands", color = 0xFFE7AD62, castFx = "")
    public static final class Volley extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(equipped(npc), "fail.gdynworld.super_archer.no_gear"))
                    .then(Select.enemyUnits("enemy").alive());
        }

        @Override
        public NpcTask task(SkillTarget target) {
            return new Shoot(target.entity(), range());
        }
    }

    private final class Retreat implements Node {
        private final LivingEntity enemy;
        private int elapsed;

        private Retreat(LivingEntity enemy) {
            this.enemy = enemy;
        }

        @Override
        public void start(GdynNpc npc) {
            Vec3 away = npc.position().subtract(enemy.position()).multiply(1, 0, 1).normalize();
            if (away.lengthSqr() < 0.01) {
                away = new Vec3(1, 0, 0);
            }
            for (float angle : new float[] {0, 0.8F, -0.8F}) {
                BlockPos goal = BlockPos.containing(npc.position().add(away.yRot(angle).scale(7)));
                var path = npc.getNavigation().createPath(goal, 1);
                if (path != null && path.canReach() && npc.getNavigation().moveTo(path, 1.2)) {
                    return;
                }
            }
        }

        @Override
        public Status tick(GdynNpc npc) {
            npc.getLookControl().setLookAt(enemy, 25, 25);
            return !enemy.isAlive() || npc.distanceToSqr(enemy) >= 9 * 9
                    || npc.getNavigation().isDone() || ++elapsed >= 26 ? Status.SUCCESS : Status.RUNNING;
        }

        @Override
        public void stop(GdynNpc npc) {
            npc.getNavigation().stop();
            retryRetreatAt = npc.level().getGameTime() + 12;
        }

        @Override public String phase() { return ""; }
        @Override public long body() { return BodyParts.LEGS.bit(); }
    }

    private static final class Shoot implements NpcTask {
        private final LivingEntity enemy;
        private final double range;
        private int drawAnimation;
        private int fired;
        private boolean startedAtRange;

        private Shoot(LivingEntity enemy, double range) {
            this.enemy = enemy;
            this.range = range;
        }

        @Override
        public void start(GdynNpc npc) {
            if (equipped(npc) && !npc.isUsingItem() && canShoot(npc, enemy, range)) {
                npc.startUsingItem(InteractionHand.MAIN_HAND);
                var motion = npc.getMainArm() == HumanoidArm.LEFT ? LEFT_ANIMATION : RIGHT_ANIMATION;
                drawAnimation = NpcAnimation.play(npc, motion, 0);
                startedAtRange = npc.distanceToSqr(enemy) >= RETREAT_DISTANCE * RETREAT_DISTANCE;
            }
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (drawAnimation == 0 || !npc.getMainHandItem().is(Items.BOW)
                    || !canShoot(npc, enemy, range) || !(npc.level() instanceof ServerLevel level)) {
                return true;
            }
            if (startedAtRange && npc.distanceToSqr(enemy) < RETREAT_DISTANCE * RETREAT_DISTANCE) {
                return true;
            }
            npc.getLookControl().setLookAt(enemy, 40, 40);
            if (!shootArrow(level, npc, enemy)) {
                return true;
            }
            if (fired++ % 5 == 0) {
                npc.getMainHandItem().hurtAndBreak(npc.scaledWear(1), npc, EquipmentSlot.MAINHAND);
            }
            if ((fired - 1) % 3 == 0) {
                npc.playSound(SoundEvents.ARROW_SHOOT, 0.95F, 1.14F);
                Vec3 muzzle = npc.getEyePosition().add(enemy.getEyePosition().subtract(npc.getEyePosition()).normalize());
                level.sendParticles(ParticleTypes.CRIT, muzzle.x, muzzle.y, muzzle.z, 3, 0.16, 0.12, 0.16, 0.15);
            }
            return false;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (drawAnimation != 0) {
                npc.stopUsingItem();
                NpcAnimation.stop(npc, drawAnimation);
            }
        }

        @Override public boolean succeeded() { return fired > 0; }
        @Override public long body() { return BodyParts.HANDS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static boolean shootArrow(ServerLevel level, GdynNpc npc, LivingEntity enemy) {
        int slot = arrowSlot(npc);
        if (slot < 0) {
            return false;
        }
        ItemStack ammo = npc.backpack().getStackInSlot(slot).copyWithCount(1);
        AbstractArrow arrow = ProjectileUtil.getMobArrow(npc, ammo, 1, npc.getMainHandItem());
        arrow.setBaseDamage(Math.max(MIN_ARROW_BASE_DAMAGE, arrow.getBaseDamage() * ARROW_DAMAGE_MULTIPLIER));
        Vec3 aim = new Vec3(enemy.getX() - arrow.getX(), enemy.getY(0.45) - arrow.getY(), enemy.getZ() - arrow.getZ());
        arrow.shoot(aim.x, aim.y + aim.horizontalDistance() * 0.135, aim.z, 2.35F, 0.4F);
        if (!level.addFreshEntity(arrow)) {
            return false;
        }
        npc.backpack().extractItem(slot, 1, false);
        return true;
    }

    private static boolean canShoot(GdynNpc npc, LivingEntity enemy, double range) {
        return enemy != null && enemy.level() == npc.level() && Fight.isEnemy(npc, enemy)
                && npc.distanceToSqr(enemy) <= range * range && npc.hasLineOfSight(enemy);
    }

    private static boolean equipped(GdynNpc npc) {
        return npc.getMainHandItem().is(Items.BOW) && arrowSlot(npc) >= 0;
    }

    private static int arrowSlot(GdynNpc npc) {
        var backpack = npc.backpack();
        for (int slot = 0; slot < backpack.getSlots(); slot++) {
            if (backpack.getStackInSlot(slot).is(Items.ARROW)) {
                return slot;
            }
        }
        return -1;
    }
}
