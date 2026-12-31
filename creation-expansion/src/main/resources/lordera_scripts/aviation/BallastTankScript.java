package creation.aviation;

import com.gaodynasty.gdynworld.api.script.BlockScript;
import core.kit.BlockFx;
import core.kit.Msg;
import core.kit.SwitchPart;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** 压载水舱右键切换中性 / 注水下潜 / 排水上浮 / 紧急吹除。 */
public final class BallastTankScript extends BlockScript {
    @Override public String id() { return "lordera_creation:ballast_tank"; }

    private final SwitchPart selector = SwitchPart.cycle("mode", 4, (level, player, pos, mode) -> {
        BlockFx.sound(level, pos, SoundEvents.BUCKET_FILL, 0.55F, 0.9F + mode * 0.15F);
        Msg.bar(player, "message.lordera_creation.ballast.mode",
                Component.translatable("message.lordera_creation.ballast.mode." + mode));
    });
}
