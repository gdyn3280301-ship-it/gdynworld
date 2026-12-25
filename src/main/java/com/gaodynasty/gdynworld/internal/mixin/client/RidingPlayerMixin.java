package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.physics.ClientRiders;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
abstract class RidingPlayerMixin {
    /** 先说脚下踩着哪个刚体，服务端收到紧跟着的位置包就知道怎么换算。 */
    @Inject(method = "sendPosition", at = @At("HEAD"))
    private void gdynworld$riding(CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.portal.ClientDoors.step((LocalPlayer) (Object) this);
        ClientRiders.send((LocalPlayer) (Object) this);
    }
}
