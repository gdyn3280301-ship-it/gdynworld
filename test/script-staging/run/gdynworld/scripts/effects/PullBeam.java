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

public class PullBeam extends NpcScript {
    @Around("tree:lordera:combat/utility")
    public Node addPull(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original : selector.withTask(1.9, (actor, enemy) -> {
            var effect = skill(Pull.class);
            if (effect == null || !effect.isReady()) {
                return null;
            }
double d2 = npc.distanceToSqr(enemy);
            if (!(enemy instanceof GdynNpc) || d2 < 16 || d2 > RANGE * RANGE || !npc.hasLineOfSight(enemy)) {
                return null;
            }
            return Effects.task(actor, "PullBeam.Pull", new SkillTarget(TargetType.UNIT, enemy.position(), enemy, null, null), true);
        });
    }

    private static final double RANGE = 12;

    @Effect(cooldown = 90, body = "lordera:hands", color = 0xFFB985FF)
    public static final class Pull extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.enemyUnits("enemy").npcs().within(RANGE));
        }

        @Override
        public com.gaodynasty.gdynworld.internal.npc.task.NpcTask task(SkillTarget target) {
            fire(target.actor(GdynNpc.class), target);
            return null;
        }

        private void fire(GdynNpc npc, SkillTarget target) {
            if (npc.level() instanceof ServerLevel level && target.entity() instanceof GdynNpc enemy
                    && enemy.level() == level && npc.distanceToSqr(enemy) <= RANGE * RANGE) {
                Vec3 from = npc.getEyePosition();
                new AttractionBeam().fire(level, npc, from, enemy.getBoundingBox().getCenter().subtract(from), RANGE);
            }
        }
    }

    private static final class AttractionBeam extends CustomBeam {
        @Override
        protected boolean accepts(LivingEntity owner, LivingEntity target) {
            return owner instanceof GdynNpc npc && target instanceof GdynNpc enemy && Gdyn.World.hostile(npc, enemy);
        }

        @Override
        protected void draw(ServerLevel level, Vec3 from, Vec3 to) {
            int points = Math.max(1, (int) Math.ceil(from.distanceTo(to) * 3));
            for (int i = 0; i <= points; i++) {
                Vec3 at = from.lerp(to, (double) i / points);
                level.sendParticles(ParticleTypes.WITCH, at.x, at.y, at.z, 1, 0.03, 0.03, 0.03, 0);
            }
        }

        @Override
        protected void onHitEntity(ServerLevel level, LivingEntity owner, LivingEntity target) {
            Vec3 move = owner.position().subtract(target.position()).multiply(1, 0, 1).normalize().scale(0.75);
            target.push(move.x, 0.12, move.z);
        }
    }
}
