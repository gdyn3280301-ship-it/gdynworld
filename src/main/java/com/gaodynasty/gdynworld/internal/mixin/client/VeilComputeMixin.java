package com.gaodynasty.gdynworld.internal.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "foundry.veil.api.client.render.shader.compiler.VeilShaderSource", remap = false)
abstract class VeilComputeMixin {
    @Shadow @Final private ResourceLocation sourceId;

    @ModifyReturnValue(method = "sourceCode", at = @At("RETURN"))
    private String gdynworld$computeVersion(String source) {
        // Veil 4.3.2 emits GLSL 410 + ARB extensions. Intel Xe rejects readonly SSBOs
        // under 410. Only promote this compute shader where the core features exist.
        if (sourceId != null && sourceId.getNamespace().equals("veil")
                && sourceId.getPath().equals("light/indirect_sphere")
                && source.startsWith("#version 410 core")
                && RenderSystem.isOnRenderThread() && GL.getCapabilities().OpenGL43) {
            return "#version 430 core" + source.substring("#version 410 core".length());
        }
        return source;
    }
}
