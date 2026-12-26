package creation.industry;

import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 耐火合金炉交互脚本（挂载在真方块 {@code lordera_creation:alloy_kiln} 上，零动态槽，热重载）。
 */
public final class AlloyKilnScript extends BlockScript {
    @Override
    public String id() {
        return IndustryRuntime.KILN_ID.toString();
    }

    @Before("use")
    public InteractionResult onUse(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        IndustryRuntime.KilnState ks = IndustryRuntime.kiln(sl, pos);
        ItemStack held = sp.getMainHandItem();

        // 潜行空手右键：取出炉内未熔炼原料
        if (held.isEmpty() && sp.isShiftKeyDown()) {
            for (ItemStack s : ks.inputs) {
                if (!sp.getInventory().add(s)) sp.drop(s, false);
            }
            ks.inputs.clear();
            sp.displayClientMessage(Component.translatable("message.lordera_creation.kiln.status",
                    Heat.get(sl, pos), 0), true);
            return InteractionResult.SUCCESS;
        }

        // 1. 添柴点火（煤炭/木炭/烈焰棒；若炉内已有铁锭且手持煤炭，则把煤炭当炼钢原料！）
        boolean steelCarbon = (held.is(Items.COAL) || held.is(Items.CHARCOAL))
                && ks.inputs.size() == 1 && ks.inputs.get(0).is(Items.IRON_INGOT);
        if (!steelCarbon && (held.is(Items.COAL) || held.is(Items.CHARCOAL) || held.is(Items.BLAZE_ROD))) {
            int addTicks = held.is(Items.BLAZE_ROD) ? 400 : 200;
            ks.burnTicks = Math.min(1200, ks.burnTicks + addTicks);
            ks.targetTemp = held.is(Items.BLAZE_ROD) ? 1100.0 : 880.0;
            if (!sp.isCreative()) held.shrink(1);
            double cur = Heat.get(sl, pos);
            Heat.set(sl, pos, Math.max(cur, 120.0));
            sl.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.5F, 1.1F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.kiln.fueled",
                    Heat.get(sl, pos)), true);
            return InteractionResult.SUCCESS;
        }

        // 2. 投入合金原料（最多 2 件）
        if (!held.isEmpty() && ks.inputs.size() < 2) {
            ItemStack one = held.copyWithCount(1);
            ks.inputs.add(one);
            if (!sp.isCreative()) held.shrink(1);
            sl.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.6F, 1.0F);
            double temp = Heat.get(sl, pos);
            if (ks.inputs.size() == 2) {
                AlloyRecipes.Recipe r = AlloyRecipes.find(ks.inputs.get(0).getItem(), ks.inputs.get(1).getItem());
                if (r != null && temp < r.minCelsius()) {
                    sp.displayClientMessage(Component.translatable("message.lordera_creation.kiln.too_cold",
                            temp, r.minCelsius()), true);
                    return InteractionResult.SUCCESS;
                }
            }
            sp.displayClientMessage(Component.translatable("message.lordera_creation.kiln.loaded",
                    one.getHoverName(), ks.inputs.size(), temp), true);
            return InteractionResult.SUCCESS;
        }

        // 3. 空手查看状态
        sp.displayClientMessage(Component.translatable("message.lordera_creation.kiln.status",
                Heat.get(sl, pos), ks.inputs.size()), true);
        return InteractionResult.SUCCESS;
    }
}
