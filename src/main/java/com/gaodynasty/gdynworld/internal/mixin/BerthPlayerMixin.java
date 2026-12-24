package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.physics.space.Berth;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 重生点在船上（{@link Berth}）。 */
@Mixin(ServerPlayer.class)
public abstract class BerthPlayerMixin {
    @Inject(method = "setRespawnPosition", at = @At("HEAD"), cancellable = true)
    private void gdynworld$remember(ResourceKey<Level> dimension, @Nullable BlockPos at, float angle, boolean forced, boolean message, CallbackInfo ci) {
        ServerPlayer p = (ServerPlayer) (Object) this;
        if (p.level().dimension() == dimension && Berth.remember(p, at, angle, forced, message)) ci.cancel();
    }

    @Inject(method = "findRespawnPositionAndUseSpawnBlock", at = @At("HEAD"), cancellable = true)
    private void gdynworld$aboard(boolean keepInventory, DimensionTransition.PostDimensionTransition post, CallbackInfoReturnable<DimensionTransition> cir) {
        DimensionTransition t = Berth.respawn((ServerPlayer) (Object) this, keepInventory, post);
        if (t != null) cir.setReturnValue(t);
    }
}
