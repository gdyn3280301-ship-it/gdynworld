package creation.aviation;

import core.kit.States;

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

/** 悬挂车轮座右键切换驱动/转向/起落架模式。 */
public final class WheelMountScript extends BlockScript {
    @Override
    public String id() {
        return "lordera_creation:wheel_mount";
    }

    @Before("use")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        BlockState next = States.cycleIntProp(state, "mode", 4);
        int mode = States.intProp(next, "mode", 0);
        level.setBlock(pos, next, Block.UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.35F, 1.2F + mode * 0.12F);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.wheel.mode",
                Component.translatable("message.lordera_creation.wheel.mode." + mode)), true);
        return InteractionResult.SUCCESS;
    }
}
