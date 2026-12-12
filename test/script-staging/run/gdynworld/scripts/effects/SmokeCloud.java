package effects;

import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;

import com.gaodynasty.gdynworld.api.script.CustomField;
import com.gaodynasty.gdynworld.api.script.CustomProj;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public class SmokeCloud extends NpcScript {
    @Around("tree:lordera:combat/utility")
    public Node addSmoke(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original : selector.withTask(1.7, (actor, enemy) -> {
            var effect = skill(ThrowSmoke.class);
            if (effect == null || !effect.isReady()) {
                return null;
            }
double d2 = npc.distanceToSqr(enemy);
            if (d2 < 25 || d2 > THROW_RANGE * THROW_RANGE || !npc.hasLineOfSight(enemy)
                    || !npc.level().getEntitiesOfClass(GdynNpc.class, enemy.getBoundingBox().inflate(RADIUS),
                            ally -> npc.ownerKey().equals(ally.ownerKey())).isEmpty()) {
                return null;
            }
            return Effects.task(actor, "SmokeCloud.ThrowSmoke", new SkillTarget(TargetType.POINT, enemy.position(), null, null, null), true);
        });
    }

    private static final double THROW_RANGE = 12;
    private static final float RADIUS = 3.5F;
    private static final int DURATION = 100;

    @Effect(cooldown = 160, body = "lordera:hands", color = 0xFF9DABB1)
    public static final class ThrowSmoke extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.point("at").within(THROW_RANGE));
        }

        @Override
        public com.gaodynasty.gdynworld.internal.npc.task.NpcTask task(SkillTarget target) {
            fire(target.actor(GdynNpc.class), target);
            return null;
        }

        private void fire(GdynNpc npc, SkillTarget target) {
            if (!(npc.level() instanceof ServerLevel level)
                    || npc.distanceToSqr(target.currentPos()) > THROW_RANGE * THROW_RANGE) {
                return;
            }
            Vec3 origin = npc.getEyePosition();
            Vec3 velocity = target.currentPos().subtract(origin).normalize().scale(0.85).add(0, 0.12, 0);
            new Canister().launch(level, npc, origin, velocity, Items.GUNPOWDER.getDefaultInstance());
        }
    }

    private static final class Canister extends CustomProj {
        @Override
        public void onTick(ServerLevel level, ThrowableItemProjectile projectile) {
            if (projectile.tickCount >= 60) {
                projectile.discard();
            }
        }

        @Override
        public void onHit(ServerLevel level, ThrowableItemProjectile projectile, HitResult hit) {
            Vec3 at = hit.getLocation();
            LivingEntity owner = projectile.getOwner() instanceof LivingEntity living ? living : null;
            new SmokeField().spawn(level, owner, at, RADIUS, DURATION, ParticleTypes.LARGE_SMOKE);
            projectile.discard();
        }
    }

    private static final class SmokeField extends CustomField {
        @Override
        protected boolean tracksMembers() {
            return false;
        }

        @Override
        protected void configure(AreaEffectCloud cloud) {
            cloud.setRadiusPerTick(-0.02F);
            cloud.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40));
        }
    }
}
