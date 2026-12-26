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

/** 工业蓄电池箱交互脚本（0V / 12V / 24V / 48V 切换 + 自动接入电网与 EnergyBankPart）。 */
public final class BatteryBoxScript extends BlockScript {
    @Override public String id() { return ElectricRuntime.BATTERY_ID.toString(); }

    @Before("place")
    public void onPlaced(BlockState state, Level level, BlockPos pos) {
        if (level instanceof ServerLevel sl) {
            ElectricRuntime.track(sl, pos);
            ElectricRuntime.ensureBatteryEnergy(sl, pos);
        }
    }

    @Before("use")
    public InteractionResult cycleVoltage(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
        ElectricRuntime.track(sl, pos);
        ElectricRuntime.ensureBatteryEnergy(sl, pos);
        IntegerProperty mp = ElectricRuntime.findInt(state, "mode");
        if (mp == null) return InteractionResult.PASS;
        int next = (state.getValue(mp) + 1) % 4;
        sl.setBlock(pos, state.setValue(mp, next), Block.UPDATE_ALL);
        sl.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.55F, 1.1F + next * 0.15F);
        sp.displayClientMessage(Component.translatable("message.lordera_creation.elec.battery",
                ElectricRuntime.BATTERY_VOLTS[next]), true);
        return InteractionResult.SUCCESS;
    }
}
