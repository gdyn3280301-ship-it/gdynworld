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

/** 电力空气开关：放置默认闭合（绿灯）；过流自动跳闸（红灯），右键复位，潜行右键切额定电流（6/12/25/50A）。 */
public final class CircuitBreakerScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.BREAKER_ID.toString(); }

    @Before("place")
    public void onPlaceClosed(BlockState state, Level level, BlockPos pos) {
        if (level instanceof ServerLevel sl) {
            ElectricRuntime.track(sl, pos);
            States.setLit(sl, pos, state, true);
        }
    }

    @Before("use")
    public InteractionResult onUse(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        ElectricRuntime.track(sl, pos);
        if (sp.isShiftKeyDown()) {
            int next = (States.intProp(state, "mode", 1) + 1) % 4;
            var mp = States.findInt(state, "mode");
            if (mp != null) sl.setBlock(pos, state.setValue(mp, next), Block.UPDATE_ALL);
            BlockFx.sound(sl, pos, SoundEvents.UI_BUTTON_CLICK.value(), 0.6F, 1.0F + next * 0.15F);
            sp.displayClientMessage(Component.literal(String.format("⚡ [电力空气开关] 额定跳闸电流已设为 §e%.0f A",
                    ElectricRuntime.BREAKER_AMPS[next])), true);
            return InteractionResult.SUCCESS;
        }
        boolean nextClosed = !States.boolProp(state, "lit", false);
        States.setLit(sl, pos, state, nextClosed);
        BlockFx.sound(sl, pos, SoundEvents.IRON_TRAPDOOR_OPEN, 0.65F, nextClosed ? 1.35F : 0.85F);
        sp.displayClientMessage(Component.literal(nextClosed
                ? "§a[电力空气开关] §f已合闸复位通电"
                : "§7[电力空气开关] §f已手动分闸断电"), true);
        return InteractionResult.SUCCESS;
    }
}
