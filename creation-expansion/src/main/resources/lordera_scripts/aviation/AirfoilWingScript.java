package creation.aviation;

import com.gaodynasty.gdynworld.api.script.BlockScript;
import core.kit.BlockFx;
import core.kit.Msg;
import core.kit.SwitchPart;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** 固定翼机翼右键切换主翼 / 左副翼 / 右副翼 / 尾翼模式。 */
public final class AirfoilWingScript extends BlockScript {
    @Override public String id() { return "lordera_creation:airfoil_wing"; }

    private final SwitchPart selector = SwitchPart.cycle("mode", 4, (level, player, pos, mode) -> {
        BlockFx.sound(level, pos, SoundEvents.WOODEN_TRAPDOOR_OPEN, 0.5F, 1.1F + mode * 0.12F);
        Msg.bar(player, "message.lordera_creation.wing.mode",
                Component.translatable("message.lordera_creation.wing.mode." + mode));
    });
}
