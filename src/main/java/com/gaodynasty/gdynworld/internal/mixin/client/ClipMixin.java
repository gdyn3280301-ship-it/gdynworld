package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.Clip;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.shaders.Program;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** 顶点着色器编译前补上切面那一句，见 {@link Clip}。 */
@Mixin(Program.class)
abstract class ClipMixin {
    @WrapOperation(method = "compileShaderInternal", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/GlStateManager;glShaderSource(ILjava/util/List;)V"))
    private static void gdynworld$clip(int shader, List<String> source, Operation<Void> vanilla, @Local(argsOnly = true) Program.Type type) {
        vanilla.call(shader, type == Program.Type.VERTEX ? List.of(Clip.source(String.join("", source))) : source);
    }
}
