package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MinecraftServer.class)
abstract class EarlySpawnMixin {
    @Shadow public abstract ServerLevel overworld();

    // 仅缩短初始等待，出生区票、强加载区块恢复与加载完成事件仍由原版处理。
    @ModifyExpressionValue(method = "prepareLevels", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerChunkCache;getTickingGenerated()I"))
    private int gdynworld$minimum(int loaded) {
        if (loaded < 9 || !GdynServerConfig.earlySpawn()) return loaded;
        ServerLevel level = overworld();
        var spawn = level.getSharedSpawnPos();
        int cx = spawn.getX() >> 4, cz = spawn.getZ() >> 4;
        for (int x = cx - 1; x <= cx + 1; x++) for (int z = cz - 1; z <= cz + 1; z++)
            if (level.getChunkSource().getChunkNow(x, z) == null) return loaded;
        return Integer.MAX_VALUE;
    }
}
