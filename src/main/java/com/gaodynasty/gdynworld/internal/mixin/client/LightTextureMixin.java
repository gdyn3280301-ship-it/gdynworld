package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.LightingSwitch;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import com.mojang.blaze3d.platform.NativeImage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 关掉原版光照（RenderHooks.VANILLA_LIGHT 返回 false）时，光照图填白：原版程序画的东西不再按方块光 / 天空光变暗，脚本自己从 UV2 算光。 */
@Mixin(LightTexture.class)
public abstract class LightTextureMixin {
    @Shadow @Final private DynamicTexture lightTexture;
    @Shadow @Final private NativeImage lightPixels;

    @Inject(method = "updateLightTexture", require = 0, at = @At("TAIL"))
    private void gdynworld$flat(float partial, CallbackInfo ci) {
        if (!LightingSwitch.flat(partial)) return;
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) lightPixels.setPixelRGBA(x, y, -1);
        lightTexture.upload();
    }
}
