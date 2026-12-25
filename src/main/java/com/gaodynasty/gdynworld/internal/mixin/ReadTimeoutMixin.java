package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** 两端多久收不到一个字节才算断线，原版 30 秒。 */
@Mixin(targets = {"net.minecraft.network.Connection$1", "net.minecraft.server.network.ServerConnectionListener$1"})
abstract class ReadTimeoutMixin {
    @ModifyArg(method = "initChannel", at = @At(value = "INVOKE", target = "Lio/netty/handler/timeout/ReadTimeoutHandler;<init>(I)V", remap = false))
    private int gdynworld$patience(int vanilla) { return Math.max(vanilla, GdynServerConfig.timeout()); }
}
