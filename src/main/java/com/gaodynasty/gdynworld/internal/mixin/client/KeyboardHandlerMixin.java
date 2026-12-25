package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.ime.InputMethod;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;

/** 按快捷键打开界面的那一下，不把字漏进输入框。 */
@Mixin(KeyboardHandler.class)
abstract class KeyboardHandlerMixin {
    @WrapMethod(method = "keyPress")
    private void gdynworld$key(long window, int key, int scan, int action, int mods, Operation<Void> original) {
        InputMethod.keyBefore();
        original.call(window, key, scan, action, mods);
        InputMethod.keyAfter();
    }

    @WrapMethod(method = "charTyped")
    private void gdynworld$char(long window, int code, int mods, Operation<Void> original) {
        if (!InputMethod.swallowed()) original.call(window, InputMethod.slash(code), mods);
    }
}
