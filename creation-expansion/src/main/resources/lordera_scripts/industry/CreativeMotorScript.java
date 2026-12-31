package creation.industry;

import core.kit.BlockFx;
import core.kit.Msg;
import core.kit.SwitchPart;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** 创造模式无限动力马达（30 / 120 / 240 / 480 RPM 一键切换，5000 N·m 恒定扭矩）。 */
public final class CreativeMotorScript extends BlockScript {
    @Override public String id() { return KineticNetwork.CREATIVE_MOTOR_ID.toString(); }

    @Before("place")
    public void onPlaced(BlockState state, Level level, BlockPos pos) {
        if (level instanceof ServerLevel sl) KineticNetwork.trackSource(sl, pos);
    }

    private final SwitchPart selector = SwitchPart.cycle("mode", 4, (level, player, pos, value) -> {
        KineticNetwork.trackSource(level, pos);
        BlockFx.sound(level, pos, SoundEvents.AMETHYST_BLOCK_CHIME, 0.65F, 1.0F + value * 0.18F);
        Msg.bar(player, "message.lordera_creation.kinetic.creative_motor", KineticNetwork.CREATIVE_RPM[value]);
    });
}
