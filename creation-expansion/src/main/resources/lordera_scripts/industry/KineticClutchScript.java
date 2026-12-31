package creation.industry;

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

/** 机械离合器右键接合 / 断开传动。 */
public final class KineticClutchScript extends BlockScript {
    @Override public String id() { return "lordera_creation:kinetic_clutch"; }

    @Before("use")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        boolean next = !(state.hasProperty(BlockStateProperties.POWERED) && state.getValue(BlockStateProperties.POWERED));
        level.setBlock(pos, state.setValue(BlockStateProperties.POWERED, next), Block.UPDATE_ALL);
        level.playSound(null, pos, next ? SoundEvents.PISTON_EXTEND : SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.5F, 1.3F);
        sp.displayClientMessage(Component.translatable(next
                ? "message.lordera_creation.clutch.on"
                : "message.lordera_creation.clutch.off"), true);
        return InteractionResult.SUCCESS;
    }
}
