package creation.industry;

import core.kit.BlockFx;
import core.kit.Msg;
import core.kit.SwitchPart;
import net.minecraft.sounds.SoundEvents;

/** 电力电感线圈交互脚本（0.5H / 1.0H / 2.0H / 5.0H 4 档切换，与电容组成 LC 震荡回路）。 */
public final class InductorCoilScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.INDUCTOR_ID.toString(); }

    private final SwitchPart selector = control(SwitchPart.cycle("mode", 4,
        (level, player, pos, value) -> {
            ElectricRuntime.track(level, pos);
            BlockFx.sound(level, pos, SoundEvents.UI_BUTTON_CLICK.value(), 0.55F, 0.85F + value * 0.15F);
            Msg.bar(player, "message.lordera_creation.elec.inductor", ElectricRuntime.INDUCTOR_HENRYS[value]);
        }));
}
