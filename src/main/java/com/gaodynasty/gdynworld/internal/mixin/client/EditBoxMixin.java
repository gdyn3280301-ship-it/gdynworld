package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.ime.InputMethod;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 正在打字的输入框每帧报一次光标位置。 */
@Mixin(EditBox.class)
abstract class EditBoxMixin {
    @Shadow @Final private Font font;
    @Shadow private String value;
    @Shadow private int displayPos, cursorPos;
    @Shadow private boolean bordered;

    @Inject(method = "renderWidget", at = @At("TAIL"))
    private void gdynworld$caret(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        var self = (EditBox) (Object) this;
        if (!self.canConsumeInput()) return;
        int from = Math.clamp(displayPos, 0, value.length()), to = Math.clamp(cursorPos, from, value.length());
        float left = self.getX() + (bordered ? 4 : 0) + font.width(value.substring(from, to)), top = bordered ? self.getY() + (self.getHeight() - 8) / 2f : self.getY();
        InputMethod.typing(self, g, Math.min(left, self.getX() + self.getWidth()), top);
    }
}
