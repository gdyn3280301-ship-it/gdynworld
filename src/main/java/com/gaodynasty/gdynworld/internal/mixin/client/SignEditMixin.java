package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.ime.InputMethod;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.font.TextFieldHelper;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractSignEditScreen.class)
abstract class SignEditMixin extends Screen {
    @Shadow @Final private SignBlockEntity sign;
    @Shadow @Final private String[] messages;
    @Shadow private int line;
    @Shadow @Nullable private TextFieldHelper signField;

    private SignEditMixin(Component title) { super(title); }

    @Inject(method = "renderSignText", at = @At("TAIL"))
    private void gdynworld$caret(GuiGraphics g, CallbackInfo ci) {
        String s = messages[line];
        if (signField == null || s == null) return;
        int step = sign.getTextLineHeight(), at = Math.clamp(signField.getCursorPos(), 0, s.length());
        InputMethod.typing(g, font.width(s.substring(0, at)) - font.width(s) / 2f, (line - 2) * step, step, false);
    }
}
