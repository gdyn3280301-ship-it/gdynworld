package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.ime.InputMethod;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.MultilineTextField;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiLineEditBox.class)
abstract class MultiLineEditBoxMixin {
    @Shadow @Final private Font font;
    @Shadow @Final private MultilineTextField textField;

    @Inject(method = "renderContents", at = @At("TAIL"))
    private void gdynworld$caret(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        var self = (AbstractWidget) (Object) this;
        if (self.isFocused()) InputMethod.typing(g, font, textField.value().substring(0, textField.cursor()), self.getX() + 4, self.getY() + 4, self.getWidth() - 8);
    }
}
