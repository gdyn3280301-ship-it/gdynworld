package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.ProgramCache;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.shaders.ProgramManager;
import com.mojang.blaze3d.shaders.Shader;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

/** 链接之前先看本机有没有存着，见 {@link ProgramCache}。 */
@Mixin(ProgramManager.class)
abstract class ProgramLinkMixin {
    @Redirect(method = "linkShader", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/GlStateManager;glLinkProgram(I)V"))
    private static void gdynworld$link(int program, @Local(argsOnly = true) Shader shader) {
        ProgramCache.link(program, shader instanceof ShaderInstance s ? s.getVertexFormat().getElementAttributeNames() : List.of());
    }
}
