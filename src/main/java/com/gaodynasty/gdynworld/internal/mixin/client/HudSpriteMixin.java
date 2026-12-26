package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.HudSprites;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiGraphics.class)
abstract class HudSpriteMixin {
    @Inject(method = "innerBlit(Lnet/minecraft/resources/ResourceLocation;IIIIIFFFF)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void gdynworld$collect(ResourceLocation texture, int x1, int x2, int y1, int y2, int z,
                                   float u1, float u2, float v1, float v2, CallbackInfo ci) {
        if (HudSprites.add((GuiGraphics)(Object)this, texture, x1, x2, y1, y2, z, u1, u2, v1, v2)) ci.cancel();
    }
}
