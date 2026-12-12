package effects;

import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;

import com.gaodynasty.gdynworld.api.script.CustomField;
import com.gaodynasty.gdynworld.api.script.Diplomacy;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Relation;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

public class SlowingField extends NpcScript {
    @Around("tree:lordera:combat/utility")
    public Node addSlow(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original : selector.withTask(2.05, (actor, enemy) -> {
            var effect = skill(PlaceField.class);
            if (effect == null || !effect.isReady()) {
                return null;
            }
if (!(enemy instanceof GdynNpc) || npc.distanceToSqr(enemy) > CAST_RANGE * CAST_RANGE || !npc.hasLineOfSight(enemy)) {
                return null;
            }
            return Effects.task(actor, "SlowingField.PlaceField", new SkillTarget(TargetType.POINT, enemy.position(), null, null, null), true);
        });
    }

    private static final double CAST_RANGE = 12;
    private static final float RADIUS = 3.5F;
    private static final int DURATION = 100;
    private static final int SLOW_TICKS = 12;

    @Effect(cooldown = 160, body = {}, color = 0xFF92DBFF)
    public static final class PlaceField extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().then(Select.point("at").within(CAST_RANGE));
        }

        @Override
        public com.gaodynasty.gdynworld.internal.npc.task.NpcTask task(SkillTarget target) {
            fire(target.actor(GdynNpc.class), target);
            return null;
        }

        private void fire(GdynNpc npc, SkillTarget target) {
            if (npc.level() instanceof ServerLevel level
                    && npc.distanceToSqr(target.currentPos()) <= CAST_RANGE * CAST_RANGE) {
                new FrostField(npc.ownerKey()).spawn(level, npc, target.currentPos(), RADIUS, DURATION,
                        ParticleTypes.SNOWFLAKE);
            }
        }
    }

    private static final class FrostField extends CustomField {
        private final String side;

        private FrostField(String side) {
            this.side = side;
        }

        @Override
        protected boolean accepts(LivingEntity entity) {
            return entity instanceof GdynNpc npc && npc.level() instanceof ServerLevel level
                    && Diplomacy.relation(level.getServer(), side, npc.ownerKey()) == Relation.HOSTILE;
        }

        @Override
        protected void onEnter(ServerLevel level, LivingEntity entity) {
            onStay(level, entity);
        }

        @Override
        protected void onStay(ServerLevel level, LivingEntity entity) {
            entity.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SLOW_TICKS, 1));
        }
    }
}
