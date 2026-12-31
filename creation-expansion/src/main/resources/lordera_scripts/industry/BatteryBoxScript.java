package creation.industry;

import core.kit.BlockFx;
import core.kit.Msg;
import core.kit.SwitchPart;
import net.minecraft.sounds.SoundEvents;

/** 工业蓄电池箱交互脚本（0V / 12V / 24V / 48V 切换 + 自动接入电网与 EnergyBankPart）。 */
public final class BatteryBoxScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.BATTERY_ID.toString(); }

    private final SwitchPart selector = control(SwitchPart.cycle("mode", 4,
        (level, player, pos, value) -> {
            ElectricRuntime.track(level, pos);
            ElectricRuntime.ensureBatteryEnergy(level, pos);
            BlockFx.sound(level, pos, SoundEvents.LEVER_CLICK, 0.55F, 1.1F + value * 0.15F);
            Msg.bar(player, "message.lordera_creation.elec.battery", ElectricRuntime.BATTERY_VOLTS[value]);
        }));
}
