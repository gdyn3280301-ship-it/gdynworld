package creation.industry;

import core.electric.ElectricGrid;
import core.kit.BlockFx;
import core.kit.BlockUsePart;
import core.kit.Held;
import core.kit.Inv;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** 电力电磁炉交互脚本：通电后直接用原版熔炉/烟熏炉配方无明火高速烹煮与烧炼。 */
public final class InductionCookerScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.COOKER_ID.toString(); }

    private final BlockUsePart hook = new BlockUsePart(this::operate);

    private InteractionResult operate(BlockState state, ServerLevel sl, BlockPos pos, ServerPlayer sp, BlockHitResult hit) {
        ElectricRuntime.track(sl, pos);
        ItemStack held = sp.getMainHandItem();
        if (held.isEmpty()) return InteractionResult.PASS;

        var rd = ElectricGrid.readingOrNull(sl, pos);
        double absV = rd != null ? Math.abs(rd.voltage) : 0.0;
        if (absV < 12.0) {
            sp.displayClientMessage(Component.translatable("message.lordera_creation.elec.cooker_need_power", absV), true);
            return InteractionResult.SUCCESS;
        }

        var input = new SingleRecipeInput(held);
        var opt = sl.getRecipeManager().getRecipeFor(RecipeType.SMOKING, input, sl)
                .map(h -> h.value().assemble(input, sl.registryAccess()))
                .or(() -> sl.getRecipeManager().getRecipeFor(RecipeType.SMELTING, input, sl)
                        .map(h -> h.value().assemble(input, sl.registryAccess())));
        if (opt.isEmpty() || opt.get().isEmpty()) return InteractionResult.PASS;

        int batch = absV >= 48.0 ? Math.min(4, held.getCount()) : (absV >= 24.0 ? Math.min(2, held.getCount()) : 1);
        if (!Held.consume(sp, batch)) return InteractionResult.PASS;
        ItemStack out = opt.get().copy();
        out.setCount(out.getCount() * batch);
        Inv.give(sp, out);
        BlockFx.sound(sl, pos, SoundEvents.FIRE_EXTINGUISH, 0.45F, 1.65F);
        BlockFx.particle(sl, pos, ParticleTypes.CLOUD, 0.95, 6, 0.22, 0.08, 0.22, 0.02);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.elec.cooker_done", out.getHoverName()), true);
        return InteractionResult.SUCCESS;
    }
}
