package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.Clip;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ShaderInstance.class)
abstract class ClipBindMixin {
    @Inject(method = "apply", at = @At("TAIL"))
    private void gdynworld$clip(CallbackInfo ci) {
        Clip.bind(((ShaderInstance) (Object) this).getId());
    }
}
