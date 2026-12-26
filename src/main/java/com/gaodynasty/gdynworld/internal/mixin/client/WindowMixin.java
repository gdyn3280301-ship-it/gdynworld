package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.platform.ScreenManager;
import com.mojang.blaze3d.platform.Window;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Window.class)
abstract class WindowMixin {
    @Shadow @Final private long window;
    @Shadow @Final private ScreenManager screenManager;
    @Shadow private boolean fullscreen;
    @Shadow private int x, y, width, height, windowedX, windowedY, windowedWidth, windowedHeight;
    @Unique private boolean gdynworld$desktop;
    @Unique private int gdynworld$decorated;

    @Inject(method = "setMode", at = @At("HEAD"), cancellable = true)
    private void gdynworld$mode(CallbackInfo ci) {
        if (fullscreen && org.lwjgl.system.Platform.get() == org.lwjgl.system.Platform.WINDOWS
                && GdynClientConfig.borderlessFullscreen()) {
            var monitor = screenManager.findBestMonitor((Window)(Object)this);
            if (monitor != null) {
                if (!gdynworld$desktop) {
                    gdynworld$decorated = GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_DECORATED);
                    if (GLFW.glfwGetWindowMonitor(window) == 0) {
                        windowedX = x; windowedY = y;
                        windowedWidth = width; windowedHeight = height;
                    }
                }
                gdynworld$desktop = true;
                GLFW.glfwSetWindowAttrib(window, GLFW.GLFW_DECORATED, GLFW.GLFW_FALSE);
                x = monitor.getX(); y = monitor.getY();
                width = monitor.getCurrentMode().getWidth();
                height = monitor.getCurrentMode().getHeight();
                GLFW.glfwSetWindowMonitor(window, 0L, x, y, width, height, GLFW.GLFW_DONT_CARE);
                ci.cancel();
                return;
            }
        }
        if (gdynworld$desktop) {
            GLFW.glfwSetWindowAttrib(window, GLFW.GLFW_DECORATED, gdynworld$decorated);
            gdynworld$desktop = false;
            x = windowedX; y = windowedY; width = windowedWidth; height = windowedHeight;
        }
    }
}
