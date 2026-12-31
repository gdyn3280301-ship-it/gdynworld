package creation.industry;

import core.kit.BlockFx;
import core.kit.Msg;
import core.kit.SwitchPart;
import net.minecraft.sounds.SoundEvents;

/** 创造模式无限直流电源（12V / 48V / 220V / 1000V 一键切换，超低内阻 0.01Ω）。 */
public final class CreativePowerSourceScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.CREATIVE_POWER_ID.toString(); }

    private final SwitchPart selector = control(SwitchPart.cycle("mode", 4,
        (level, player, pos, value) -> {
            ElectricRuntime.track(level, pos);
            BlockFx.sound(level, pos, SoundEvents.AMETHYST_BLOCK_CHIME, 0.65F, 1.0F + value * 0.18F);
            Msg.bar(player, "message.lordera_creation.elec.creative_power", ElectricRuntime.CREATIVE_VOLTS[value]);
        }));
}
