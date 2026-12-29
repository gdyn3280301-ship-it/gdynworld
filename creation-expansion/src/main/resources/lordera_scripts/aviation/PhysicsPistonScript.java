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

/** 物理伸缩活塞右键切换伸出（2.5 格）与缩回。 */
public final class PhysicsPistonScript extends BlockScript {
    @Override
    public String id() {
        return "lordera_creation:physics_piston";
    }

    @Before("use")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        boolean nextExt = !(state.hasProperty(BlockStateProperties.EXTENDED) && state.getValue(BlockStateProperties.EXTENDED));
        level.setBlock(pos, state.setValue(BlockStateProperties.EXTENDED, nextExt), Block.UPDATE_ALL);
        level.playSound(null, pos, nextExt ? SoundEvents.PISTON_EXTEND : SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.6F, 1.0F);
        sp.displayClientMessage(Component.translatable(nextExt
                ? "message.lordera_creation.piston.extended"
                : "message.lordera_creation.piston.retracted"), true);
        return InteractionResult.SUCCESS;
    }
}
