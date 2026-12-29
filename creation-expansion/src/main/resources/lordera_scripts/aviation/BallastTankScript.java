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
import net.minecraft.world.phys.BlockHitResult;

/** 压载水舱右键切换中性 / 注水下潜 / 排水上浮 / 紧急吹除。 */
public final class BallastTankScript extends BlockScript {
    @Override public String id() { return "lordera_creation:ballast_tank"; }

    @Before("use")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        BlockState next = ChassisRuntime.cycleIntProp(state, "mode", 4);
        int mode = ChassisRuntime.intProp(next, "mode", 0);
        level.setBlock(pos, next, Block.UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.BLOCKS, 0.55F, 0.9F + mode * 0.15F);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.ballast.mode",
                Component.translatable("message.lordera_creation.ballast.mode." + mode)), true);
        return InteractionResult.SUCCESS;
    }
}
