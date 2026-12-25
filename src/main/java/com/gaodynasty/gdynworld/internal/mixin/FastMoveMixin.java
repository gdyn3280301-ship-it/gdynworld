package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * 原版一刻里挪过 10 格（鞘翅 17 格）就当作弊拉回去。服务器卡一下，攒着的包一起到，飞得快的人就会被拉回。
 * 上限改成设置里的数，不会比原版更严；穿墙那道检查不动。
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class FastMoveMixin {
    @ModifyConstant(method = "handleMovePlayer", constant = {@Constant(floatValue = 100.0F), @Constant(floatValue = 300.0F)})
    private float gdynworld$onFoot(float vanilla) {
        float most = GdynServerConfig.fastestMove();
        return Math.max(vanilla, most * most);
    }

    @ModifyConstant(method = "handleMoveVehicle", constant = @Constant(doubleValue = 100.0))
    private double gdynworld$riding(double vanilla) {
        double most = GdynServerConfig.fastestMove();
        return Math.max(vanilla, most * most);
    }
}
