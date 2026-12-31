package creation.industry;

import core.kit.BlockFx;
import core.kit.Msg;
import core.kit.SwitchPart;
import net.minecraft.sounds.SoundEvents;

/** 绕线变压器交互脚本（切换 1:4 / 1:10 / 4:1 / 10:1 变比）。 */
public final class TransformerScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.TRANSFORMER_ID.toString(); }

    private final SwitchPart selector = control(SwitchPart.cycle("mode", 4,
        (level, player, pos, value) -> {
            ElectricRuntime.track(level, pos);
            BlockFx.sound(level, pos, SoundEvents.LEVER_CLICK, 0.55F, 1.0F + value * 0.12F);
            Msg.bar(player, "message.lordera_creation.elec.transformer", ElectricRuntime.TRANS_LABELS[value]);
        }));
}
