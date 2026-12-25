package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.reload.AtlasUpload;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 拼好整张图集一次传完，见 {@link AtlasUpload}。 */
@Mixin(TextureAtlas.class)
public abstract class TextureAtlasMixin {
    @WrapOperation(method = "upload", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;uploadFirstFrame()V"))
    private void gdynworld$later(TextureAtlasSprite sprite, Operation<Void> original) {
        if (!AtlasUpload.later((TextureAtlas) (Object) this, sprite)) original.call(sprite);
    }

    @Inject(method = "upload", at = @At(value = "INVOKE", ordinal = 0,
            target = "Ljava/util/List;copyOf(Ljava/util/Collection;)Ljava/util/List;"))
    private void gdynworld$flush(SpriteLoader.Preparations preparations, CallbackInfo ci) {
        AtlasUpload.flush((TextureAtlas) (Object) this, preparations.regions());
    }
}
