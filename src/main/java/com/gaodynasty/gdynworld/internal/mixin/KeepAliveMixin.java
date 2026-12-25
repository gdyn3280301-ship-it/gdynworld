package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** 心跳照样十五秒问一次，等回答的时间按设置来。网慢又在传大文件时，回答会排在后面。 */
@Mixin(ServerCommonPacketListenerImpl.class)
abstract class KeepAliveMixin {
    @Shadow private boolean keepAlivePending;

    @ModifyConstant(method = "keepConnectionAlive", constant = @Constant(longValue = 15000L))
    private long gdynworld$patience(long vanilla) { return keepAlivePending ? Math.max(vanilla, GdynServerConfig.timeout() * 1000L) : vanilla; }
}
