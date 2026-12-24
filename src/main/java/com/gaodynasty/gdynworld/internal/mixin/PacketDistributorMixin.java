package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 模组机器把自己的数据发给「看得见这个区块的人」：船上的发给船附近的人。 */
@Mixin(PacketDistributor.class)
public abstract class PacketDistributorMixin {
    @Inject(method = "sendToPlayersTrackingChunk", at = @At("HEAD"), cancellable = true)
    private static void gdynworld$aboard(ServerLevel level, ChunkPos chunk, CustomPacketPayload payload, CustomPacketPayload[] more, CallbackInfo ci) {
        if (!(level instanceof SpaceLevel space)) return;
        space.sendNear(chunk, payload, more);
        ci.cancel();
    }
}
