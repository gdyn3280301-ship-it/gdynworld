package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.ime.InputMethod;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.font.TextFieldHelper;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BookEditScreen.class)
abstract class BookEditMixin extends Screen {
    @Shadow private boolean isSigning;
    @Shadow private String title;
    @Shadow @Final private TextFieldHelper pageEdit;

    @Shadow private String getCurrentPageText() { throw new AssertionError(); }

    private BookEditMixin(Component title) { super(title); }

    @Inject(method = "render", at = @At("TAIL"))
    private void gdynworld$caret(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        int left = (width - 192) / 2 + 36;
        if (isSigning) {
            InputMethod.typing(g, left + (114 + font.width(title)) / 2f, 50, 9, false);
            return;
        }
        String s = getCurrentPageText();
        InputMethod.typing(g, font, s.substring(0, Math.clamp(pageEdit.getCursorPos(), 0, s.length())), left, 32, 114);
    }
}
