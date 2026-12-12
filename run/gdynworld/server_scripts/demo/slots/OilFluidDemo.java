package demo.slots;

import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ScriptFluid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;

/** /lordera give @s lordera:oil，放出的石油会拖慢生物，遇到火或岩浆时表面着火。 */
public class OilFluidDemo extends RuleScript {
    private static final String LAST_TOUCH = "lordera:oil_touch";

    static final ScriptFluid OIL = ScriptFluid.define("lordera:oil")
            .color(0xFF1A1614).viscosity(4000).tickRate(15).flowDistance(4).infinite(false)
            .flammable(true)
            .onInside((level, pos, state, entity) -> {
                if (!(entity instanceof LivingEntity living)) return;
                long now = level.getGameTime();
                if (Math.floorMod(now + living.getId(), 5) != 0) return;
                var data = living.getPersistentData();
                if (data.contains(LAST_TOUCH) && data.getLong(LAST_TOUCH) == now) return;
                data.putLong(LAST_TOUCH, now);
                living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 18, 1, true, false));
                var motion = living.getDeltaMovement();
                double vertical = living.onGround() ? motion.y : Math.max(-0.16, motion.y - 0.025);
                living.setDeltaMovement(motion.x * 0.8, vertical, motion.z * 0.8);
            })
            .onTick(20, (level, pos, state) -> igniteSurface(level, pos));

    private static void igniteSurface(ServerLevel level, BlockPos pos) {
        BlockPos above = pos.above();
        BlockState surface = level.getBlockState(above);
        if (!surface.isAir() && !surface.is(BlockTags.FIRE)) return;
        if (!surface.is(BlockTags.FIRE)) {
            boolean heated = false;
            for (Direction direction : Direction.values()) {
                BlockPos neighbor = pos.relative(direction);
                if (!level.hasChunkAt(neighbor)) continue;
                if (level.getBlockState(neighbor).is(BlockTags.FIRE) || level.getFluidState(neighbor).is(FluidTags.LAVA)) {
                    heated = true;
                    break;
                }
            }
            if (!heated) return;
            BlockState fire = BaseFireBlock.getState(level, above);
            if (!fire.canSurvive(level, above) || !level.setBlockAndUpdate(above, fire)) return;
        }
        level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 1.08,
                pos.getZ() + 0.5, 3, 0.25, 0.08, 0.25, 0.015);
    }
}
