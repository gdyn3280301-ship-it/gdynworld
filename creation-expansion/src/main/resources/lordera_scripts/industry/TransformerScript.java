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
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

/** 绕线变压器交互脚本（切换 1:4 / 1:10 / 4:1 / 10:1 变比）。 */
public final class TransformerScript extends BlockScript {
    @Override public String id() { return ElectricRuntime.TRANSFORMER_ID.toString(); }

    @Before("place")
    public void onPlaced(BlockState state, Level level, BlockPos pos) {
        if (level instanceof ServerLevel sl) ElectricRuntime.track(sl, pos);
    }

    @Before("use")
    public InteractionResult cycleRatio(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        ElectricRuntime.track(sl, pos);
        IntegerProperty mp = ElectricRuntime.findInt(state, "mode");
        if (mp == null) return InteractionResult.PASS;
        int next = (state.getValue(mp) + 1) % 4;
        sl.setBlock(pos, state.setValue(mp, next), Block.UPDATE_ALL);
        sl.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.55F, 1.0F + next * 0.12F);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.elec.transformer",
                ElectricRuntime.TRANS_LABELS[next]), true);
        return InteractionResult.SUCCESS;
    }
}
