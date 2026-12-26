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
 * 蒸汽锅炉交互脚本（挂载在真方块 {@code lordera_creation:steam_boiler} 上，零动态槽，热重载）。
 */
public final class SteamBoilerScript extends BlockScript {
    @Override
    public String id() {
        return IndustryRuntime.BOILER_ID.toString();
    }

    @Before("use")
    public InteractionResult onUse(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        IndustryRuntime.BoilerState bs = IndustryRuntime.boiler(sl, pos);
        ItemStack held = sp.getMainHandItem();

        if (held.is(Items.WATER_BUCKET)) {
            bs.waterRatio = 1.0;
            if (!sp.isCreative()) {
                sp.setItemInHand(sp.getUsedItemHand(), new ItemStack(Items.BUCKET));
            }
            sl.playSound(null, pos, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 0.7F, 1.0F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.boiler.water",
                    bs.waterRatio * 100.0, Heat.get(sl, pos)), true);
            return InteractionResult.SUCCESS;
        }

        if (held.is(Items.COAL) || held.is(Items.CHARCOAL) || held.is(Items.BLAZE_ROD)) {
            bs.burnTicks = Math.min(1600, bs.burnTicks + (held.is(Items.BLAZE_ROD) ? 500 : 240));
            if (!sp.isCreative()) held.shrink(1);
            Heat.set(sl, pos, Math.max(Heat.get(sl, pos), 90.0));
            sl.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.5F, 1.0F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.boiler.fueled",
                    bs.waterRatio * 100.0, Heat.get(sl, pos)), true);
            return InteractionResult.SUCCESS;
        }

        sp.displayClientMessage(Component.translatable("message.lordera_creation.boiler.status",
                bs.waterRatio * 100.0, Heat.get(sl, pos), bs.steamKpa), true);
        return InteractionResult.SUCCESS;
    }
}
