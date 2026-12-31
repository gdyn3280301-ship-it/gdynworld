package creation.industry;

import com.gaodynasty.gdynworld.api.script.Before;
import core.kit.BlockFx;
import core.kit.States;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** 电力滑动变阻器（8 档平滑变阻：右键升档，潜行右键降档）。 */
public final class ElectricPotentiometerScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.POT_ID.toString(); }

    @Before("use")
    public InteractionResult onUse(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        ElectricRuntime.track(sl, pos);
        int cur = (States.boolProp(state, "lit", false) ? 4 : 0) + Math.clamp(States.intProp(state, "mode", 1), 0, 3);
        int next = sp.isShiftKeyDown() ? (cur + 7) % 8 : (cur + 1) % 8;
        var mp = States.findInt(state, "mode");
        var lp = States.findBool(state, "lit");
        BlockState updated = state;
        if (mp != null) updated = updated.setValue(mp, next % 4);
        if (lp != null) updated = updated.setValue(lp, next >= 4);
        sl.setBlock(pos, updated, Block.UPDATE_ALL);
        BlockFx.sound(sl, pos, SoundEvents.UI_BUTTON_CLICK.value(), 0.55F, 0.85F + next * 0.12F);
        sp.displayClientMessage(Component.literal(String.format("⚡ [电力滑动变阻器] 当前阻值：§b%.0f Ω §7(%d/8 档)",
                ElectricRuntime.POT_OHMS[next], next + 1)), true);
        return InteractionResult.SUCCESS;
    }
}
