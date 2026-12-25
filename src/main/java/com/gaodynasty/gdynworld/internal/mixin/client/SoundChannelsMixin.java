package com.gaodynasty.gdynworld.internal.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.audio.Library;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 边读边放的长声音（音乐、引擎、环境声）原版最多同时八个，多了就不响；一般声卡给两百多个声道，分它八分之一。 */
@Mixin(Library.class)
abstract class SoundChannelsMixin {
    @WrapOperation(method = "init", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/util/Mth;clamp(III)I"))
    private int gdynworld$streams(int root, int least, int most, Operation<Integer> vanilla) {
        return vanilla.call(Math.max(root, root * root / 8), least, 32);
    }
}
