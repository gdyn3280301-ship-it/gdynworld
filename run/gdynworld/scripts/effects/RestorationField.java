package effects;

import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;

import com.gaodynasty.gdynworld.api.script.CustomField;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class RestorationField extends NpcScript {
    @Around("tree:lordera:combat/utility")
    public Node addHeal(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        return selector == null ? original : selector.withTask(4.75, (actor, enemy) -> {
            var effect = skill(PlaceField.class);
            if (effect == null || !effect.isReady()) {
                return null;
            }
if (npc.getMaxHealth() - npc.getHealth() < 3) {
                return null;
            }
            return Effects.task(actor, "RestorationField.PlaceField", new SkillTarget(TargetType.POINT, npc.position(), null, null, null), true);
        });
    }

    private static final double CAST_RANGE = 12;
    private static final float RADIUS = 4;
    private static final int DURATION = 120;

    @Effect(cooldown = 200, body = {}, color = 0xFF70ECA0)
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
                new HealingField(npc.ownerKey()).spawn(level, npc, target.currentPos(), RADIUS, DURATION,
                        ParticleTypes.HAPPY_VILLAGER);
            }
        }
    }

    private static final class HealingField extends CustomField {
        private final String side;
        private final Set<UUID> healed = new HashSet<>();

        private HealingField(String side) {
            this.side = side;
        }

        @Override
        protected boolean accepts(LivingEntity entity) {
            return entity instanceof GdynNpc npc && side.equals(npc.ownerKey());
        }

        @Override
        protected void onEnter(ServerLevel level, LivingEntity entity) {
            if (entity.getHealth() < entity.getMaxHealth() && healed.add(entity.getUUID())) {
                entity.heal(3.0F);
            }
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, entity.getX(), entity.getEyeY(), entity.getZ(),
                    8, 0.22, 0.24, 0.22, 0.03);
        }

        @Override
        protected void onLeave(ServerLevel level, LivingEntity entity) {
            level.sendParticles(ParticleTypes.END_ROD, entity.getX(), entity.getEyeY(), entity.getZ(),
                    3, 0.16, 0.18, 0.16, 0.02);
        }
    }

}
