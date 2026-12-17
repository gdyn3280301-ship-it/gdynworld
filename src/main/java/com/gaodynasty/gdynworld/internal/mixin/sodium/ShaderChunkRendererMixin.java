package com.gaodynasty.gdynworld.internal.mixin.sodium;

import com.gaodynasty.gdynworld.internal.client.fx.sodium.SodiumPrograms;
import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sodium 选好这一层的程序（Iris 关包时也在这次调用上处理）之后、绑定之前，换成脚本地形通道的 Sodium 版程序。
 * 不改 compileProgram 和 Sodium 的程序表；之后 Sodium 照常 bind / setupState / 逐区域设矩阵 / resetState / unbind，
 * 这些都落在我们程序的接口上（{@link SodiumPrograms}）。
 */
@Mixin(value = ShaderChunkRenderer.class, remap = false)
public abstract class ShaderChunkRendererMixin {
    @Shadow protected GlProgram<ChunkShaderInterface> activeProgram;

    @Inject(method = "begin", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
            target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/ShaderChunkRenderer;activeProgram:Lnet/caffeinemc/mods/sodium/client/gl/shader/GlProgram;"))
    private void gdyn$terrainPass(TerrainRenderPass pass, CallbackInfo ci) {
        if (com.gaodynasty.gdynworld.internal.client.fx.sodium.SodiumViews.drawing) {
            var view = com.gaodynasty.gdynworld.internal.client.fx.sodium.SodiumViews.program();
            if (view != null) activeProgram = view;
            com.gaodynasty.gdynworld.internal.client.fx.sodium.SodiumViews.rebind();
            return;
        }
        var program = SodiumPrograms.choose(((TerrainRenderPassAccess) pass).gdyn$renderType());
        if (program != null) activeProgram = program;
    }
}
