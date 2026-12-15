package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import com.gaodynasty.gdynworld.internal.client.fx.WorldPass;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.*;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin implements WorldPass.TerrainSource {
    @Shadow private ViewArea viewArea;
    @Override public ViewArea gdynworld$area() { return viewArea; }

    @WrapMethod(method="renderLevel")
    private void gdynworld$world(DeltaTracker delta, boolean outline, Camera camera, GameRenderer game,
                                 LightTexture light, Matrix4f view, Matrix4f projection, Operation<Void> original) {
        boolean owner=WorldPass.begin(), completed=false;
        try {
            original.call(delta,outline,camera,game,light,view,projection);
            completed=true;
        } finally {
            if(owner) WorldPass.end(completed);
        }
    }

    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void gdynworld$hideCloudsInControlMode(CallbackInfo ci) {
        if (ControlCamera.isActive()) {
            ci.cancel();
        }
    }
}
