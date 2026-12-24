package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.physics.space.Aboard;
import net.minecraft.network.protocol.common.ServerCommonPacketListener;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.network.ServerPlayerConnection;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.function.Supplier;

/** 开着船上机器的界面时，别的模组发来的包在换算好的位置里处理：它们自己量距离、问玩家在哪个世界都对得上。 */
@Mixin(ServerPayloadContext.class)
public abstract class AboardPayloadMixin {
    @Shadow @Final private ServerCommonPacketListener listener;
    @Shadow @Final private ResourceLocation payloadId;

    @ModifyVariable(method = "enqueueWork(Ljava/lang/Runnable;)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"), argsOnly = true)
    private Runnable gdynworld$aboard(Runnable task) {
        if (GdynWorld.MOD_ID.equals(payloadId.getNamespace()) || !(listener instanceof ServerPlayerConnection c)) return task;
        return () -> Aboard.inMenu(c.getPlayer(), () -> {
            task.run();
            return null;
        });
    }

    @ModifyVariable(method = "enqueueWork(Ljava/util/function/Supplier;)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"), argsOnly = true)
    private <T> Supplier<T> gdynworld$aboardResult(Supplier<T> task) {
        if (GdynWorld.MOD_ID.equals(payloadId.getNamespace()) || !(listener instanceof ServerPlayerConnection c)) return task;
        return () -> Aboard.inMenu(c.getPlayer(), task);
    }
}
