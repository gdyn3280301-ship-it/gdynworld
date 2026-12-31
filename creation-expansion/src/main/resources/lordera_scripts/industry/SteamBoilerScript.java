package creation.industry;

import core.kit.Held;
import core.kit.Inv;
import net.minecraft.world.InteractionHand;
import core.kit.BlockFx;
import com.gaodynasty.gdynworld.api.physics.Heat;
import core.kit.BlockUsePart;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 蒸汽锅炉交互脚本（挂载在真方块 {@code lordera_creation:steam_boiler} 上，零动态槽，热重载）。
 */
public final class SteamBoilerScript extends BlockScript {
    @Override
    public String id() {
        return IndustryRuntime.BOILER_ID.toString();
    }

    private final BlockUsePart interactionHook = new BlockUsePart(this::operate);

    private InteractionResult operate(BlockState state, ServerLevel sl, BlockPos pos, ServerPlayer sp, BlockHitResult hit) {
        IndustryRuntime.BoilerState bs = IndustryRuntime.boiler(sl, pos);
        ItemStack held = sp.getMainHandItem();

        if (held.is(Items.WATER_BUCKET)) {
            if (!Inv.exchangeHand(sp, InteractionHand.MAIN_HAND, new ItemStack(Items.BUCKET)))
                return InteractionResult.PASS;
            bs.waterRatio = 1.0;
            BlockFx.sound(sl, pos, SoundEvents.BUCKET_EMPTY, 0.7F, 1.0F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.boiler.water",
                    bs.waterRatio * 100.0, Heat.get(sl, pos)), true);
            return InteractionResult.SUCCESS;
        }

        if (held.is(Items.COAL) || held.is(Items.CHARCOAL) || held.is(Items.BLAZE_ROD)) {
            int burn = held.is(Items.BLAZE_ROD) ? 500 : 240;
            if (!Held.consume(sp, 1)) return InteractionResult.PASS;
            bs.burnTicks = Math.min(1600, bs.burnTicks + burn);
            Heat.set(sl, pos, Math.max(Heat.get(sl, pos), 90.0));
            BlockFx.sound(sl, pos, SoundEvents.FIRECHARGE_USE, 0.5F, 1.0F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.boiler.fueled",
                    bs.waterRatio * 100.0, Heat.get(sl, pos)), true);
            return InteractionResult.SUCCESS;
        }

        sp.displayClientMessage(Component.translatable("message.lordera_creation.boiler.status",
                bs.waterRatio * 100.0, Heat.get(sl, pos), bs.steamKpa), true);
        return InteractionResult.SUCCESS;
    }
}
