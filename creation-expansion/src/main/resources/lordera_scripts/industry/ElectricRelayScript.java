package creation.industry;

import core.kit.BlockFx;
import core.kit.SwitchPart;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** 电力继电器交互脚本（右键切换 Mode 0=常开 NO / Mode 1=常闭 NC 非门）。 */
public final class ElectricRelayScript extends MachineBlockScript {
    @Override public String id() { return ElectricRuntime.RELAY_ID.toString(); }

    private final SwitchPart selector = control(SwitchPart.cycle("mode", 2,
        (level, player, pos, value) -> {
            ElectricRuntime.track(level, pos);
            BlockFx.sound(level, pos, SoundEvents.LEVER_CLICK, 0.55F, value == 1 ? 0.9F : 1.3F);
            player.displayClientMessage(Component.literal(value == 1
                    ? "⚡ [电力继电器] 已切换为：§d常闭 NC (高电平断开 = 逻辑非门 NOT)"
                    : "⚡ [电力继电器] 已切换为：§a常开 NO (高电平导通)"), true);
        }));
}
