package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.physics.ClientTilt;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 镜头歪着时，鼠标的横竖按画面算；脚本可以先把这一下拿走。 */
@Mixin(MouseHandler.class)
public abstract class MouseTiltMixin {
    @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void gdynworld$tilt(LocalPlayer p, double x, double y, Operation<Void> vanilla) {
        if (com.gaodynasty.gdynworld.api.script.client.ClientInputs.engineTurn(x, y)) return;
        double[] to = ClientTilt.mouse(p, x, y);
        vanilla.call(p, to[0], to[1]);
    }
}
