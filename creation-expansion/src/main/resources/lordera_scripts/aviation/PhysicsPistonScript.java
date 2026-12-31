package creation.aviation;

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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;

/** 物理伸缩活塞：未组装时右键自动 BFS 切割前方方块并直接伸出 2.5 格；已组装时切换伸出/缩回；潜行右键还原。 */
public final class PhysicsPistonScript extends BlockScript {
    @Override public String id() { return "lordera_creation:physics_piston"; }

    @Before("use")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.SUCCESS;
        }
        if (sp.isShiftKeyDown() && ChassisRuntime.hasMounted(sl, pos)) {
            int restored = ChassisRuntime.disassembleAt(sl, pos);
            sl.setBlock(pos, state.setValue(BlockStateProperties.EXTENDED, false), Block.UPDATE_ALL);
            sl.playSound(null, pos, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.6F, 0.9F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.assembly.disassembled", restored), true);
            return InteractionResult.SUCCESS;
        }
        if (!ChassisRuntime.hasMounted(sl, pos)) {
            int count = ChassisRuntime.assembleAt(sl, pos, state, "piston");
            if (count == 0) {
                sp.displayClientMessage(Component.translatable("message.lordera_creation.assembly.empty"), true);
                return InteractionResult.SUCCESS;
            }
            sl.setBlock(pos, state.setValue(BlockStateProperties.EXTENDED, true), Block.UPDATE_ALL);
            sl.playSound(null, pos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.7F, 1.0F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.assembly.assembled", count), true);
            return InteractionResult.SUCCESS;
        }
        boolean nextExt = !(state.hasProperty(BlockStateProperties.EXTENDED) && state.getValue(BlockStateProperties.EXTENDED));
        sl.setBlock(pos, state.setValue(BlockStateProperties.EXTENDED, nextExt), Block.UPDATE_ALL);
        sl.playSound(null, pos, nextExt ? SoundEvents.PISTON_EXTEND : SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.6F, 1.0F);
        sp.displayClientMessage(Component.translatable(nextExt
                ? "message.lordera_creation.piston.extended"
                : "message.lordera_creation.piston.retracted"), true);
        return InteractionResult.SUCCESS;
    }
}
