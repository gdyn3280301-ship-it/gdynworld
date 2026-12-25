package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.ime.InputMethod;
import net.minecraft.client.gui.font.TextFieldHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 自己画光标的界面（别的模组的告示牌、书）每帧都要问光标在第几个字，借这个知道有人在打字。 */
@Mixin(TextFieldHelper.class)
abstract class TextFieldHelperMixin {
    @Inject(method = "getCursorPos", at = @At("HEAD"))
    private void gdynworld$used(CallbackInfoReturnable<Integer> cir) { InputMethod.typing(); }
}
