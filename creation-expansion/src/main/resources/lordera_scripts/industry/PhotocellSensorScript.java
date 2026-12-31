package creation.industry;

import core.kit.BlockFx;
import core.kit.SwitchPart;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** 电力光敏电阻交互脚本（右键切换：白昼导通 / 暗夜导通）。 */
public final class PhotocellSensorScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.PHOTOCELL_ID.toString(); }

    private final SwitchPart selector = control(SwitchPart.cycle("mode", 2,
        (level, player, pos, value) -> {
            ElectricRuntime.track(level, pos);
            BlockFx.sound(level, pos, SoundEvents.UI_BUTTON_CLICK.value(), 0.55F, value == 1 ? 0.9F : 1.3F);
            player.displayClientMessage(Component.literal(value == 1
                    ? "⚡ [电力光敏电阻] 模式：§b暗夜导通 (天黑自动低阻通电 · 自动路灯)"
                    : "⚡ [电力光敏电阻] 模式：§e白昼导通 (见光低阻通电)"), true);
        }));
}
