package creation.aviation;

import core.kit.States;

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
import net.minecraft.world.phys.BlockHitResult;

/**
 * 物理传动轴承交互：
 * <ul>
 *   <li>未组装时右键：一键 BFS 切割前方相连方块为子刚体并当场转动；</li>
 *   <li>已组装时右键：切换 4 档（自由 / 顺转 / 反转 / 锁止）；</li>
 *   <li>潜行 + 右键：一键拆解还原为静态方块。</li>
 * </ul>
 */
public final class PhysicsBearingScript extends BlockScript {
    @Override public String id() { return "lordera_creation:physics_bearing"; }

    @Before("use")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide() || !(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.SUCCESS;
        }
        if (sp.isShiftKeyDown() && ChassisRuntime.hasMounted(sl, pos)) {
            int restored = ChassisRuntime.disassembleAt(sl, pos);
            sl.playSound(null, pos, SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.6F, 0.9F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.assembly.disassembled", restored), true);
            return InteractionResult.SUCCESS;
        }
        if (!ChassisRuntime.hasMounted(sl, pos)) {
            int count = ChassisRuntime.assembleAt(sl, pos, state, "bearing");
            if (count > 0) {
                sl.playSound(null, pos, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 0.7F, 1.2F);
                sp.displayClientMessage(Component.translatable("message.lordera_creation.assembly.assembled", count), true);
                return InteractionResult.SUCCESS;
            }
            sp.displayClientMessage(Component.translatable("message.lordera_creation.assembly.empty"), true);
            return InteractionResult.SUCCESS;
        }
        if (ChassisRuntime.clearStall(sl, pos)) {
            sl.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.7F, 1.2F);
            sp.displayClientMessage(Component.literal("§a[轴承复位] §f已解除卡死保护并恢复传动"), true);
            return InteractionResult.SUCCESS;
        }
        BlockState next = States.cycleIntProp(state, "mode", 4);
        int mode = States.intProp(next, "mode", 0);
        sl.setBlock(pos, next, Block.UPDATE_ALL);
        sl.playSound(null, pos, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.5F, 1.0F + mode * 0.15F);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.bearing.mode",
                Component.translatable("message.lordera_creation.bearing.mode." + mode)), true);
        return InteractionResult.SUCCESS;
    }
}
