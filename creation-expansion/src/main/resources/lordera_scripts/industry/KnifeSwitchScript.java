package creation.industry;

import core.kit.BlockFx;
import core.kit.Msg;
import core.kit.SwitchPart;
import net.minecraft.sounds.SoundEvents;

/** 陶瓷刀闸开关交互脚本（合闸/分闸真实通断直流电路）。 */
public final class KnifeSwitchScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.SWITCH_ID.toString(); }

    private final SwitchPart selector = control(SwitchPart.toggle("powered",
        (level, player, pos, value) -> {
            ElectricRuntime.track(level, pos);
            BlockFx.sound(level, pos, SoundEvents.LEVER_CLICK, 0.65F, value == 1 ? 1.35F : 0.85F);
            Msg.bar(player, value == 1 ? "message.lordera_creation.elec.switch_on" : "message.lordera_creation.elec.switch_off");
        }));
}
