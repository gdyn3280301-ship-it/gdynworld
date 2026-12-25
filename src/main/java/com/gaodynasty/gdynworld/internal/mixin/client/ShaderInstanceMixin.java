package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.Resolution;
import com.gaodynasty.gdynworld.internal.client.fx.ZoomPass;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ScreenSize 是正在画的那张图多大：世界缩小画、镜片里另画一份时都不等于窗口。 */
@Mixin(ShaderInstance.class)
public abstract class ShaderInstanceMixin {
    @Shadow @Final @Nullable public Uniform SCREEN_SIZE;

    @Inject(method = "setDefaultUniforms", at = @At("TAIL"), require = 0)
    private void gdynworld$size(VertexFormat.Mode mode, Matrix4f view, Matrix4f projection, Window window, CallbackInfo ci) {
        if (SCREEN_SIZE == null || !Resolution.active() && !ZoomPass.active()) return;
        var target = Minecraft.getInstance().getMainRenderTarget();
        SCREEN_SIZE.set((float) target.width, (float) target.height);
    }
}
