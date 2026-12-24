package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 拿着船上方块的坐标来真世界问：给隐藏世界的那一块（{@link FarZone}）。 */
@Mixin(ServerChunkCache.class)
public abstract class ServerChunkCacheMixin {
    @Shadow @Final public ServerLevel level;

    @Inject(method = "getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;", at = @At("HEAD"), cancellable = true)
    private void gdynworld$aboard(int x, int z, ChunkStatus status, boolean require, CallbackInfoReturnable<ChunkAccess> cir) {
        if (!FarZone.far(x, z)) return;
        LevelChunk c = FarZone.chunk(level, x, z);
        if (c != null) cir.setReturnValue(c);
    }

    @Inject(method = "getChunkNow", at = @At("HEAD"), cancellable = true)
    private void gdynworld$aboardNow(int x, int z, CallbackInfoReturnable<LevelChunk> cir) {
        if (!FarZone.far(x, z)) return;
        LevelChunk c = FarZone.chunk(level, x, z);
        if (c != null) cir.setReturnValue(c);
    }

    @Inject(method = "hasChunk", at = @At("HEAD"), cancellable = true)
    private void gdynworld$aboardHas(int x, int z, CallbackInfoReturnable<Boolean> cir) {
        if (FarZone.far(x, z) && FarZone.chunk(level, x, z) != null) cir.setReturnValue(true);
    }
}
