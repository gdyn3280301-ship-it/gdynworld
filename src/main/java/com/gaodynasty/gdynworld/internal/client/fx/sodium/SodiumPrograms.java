package com.gaodynasty.gdynworld.internal.client.fx.sodium;

import com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Map;
import java.util.WeakHashMap;
import net.caffeinemc.mods.sodium.client.gl.device.GLRenderDevice;
import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.util.TextureUtil;
import net.caffeinemc.mods.sodium.mixin.core.render.texture.TextureAtlasAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;

import static org.lwjgl.opengl.GL20C.*;

/**
 * Sodium 地形后端的 GPU 执行部分（只在装了 Sodium 时加载）。脚本通道的程序包成 Sodium 的 {@link GlProgram}，
 * 接口实现 Sodium 每次绘制要调的几个方法：Sodium 的 uniform 都可以没有（脚本没用到就被优化掉）。
 * 纹理单元：0 方块图集、1 光照图（Sodium 的约定），脚本自己的采样器挪到 2 号起。
 */
public final class SodiumPrograms {
    private SodiumPrograms() {}

    private static final Map<ShaderInstance, Program> PROGRAMS = new WeakHashMap<>();

    static GlProgram<ChunkShaderInterface> program(ShaderInstance s) {
        return PROGRAMS.computeIfAbsent(s, Program::new);
    }

    @Nullable
    public static GlProgram<ChunkShaderInterface> choose(RenderType type) {
        ShaderInstance s = TerrainPasses.sodiumChoose(type);
        if (s == null) return null;
        return PROGRAMS.computeIfAbsent(s, Program::new);
    }

    static final class Program extends GlProgram<ChunkShaderInterface> {
        Program(ShaderInstance shader) {
            super(shader.getId(), ctx -> new Iface(shader));
        }

        @Override
        public void delete() {
            // 程序归 ShaderInstance 管，Sodium 不该删它
        }
    }

    static final class Iface implements ChunkShaderInterface {
        private final ShaderInstance shader;
        private final int modelView, projection, region, shrink, block, light, fogColor, fogStart, fogEnd, fogShape;

        Iface(ShaderInstance shader) {
            this.shader = shader;
            int id = shader.getId();
            modelView = glGetUniformLocation(id, "u_ModelViewMatrix");
            projection = glGetUniformLocation(id, "u_ProjectionMatrix");
            region = glGetUniformLocation(id, "u_RegionOffset");
            shrink = glGetUniformLocation(id, "u_TexCoordShrink");
            block = glGetUniformLocation(id, "u_BlockTex");
            light = glGetUniformLocation(id, "u_LightTex");
            fogColor = glGetUniformLocation(id, "u_FogColor");
            fogStart = glGetUniformLocation(id, "u_FogStart");
            fogEnd = glGetUniformLocation(id, "u_FogEnd");
            fogShape = glGetUniformLocation(id, "u_FogShape");
        }

        @Override
        public void setupState() {
            var window = Minecraft.getInstance().getWindow();
            shader.setDefaultUniforms(VertexFormat.Mode.QUADS, RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(), window);
            shader.apply();   // 脚本 uniform 和采样器（采样器先落在 0 号起）
            glUseProgram(shader.getId());
            // 从后往前挪两个单元，腾出 0、1
            int n = shader.samplerLocations.size();
            for (int i = n - 1; i >= 0; i--) {
                GlStateManager._activeTexture(GL_TEXTURE0 + i);
                int texture = glGetInteger(GL_TEXTURE_BINDING_2D);
                GlStateManager._activeTexture(GL_TEXTURE0 + i + 2);
                GlStateManager._bindTexture(texture);
                glUniform1i(shader.samplerLocations.get(i), i + 2);
            }
            GlStateManager._activeTexture(GL_TEXTURE0);
            GlStateManager._bindTexture(TextureUtil.getBlockTextureId());
            GlStateManager._activeTexture(GL_TEXTURE0 + 1);
            GlStateManager._bindTexture(TextureUtil.getLightTextureId());
            GlStateManager._activeTexture(GL_TEXTURE0);
            if (block >= 0) glUniform1i(block, 0);
            if (light >= 0) glUniform1i(light, 1);
            if (shrink >= 0) {
                var atlas = (TextureAtlasAccessor) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
                double precision = 1 << GLRenderDevice.INSTANCE.getSubTexelPrecisionBits(), eps = 1.0 / 32768.0;
                glUniform2f(shrink, (float) (eps - 1.0 / atlas.sodium$getWidth() / precision), (float) (eps - 1.0 / atlas.sodium$getHeight() / precision));
            }
            if (fogColor >= 0) {
                float[] c = RenderSystem.getShaderFogColor();
                glUniform4f(fogColor, c[0], c[1], c[2], c[3]);
            }
            if (fogStart >= 0) glUniform1f(fogStart, RenderSystem.getShaderFogStart());
            if (fogEnd >= 0) glUniform1f(fogEnd, RenderSystem.getShaderFogEnd());
            if (fogShape >= 0) glUniform1i(fogShape, RenderSystem.getShaderFogShape().getIndex());
            if (!SodiumViews.drawing) TerrainPasses.beginDraw();   // 多输出帧缓冲、深度写入开关（额外视图不碰）
        }

        @Override
        public void resetState() {
            if (!SodiumViews.drawing) TerrainPasses.endDraw();
            shader.clear();   // 复位 ShaderInstance 的静态程序缓存，后面原版的程序照常绑
        }

        @Override
        public void setProjectionMatrix(Matrix4fc m) {
            matrix(projection, m);
        }

        @Override
        public void setModelViewMatrix(Matrix4fc m) {
            matrix(modelView, m);
        }

        @Override
        public void setRegionOffset(float x, float y, float z) {
            if (region >= 0) glUniform3f(region, x, y, z);
        }

        private static void matrix(int location, Matrix4fc m) {
            if (location < 0) return;
            try (var stack = MemoryStack.stackPush()) {
                glUniformMatrix4fv(location, false, m.get(stack.mallocFloat(16)));
            }
        }
    }
}
