package combat;

import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.CustomProj;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class ThrowTnt extends NpcScript {
    private static final float BLAST_RADIUS = 4.0F;
    private static final float VISUAL_SCALE = 2.0F;
    private static final double THROW_RANGE = 16;
    private static final double COMBAT_MIN_DISTANCE = 9;
    private static final double HORIZONTAL_SPEED = 0.52;
    private static final double AIR_DRAG = 0.99;
    private static final double GRAVITY = 0.03;
    private static final int RELEASE_TICK = 7;
    private static final int THROW_TICKS = 13;
    private static final ResourceLocation THROW_RIGHT = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/throw_tnt_right");
    private static final ResourceLocation THROW_LEFT = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/throw_tnt_left");

    @Around("tree:lordera:combat/utility")
    public Node addThrow(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector != null ? selector.withTask(2, this::throwTask) : original;
    }

    private NpcTask throwTask(GdynNpc npc, LivingEntity enemy) {
        Throw throwing = skill(Throw.class);
        if (throwing == null || !throwing.isReady() || !canThrowAt(npc, enemy) || findAmmo(npc) == null) {
            return null;
        }
        var target = new SkillTarget(TargetType.UNIT, enemy.position(), enemy, null, null);
        return Effects.task(npc, "ThrowTnt.Throw", target, true);
    }

    @Effect(target = TargetType.POINT, cooldown = 20, body = "lordera:hands")
    public static final class Throw extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root()
                    .ownerCheck((GdynNpc npc) -> Usable.when(findAmmo(npc) != null, "fail.gdynworld.throw_tnt.no_ammo"))
                    .then(Select.point("at").within(THROW_RANGE));
        }

        @Override
        public NpcTask task(SkillTarget target) {
            GdynNpc npc = target.actor(GdynNpc.class);
            return new Throwing(target);
        }
    }

    private static final class Throwing implements NpcTask {
        private final SkillTarget target;
        private int elapsed = -1;
        private int animation;
        private boolean thrown;
        private String failure;

        private Throwing(SkillTarget target) {
            this.target = target;
        }

        @Override
        public void start(GdynNpc npc) {
            Ammo ammo = findAmmo(npc);
            if (ammo == null) {
                failure = "fail.gdynworld.throw_tnt.no_ammo";
                return;
            }
            HumanoidArm arm = npc.getMainArm();
            if (ammo.hand() == InteractionHand.OFF_HAND) {
                arm = arm.getOpposite();
            }
            animation = NpcAnimation.play(npc, arm == HumanoidArm.LEFT ? THROW_LEFT : THROW_RIGHT, THROW_TICKS + 1);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (failure != null) {
                return true;
            }
            if (++elapsed == RELEASE_TICK) {
                release(npc);
            }
            return failure != null || elapsed >= THROW_TICKS;
        }

        private void release(GdynNpc npc) {
            Ammo ammo = findAmmo(npc);
            if (ammo == null) {
                failure = "fail.gdynworld.throw_tnt.no_ammo";
                return;
            }
            if (!(npc.level() instanceof ServerLevel level)) {
                failure = "fail.gdynworld.throw_tnt.launch_failed";
                return;
            }
            LivingEntity enemy = target.entity();
            if (enemy != null && !canThrowAt(npc, enemy)) {
                failure = "fail.gdynworld.target_gone";
                return;
            }
            Vec3 origin = npc.getEyePosition();
            Vec3 aim = enemy != null ? enemy.position().add(0, -0.05, 0) : target.currentPos();
            if (npc.distanceToSqr(aim) > THROW_RANGE * THROW_RANGE) {
                failure = "fail.gdynworld.out_of_range";
                return;
            }
            Vec3 velocity = arcTo(aim.subtract(origin));
            if (new ImpactTnt().launch(level, npc, origin, velocity, Items.TNT.getDefaultInstance(), VISUAL_SCALE) == null) {
                failure = "fail.gdynworld.throw_tnt.launch_failed";
                return;
            }
            ammo.consume(npc);
            npc.playSound(SoundEvents.SNOWBALL_THROW, 0.9F, 0.65F);
            thrown = true;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (animation != 0) {
                NpcAnimation.stop(npc, animation);
                animation = 0;
            }
        }

        @Override public boolean succeeded() { return thrown; }
        @Override public String failReason() { return failure; }
        @Override public long body() { return BodyParts.HANDS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static boolean canThrowAt(GdynNpc npc, LivingEntity enemy) {
        double distanceSqr = npc.distanceToSqr(enemy);
        return distanceSqr >= COMBAT_MIN_DISTANCE * COMBAT_MIN_DISTANCE
                && distanceSqr <= THROW_RANGE * THROW_RANGE
                && Fight.isEnemy(npc, enemy)
                && npc.hasLineOfSight(enemy);
    }

    private static Vec3 arcTo(Vec3 offset) {
        double ticks = Math.max(6, Math.ceil(offset.horizontalDistance() / HORIZONTAL_SPEED));
        // 原版每刻飞行后施加空气阻力与重力。根据飞行时间倒推初速度。
        double travel = (1 - Math.pow(AIR_DRAG, ticks)) / (1 - AIR_DRAG);
        double gravityLoss = GRAVITY * (ticks - travel) / (1 - AIR_DRAG);
        return new Vec3(offset.x / travel, (offset.y + gravityLoss) / travel, offset.z / travel);
    }

    private static final class ImpactTnt extends CustomProj {
        @Override
        public void onTick(ServerLevel level, ThrowableItemProjectile projectile) {
            if (projectile.tickCount >= 100) {
                projectile.discard();
            } else if (projectile.tickCount % 2 == 0) {
                Vec3 tail = projectile.position().subtract(projectile.getDeltaMovement().scale(0.8));
                level.sendParticles(ParticleTypes.LARGE_SMOKE, tail.x, tail.y, tail.z, 6, 0.19, 0.19, 0.19, 0.025);
                level.sendParticles(ParticleTypes.SMOKE, tail.x, tail.y, tail.z, 8, 0.12, 0.12, 0.12, 0.03);
                level.sendParticles(ParticleTypes.FLAME, tail.x, tail.y, tail.z, 2, 0.07, 0.07, 0.07, 0.02);
            }
        }

        @Override
        public void onHit(ServerLevel level, ThrowableItemProjectile projectile, HitResult hit) {
            if (hit instanceof BlockHitResult block) {
                Vec3 origin = block.getLocation().add(Vec3.atLowerCornerOf(block.getDirection().getNormal()).scale(0.05));
                projectile.discard();
                level.explode(projectile, origin.x, origin.y, origin.z, BLAST_RADIUS, Level.ExplosionInteraction.TNT);
                level.sendParticles(ParticleTypes.LARGE_SMOKE, origin.x, origin.y, origin.z, 24, 0.8, 0.6, 0.8, 0.06);
                level.sendParticles(ParticleTypes.FLAME, origin.x, origin.y, origin.z, 14, 0.55, 0.45, 0.55, 0.07);
            }
        }
    }

    private static Ammo findAmmo(GdynNpc npc) {
        for (InteractionHand hand : InteractionHand.values()) {
            if (npc.getItemInHand(hand).is(Items.TNT)) {
                return new Ammo(hand, -1);
            }
        }
        for (int slot = 0; slot < npc.backpack().getSlots(); slot++) {
            if (npc.backpack().getStackInSlot(slot).is(Items.TNT)) {
                return new Ammo(null, slot);
            }
        }
        return null;
    }

    private record Ammo(InteractionHand hand, int slot) {
        void consume(GdynNpc npc) {
            if (hand != null) {
                npc.getItemInHand(hand).shrink(1);
            } else {
                npc.backpack().extractItem(slot, 1, false);
            }
        }
    }
}
