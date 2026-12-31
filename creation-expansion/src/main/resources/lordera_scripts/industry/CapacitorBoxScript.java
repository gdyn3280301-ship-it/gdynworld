package creation.industry;

import core.kit.BlockFx;
import core.kit.Msg;
import core.kit.SwitchPart;
import net.minecraft.sounds.SoundEvents;

/** 电力电容箱交互脚本（0.5F / 1.0F / 2.0F / 5.0F 4 档切换，支持储能与 LC 谐振）。 */
public final class CapacitorBoxScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.CAPACITOR_ID.toString(); }

    private final SwitchPart selector = control(SwitchPart.cycle("mode", 4,
        (level, player, pos, value) -> {
            ElectricRuntime.track(level, pos);
            BlockFx.sound(level, pos, SoundEvents.UI_BUTTON_CLICK.value(), 0.55F, 1.0F + value * 0.15F);
            Msg.bar(player, "message.lordera_creation.elec.capacitor", ElectricRuntime.CAPACITOR_FARADS[value]);
        }));
}
