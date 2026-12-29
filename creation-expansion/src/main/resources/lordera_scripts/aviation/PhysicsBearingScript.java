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

/** 物理传动轴承右键切换模式（自由 / 顺转驱动 / 反转驱动 / 锁止）。 */
public final class PhysicsBearingScript extends BlockScript {
    @Override
    public String id() {
        return "lordera_creation:physics_bearing";
    }

    @Before("use")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        BlockState next = ChassisRuntime.cycleIntProp(state, "mode", 4);
        int mode = ChassisRuntime.intProp(next, "mode", 0);
        level.setBlock(pos, next, Block.UPDATE_ALL);
        level.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.5F, 1.0F + mode * 0.15F);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.bearing.mode",
                Component.translatable("message.lordera_creation.bearing.mode." + mode)), true);
        return InteractionResult.SUCCESS;
    }
}
