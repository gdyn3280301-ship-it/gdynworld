package creation.industry;

import core.kit.Held;
import core.kit.Inv;
import core.kit.BlockFx;
import core.kit.ProgressPart;
import core.kit.CooldownPart;
import core.kit.BlockUsePart;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import creation.energy.Energy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;


/**
 * 机械压板机交互脚本（挂载在真方块 {@code lordera_creation:mechanical_press} 上，零动态槽，热重载）。
 * <ul>
 *   <li>相邻接了水车/风车/蒸汽机/电机（{@link Energy.Type#MECHANICAL}）：右键 1 次直接消耗机械能成型；</li>
 *   <li>未接动力：连续右键 3 次手动冲压成型（方便生存早期起步）；</li>
 *   <li>普通右键：锭 → 金属板；潜行右键：锭 → 齿轮 / 金属线。</li>
 * </ul>
 */
public final class MechanicalPressScript extends BlockScript {
    private record Recipe(net.minecraft.world.item.Item input, boolean alternate) {}
    private final ProgressPart<Recipe> strokes = new ProgressPart<>(3);
    private final CooldownPart interaction = new CooldownPart(1);

    @Override
    public String id() {
        return "lordera_creation:mechanical_press";
    }

    private final BlockUsePart interactionHook = new BlockUsePart(this::operate);

    private InteractionResult operate(BlockState state, ServerLevel sl, BlockPos pos, ServerPlayer sp, BlockHitResult hit) {
        ItemStack held = sp.getMainHandItem();
        if (held.isEmpty()) return InteractionResult.PASS;

        boolean alt = sp.isShiftKeyDown();
        ItemStack result = PressRecipes.match(held.getItem(), alt);
        if (result.isEmpty()) return InteractionResult.PASS;

        if (!interaction.tryStart(sp)) return InteractionResult.PASS;
        Energy.Source mech = IndustryRuntime.findAdjacentMechanical(sl, pos);
        boolean powered = mech != null && mech.supply(300.0, 0.5) >= 100.0;

        if (!powered) {
            int hits = strokes.advance(sp, sl, pos, new Recipe(held.getItem(), alt));
            BlockFx.sound(sl, pos, SoundEvents.ANVIL_USE, 0.45F, 1.2F + hits * 0.1F);
            BlockFx.particle(sl, pos, ParticleTypes.CRIT, 0.4, 4, 0.2, 0.1, 0.2, 0.05);
            if (hits < strokes.required()) {
                sp.displayClientMessage(Component.translatable("message.lordera_creation.press.progress", hits), true);
                return InteractionResult.SUCCESS;
            }
        } else {
            strokes.reset(sp);
            BlockFx.sound(sl, pos, SoundEvents.ANVIL_LAND, 0.55F, 1.35F);
            BlockFx.particle(sl, pos, ParticleTypes.CLOUD, 0.45, 5, 0.25, 0.05, 0.25, 0.02);
        }

        if (!Held.consume(sp, 1)) return InteractionResult.PASS;
        Inv.give(sp, result);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.press.done",
                result.getHoverName(),
                Component.translatable(powered ? "message.lordera_creation.press.powered" : "message.lordera_creation.press.manual")), true);
        return InteractionResult.SUCCESS;
    }
}
