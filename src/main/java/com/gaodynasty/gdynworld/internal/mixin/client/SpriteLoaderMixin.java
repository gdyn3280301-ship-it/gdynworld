package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.reload.AtlasUpload;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.texture.SpriteLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.Executor;

/** 后台换资源时把整张图集也在后台拼好，见 {@link AtlasUpload}。 */
@Mixin(SpriteLoader.class)
public abstract class SpriteLoaderMixin {
    @ModifyReturnValue(method = "stitch", at = @At("RETURN"))
    private SpriteLoader.Preparations gdynworld$ahead(SpriteLoader.Preparations made, @Local(argsOnly = true) Executor executor) {
        return AtlasUpload.ahead(made, executor);
    }
}
