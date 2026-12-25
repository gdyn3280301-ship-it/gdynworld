package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerTickRateManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 卡了一下以后，原版把欠的二十来刻一口气补完，看上去所有东西快进一段。这里只补几刻，其余算了。 */
@Mixin(MinecraftServer.class)
abstract class ServerPaceMixin {
    @Shadow private long nextTickTimeNanos;
    @Shadow @Final private ServerTickRateManager tickRateManager;

    @Inject(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;startMetricsRecordingTick()V"))
    private void gdynworld$pace(CallbackInfo ci) {
        long owed = tickRateManager.nanosecondsPerTick() * GdynServerConfig.catchUp();
        nextTickTimeNanos = Math.max(nextTickTimeNanos, Util.getNanos() - owed);
    }
}
