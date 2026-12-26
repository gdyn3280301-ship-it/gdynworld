package creation.industry;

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

/** 陶瓷刀闸开关交互脚本（合闸/分闸真实通断直流电路）。 */
public final class KnifeSwitchScript extends BlockScript {
    @Override public String id() { return ElectricRuntime.SWITCH_ID.toString(); }

    @Before("place")
    public void onPlaced(BlockState state, Level level, BlockPos pos) {
        if (level instanceof ServerLevel sl) ElectricRuntime.track(sl, pos);
    }

    @Before("use")
    public InteractionResult toggle(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        ElectricRuntime.track(sl, pos);
        boolean next = !state.getValue(BlockStateProperties.POWERED);
        sl.setBlock(pos, state.setValue(BlockStateProperties.POWERED, next), Block.UPDATE_ALL);
        sl.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.65F, next ? 1.35F : 0.85F);
        sp.displayClientMessage(Component.translatable(next
                ? "message.lordera_creation.elec.switch_on"
                : "message.lordera_creation.elec.switch_off"), true);
        return InteractionResult.SUCCESS;
    }
}
