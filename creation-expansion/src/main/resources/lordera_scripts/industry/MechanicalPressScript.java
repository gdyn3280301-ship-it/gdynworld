package creation.industry;

import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import creation.energy.Energy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 机械压板机交互脚本（挂载在真方块 {@code lordera_creation:mechanical_press} 上，零动态槽，热重载）。
 * <ul>
 *   <li>相邻接了水车/风车/蒸汽机/电机（{@link Energy.Type#MECHANICAL}）：右键 1 次直接消耗机械能成型；</li>
 *   <li>未接动力：连续右键 3 次手动冲压成型（方便生存早期起步）；</li>
 *   <li>普通右键：锭 → 金属板；潜行右键：锭 → 齿轮 / 金属线。</li>
 * </ul>
 */
public final class MechanicalPressScript extends BlockScript {
    private static final Map<Player, Integer> MANUAL_HITS = new WeakHashMap<>();

    @Override
    public String id() {
        return "lordera_creation:mechanical_press";
    }

    @Before("use")
    public InteractionResult onPress(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        ItemStack held = sp.getMainHandItem();
        if (held.isEmpty()) return InteractionResult.PASS;

        boolean alt = sp.isShiftKeyDown();
        ItemStack result = PressRecipes.match(held.getItem(), alt);
        if (result.isEmpty()) return InteractionResult.PASS;

        Energy.Source mech = IndustryRuntime.findAdjacentMechanical(sl, pos);
        boolean powered = mech != null && mech.supply(300.0, 0.5) >= 100.0;

        if (!powered) {
            int hits = MANUAL_HITS.getOrDefault(sp, 0) + 1;
            sl.playSound(null, pos, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.45F, 1.2F + hits * 0.1F);
            sl.sendParticles(ParticleTypes.CRIT, pos.getX() + 0.5, pos.getY() + 0.4, pos.getZ() + 0.5, 4, 0.2, 0.1, 0.2, 0.05);
            if (hits < 3) {
                MANUAL_HITS.put(sp, hits);
                sp.displayClientMessage(Component.translatable("message.lordera_creation.press.progress", hits), true);
                return InteractionResult.SUCCESS;
            }
            MANUAL_HITS.remove(sp);
        } else {
            sl.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.55F, 1.35F);
            sl.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.45, pos.getZ() + 0.5, 5, 0.25, 0.05, 0.25, 0.02);
        }

        if (!sp.isCreative()) held.shrink(1);
        if (!sp.getInventory().add(result.copy())) sp.drop(result.copy(), false);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.press.done",
                result.getHoverName(),
                Component.translatable(powered ? "message.lordera_creation.press.powered" : "message.lordera_creation.press.manual")), true);
        return InteractionResult.SUCCESS;
    }
}
