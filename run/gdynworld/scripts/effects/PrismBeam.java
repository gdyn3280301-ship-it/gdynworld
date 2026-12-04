package effects;

import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;

import com.gaodynasty.gdynworld.api.script.CustomBeam;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

public class PrismBeam extends NpcScript {
    @Around("tree:lordera:combat/utility")
    public Node addPrism(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original : selector.withTask(2.25, (actor, enemy) -> {
            var effect = skill(FireBeam.class);
            if (effect == null || !effect.isReady()) {
                return null;
            }
if (!(enemy instanceof GdynNpc) || npc.distanceToSqr(enemy) > RANGE * RANGE || !npc.hasLineOfSight(enemy)) {
                return null;
            }
            return Effects.task(actor, "PrismBeam.FireBeam", new SkillTarget(TargetType.POINT, enemy.getBoundingBox().getCenter(), null, null, null), true);
        });
    }

    private static final double RANGE = 16;

    @Effect(cooldown = 60, body = "lordera:hands", color = 0xFFE6A8FF)
    public static final class FireBeam extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.point("at").within(RANGE));
        }

        @Override
        public com.gaodynasty.gdynworld.internal.npc.task.NpcTask task(SkillTarget target) {
            fire(target.actor(GdynNpc.class), target);
            return null;
        }

        private void fire(GdynNpc npc, SkillTarget target) {
            if (!(npc.level() instanceof ServerLevel level)) {
                return;
            }
            Vec3 from = npc.getEyePosition();
            new DamageBeam().fire(level, npc, from, target.currentPos().subtract(from), RANGE);
        }
    }

    private static final class DamageBeam extends CustomBeam {
        @Override
        protected boolean accepts(LivingEntity owner, LivingEntity target) {
            return owner instanceof GdynNpc npc && target instanceof GdynNpc enemy && Gdyn.World.hostile(npc, enemy);
        }

        @Override
        protected void draw(ServerLevel level, Vec3 from, Vec3 to) {
            int points = Math.max(1, (int) Math.ceil(from.distanceTo(to) * 4));
            for (int i = 0; i <= points; i++) {
                Vec3 at = from.lerp(to, (double) i / points);
                level.sendParticles(ParticleTypes.END_ROD, at.x, at.y, at.z, 1, 0, 0, 0, 0);
            }
        }

        @Override
        protected void onHitEntity(ServerLevel level, LivingEntity owner, LivingEntity target) {
            target.hurt(owner.damageSources().indirectMagic(owner, owner), 3.0F);
        }
    }
}
