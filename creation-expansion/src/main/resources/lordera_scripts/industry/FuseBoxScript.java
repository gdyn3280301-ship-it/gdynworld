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
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/** 玻璃熔断保险盒交互脚本（过流熔断后右键更换复原）。 */
public final class FuseBoxScript extends BlockScript {
    @Override public String id() { return ElectricRuntime.FUSE_ID.toString(); }

    @Before("place")
    public void onPlaced(BlockState state, Level level, BlockPos pos) {
        if (level instanceof ServerLevel sl) ElectricRuntime.track(sl, pos);
    }

    @Before("use")
    public InteractionResult resetFuse(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        ElectricRuntime.track(sl, pos);
        BooleanProperty bp = ElectricRuntime.findBool(state, "blown");
        if (bp != null && state.getValue(bp)) {
            sl.setBlock(pos, state.setValue(bp, false), Block.UPDATE_ALL);
            sl.playSound(null, pos, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.6F, 1.4F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.elec.fuse_reset"), true);
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }
}
