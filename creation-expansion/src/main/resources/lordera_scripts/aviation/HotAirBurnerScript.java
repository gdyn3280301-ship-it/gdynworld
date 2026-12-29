package creation.aviation;

import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;

/** 热气球燃烧器右键点火 / 熄火。 */
public final class HotAirBurnerScript extends BlockScript {
    @Override public String id() { return "lordera_creation:hot_air_burner"; }

    @Before("use")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        boolean next = !(state.hasProperty(BlockStateProperties.POWERED) && state.getValue(BlockStateProperties.POWERED));
        level.setBlock(pos, state.setValue(BlockStateProperties.POWERED, next), Block.UPDATE_ALL);
        level.playSound(null, pos, next ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6F, 1.0F);
        sp.displayClientMessage(Component.translatable(next
                ? "message.lordera_creation.burner.on"
                : "message.lordera_creation.burner.off"), true);
        return InteractionResult.SUCCESS;
    }
}
