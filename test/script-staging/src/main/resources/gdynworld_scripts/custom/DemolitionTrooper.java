package custom;

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Fx;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.api.script.Tasks;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Moves;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;

/** 自爆兵点燃引线后冲向玩家选中的敌人，追到身边才引爆。 */
public class DemolitionTrooper extends NpcScript {
    static final String VARIANT = "gdynworld:demolition_variant";
    private static final ResourceLocation SPRINT = ResourceLocation.fromNamespaceAndPath("gdynworld", "demolition_sprint");
    private static final int CHASE_LIMIT = 120;
    private static final double BLAST_DISTANCE = 2.25;
    private static final int COLOR = 0xFFFF7733;

    public enum Variant {
        RUNNER(1, 0.65, 4.0F), HEAVY(2, 0.25, 5.5F);

        final int tnt;
        final double boost;
        final float power;

        Variant(int tnt, double boost, float power) {
            this.tnt = tnt;
            this.boost = boost;
            this.power = power;
        }
    }

    private Charge activeCharge;

    @Effect(target = TargetType.UNIT, color = COLOR, when = "canArm", targetCheck = "checkEnemy")
    public NpcTask charge(GdynNpc npc, SkillTarget target) {
        return Tasks.of(new Charge(target.entity()));
    }

    Usable canArm(GdynNpc npc) {
        return Usable.when(activeCharge == null, "effect.DemolitionTrooper.charge.armed");
    }

    Usable checkEnemy(GdynNpc npc, SkillTarget target) {
        return Usable.when(Fight.isEnemy(npc, target.entity()), "effect.DemolitionTrooper.charge.enemy_only");
    }

    @Override
    public void onDetach(GdynNpc npc) {
        if (activeCharge != null) activeCharge.stop(npc);
    }

    private final class Charge implements Node {
        private final LivingEntity enemy;
        private final Node approach;
        private int ticks;

        private Charge(LivingEntity enemy) {
            this.enemy = enemy;
            this.approach = Moves.approach(npc -> enemy);
        }

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || !Fight.isEnemy(npc, enemy)) return;
            activeCharge = this;
            ticks = 0;
            approach.start(npc);
            var speed = npc.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) {
                speed.addOrUpdateTransientModifier(new AttributeModifier(
                        SPRINT, variant(npc).boost, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
            Fx.on(npc, Fx.create().ring().size(0.6F, 1.6F).alpha(0.95F, 0.0F).time(0, 550), COLOR);
            level.playSound(null, npc.blockPosition(), SoundEvents.TNT_PRIMED, SoundSource.HOSTILE, 1.2F, 1.0F);
            for (var player : level.players()) {
                level.sendParticles(player, ParticleTypes.FLAME, true, npc.getX(), npc.getY() + 0.9, npc.getZ(),
                        26, 0.3, 0.4, 0.3, 0.065);
                level.sendParticles(player, ParticleTypes.LAVA, true, npc.getX(), npc.getY() + 1.1, npc.getZ(),
                        8, 0.22, 0.2, 0.22, 0.04);
            }
        }

        @Override
        public Status tick(GdynNpc npc) {
            if (activeCharge != this || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)
                    || !Fight.isEnemy(npc, enemy) || enemy.level() != level || ++ticks > CHASE_LIMIT) {
                return Status.FAILURE;
            }
            if (npc.distanceToSqr(enemy) <= BLAST_DISTANCE * BLAST_DISTANCE && npc.hasLineOfSight(enemy)) {
                stop(npc);
                level.explode(npc, npc.getX(), npc.getY(), npc.getZ(), variant(npc).power, Level.ExplosionInteraction.MOB);
                npc.kill();
                return Status.SUCCESS;
            }
            if (ticks % 4 == 0) {
                level.sendParticles(ParticleTypes.FLAME, npc.getX(), npc.getY() + 0.8, npc.getZ(), 7, 0.22, 0.24, 0.22, 0.025);
                level.sendParticles(ParticleTypes.LARGE_SMOKE, npc.getX(), npc.getY() + 1.1, npc.getZ(),
                        4, 0.18, 0.24, 0.18, 0.018);
            }
            return approach.tick(npc);
        }

        @Override
        public void stop(GdynNpc npc) {
            if (activeCharge != this) return;
            activeCharge = null;
            approach.stop(npc);
            var speed = npc.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) speed.removeModifier(SPRINT);
        }

        @Override
        public String phase() {
            return "phase.gdynworld.demolition_charge";
        }
    }

    private static Variant variant(GdynNpc npc) {
        return Variant.HEAVY.name().equals(npc.getPersistentData().getString(VARIANT)) ? Variant.HEAVY : Variant.RUNNER;
    }
}
