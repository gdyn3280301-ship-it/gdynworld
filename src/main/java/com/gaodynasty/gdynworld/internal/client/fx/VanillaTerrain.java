package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import static org.lwjgl.opengl.GL32C.*;

/** 原版地形接入：读 ViewArea 里已编译的区段网格，不排编译、不加载区块。 */
final class VanillaTerrain implements TerrainAccess {
    static final VanillaTerrain INSTANCE = new VanillaTerrain();

    private VanillaTerrain() {}

    @Nullable
    static net.minecraft.client.renderer.ViewArea area() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || !((Object) mc.levelRenderer instanceof WorldPass.TerrainSource source)) return null;
        var area = source.gdynworld$area();
        return area == null || area.sections == null ? null : area;
    }

    @Override
    public String viewsUnavailable() {
        return area() == null ? "no_level" : null;
    }

    @Override
    public void drawOpaque(Vec3 origin, Matrix4f viewProj, @Nullable Vector3f orthoDir, @Nullable ResourceLocation scriptId, boolean geometry,
                           @Nullable List<BlockEntity> blocks) {
        var area = area();
        if (area == null) return;
        var frustum = new FrustumIntersection(viewProj);
        var mc = Minecraft.getInstance();
        ShaderInstance script = !geometry || scriptId == null ? null : ShaderFx.blockShader(scriptId);
        int program = 0, offset = -1;
        com.mojang.blaze3d.shaders.Uniform chunk = null;
        if (geometry) {
            if (script != null) {
                program = script.getId();
                glUseProgram(program);
                set(script, "ProjMat", viewProj);
                set(script, "ModelViewMat", new Matrix4f());
                set(script, "BodyMat", new Matrix4f());   // 同一个程序上一帧画过会动的物体，姿态还留在显卡上
                var u = script.getUniform("ViewPass");
                if (u != null) { u.set(1f); u.upload(); }
                var color = script.getUniform("ColorModulator");
                if (color != null) { color.set(1f, 1f, 1f, 1f); color.upload(); }
                var fogStart = script.getUniform("FogStart");
                if (fogStart != null) { fogStart.set(Float.MAX_VALUE); fogStart.upload(); }
                chunk = script.getUniform("ChunkOffset");
                glUniform1i(glGetUniformLocation(program, "Sampler0"), 0);
                glUniform1i(glGetUniformLocation(program, "Sampler2"), 2);
                glActiveTexture(GL_TEXTURE2);
                mc.gameRenderer.lightTexture().turnOnLightLayer();
                glBindTexture(GL_TEXTURE_2D, com.mojang.blaze3d.systems.RenderSystem.getShaderTexture(2));
            } else {
                program = TerrainViews.program();
                if (program == 0) return;
                glUseProgram(program);
                glUniformMatrix4fv(glGetUniformLocation(program, "transform"), false, viewProj.get(new float[16]));
                offset = glGetUniformLocation(program, "offset");
            }
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getId());
        }
        boolean batched = Regions.on();
        if (geometry && batched) Regions.begin();
        for (var section : area.sections) {
            if (section == null) continue;
            var p = section.getOrigin();
            float x = (float) (p.getX() - origin.x), y = (float) (p.getY() - origin.y), z = (float) (p.getZ() - origin.z);
            if (!frustum.testAab(x, y, z, x + 16, y + 16, z + 16)) continue;
            var compiled = section.getCompiled();
            if (blocks != null) for (var block : compiled.getRenderableBlockEntities())
                if (ViewActors.sheet(block) != null) blocks.add(block);
            if (!geometry) continue;
            if (batched) {
                Regions.add(section);
                continue;
            }
            for (var layer : TerrainViews.Vanilla.layers) {
                if (compiled.isEmpty(layer)) continue;
                var buffer = section.getBuffer(layer);
                if (buffer == null || buffer.isInvalid()) continue;
                if (chunk != null) { chunk.set(x, y, z); chunk.upload(); }
                else if (offset >= 0) glUniform3f(offset, x, y, z);
                buffer.bind();
                buffer.draw();
                RenderProfile.draw();
            }
        }
        if (!geometry) return;
        if (batched) {
            var to = chunk;
            int at = offset;
            for (var layer : TerrainViews.Vanilla.layers) Regions.draw(layer, origin, orthoDir, (x, y, z) -> {
                if (to != null) { to.set(x, y, z); to.upload(); }
                else if (at >= 0) glUniform3f(at, x, y, z);
            });
        }
        com.mojang.blaze3d.vertex.VertexBuffer.unbind();
        if (script != null) {
            var u = script.getUniform("ViewPass");
            if (u != null) u.set(0f);
        }
    }

    private static void set(ShaderInstance s, String name, Matrix4f m) {
        var u = s.getUniform(name);
        if (u == null) return;
        u.set(m);
        u.upload();
    }
}
