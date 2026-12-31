package creation.industry;

import core.kit.BlockFx;
import core.kit.Msg;
import core.kit.SwitchPart;
import net.minecraft.sounds.SoundEvents;

public final class ResistorBoxScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.RESISTOR_ID.toString(); }

    private final SwitchPart selector = control(SwitchPart.cycle("mode", 4,
        (level, player, pos, value) -> {
            ElectricRuntime.track(level, pos);
            BlockFx.sound(level, pos, SoundEvents.LEVER_CLICK, 0.5F, 0.9F + value * 0.15F);
            Msg.bar(player, "message.lordera_creation.elec.resistor", ElectricRuntime.RESISTOR_OHMS[value]);
        }));
}
