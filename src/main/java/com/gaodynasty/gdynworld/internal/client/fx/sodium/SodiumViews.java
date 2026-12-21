package com.gaodynasty.gdynworld.internal.client.fx.sodium;

import com.gaodynasty.gdynworld.internal.client.fx.ShaderFx;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainAccess;
import com.gaodynasty.gdynworld.internal.mixin.sodium.RenderSectionManagerAccess;
import com.gaodynasty.gdynworld.internal.mixin.sodium.SodiumWorldRendererAccess;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import static org.lwjgl.opengl.GL32C.*;

/**
 * Sodium 地形接入：给每个额外视图按它自己的视锥从 RenderSectionManager 的全部已建区段里挑，建自己的区域绘制列表，
 * 交给 Sodium 的区块渲染器画（复用已上传的网格和区域批次）。不碰主相机的可见集、遮挡历史和排序，不常驻第二份网格。
 * 只画实心、镂空两层（透明层的排序数据属于主相机）。
 */
public final class SodiumViews implements TerrainAccess {
    /** 正在画额外视图：ShaderChunkRendererMixin 据此换程序、重绑目标，SodiumPrograms 据此不碰主画面的多输出帧缓冲。 */
    public static boolean drawing;
    @Nullable static ShaderInstance script;
    private static int fbo;
    private static final int[] viewport = new int[4];
    private final Map<RenderRegion, ChunkRenderList> listsByRegion = new IdentityHashMap<>();
    private int frame;

    public SodiumViews() {}

    @Nullable
    private static RenderSectionManager manager() {
        var r = SodiumWorldRenderer.instanceNullable();
        return r == null ? null : ((SodiumWorldRendererAccess) r).gdyn$manager();
    }

    @Override
    public String viewsUnavailable() {
        return manager() == null ? "no_level" : null;
    }

    /** 视图期间要用的程序（脚本程序的 Sodium 版；没有则用 Sodium 自己的）。 */
    @Nullable
    public static GlProgram<ChunkShaderInterface> program() {
        return script == null ? null : SodiumPrograms.program(script);
    }

    /** Sodium 在 begin 里设渲染类型状态时可能重绑主画面（精美画质），换回视图的目标。 */
    public static void rebind() {
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo);
        glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
    }

    @Override
    public void drawOpaque(Vec3 origin, Matrix4f viewProj, @Nullable Vector3f orthoDir, @Nullable ResourceLocation scriptId, boolean geometry,
                           @Nullable List<BlockEntity> blocks) {
        var manager = manager();
        if (manager == null) return;
        var access = (RenderSectionManagerAccess) manager;
        var frustum = new FrustumIntersection(viewProj);
        int id = ++frame;
        ObjectArrayList<ChunkRenderList> used = new ObjectArrayList<>();
        Map<ChunkRenderList, Boolean> fresh = new IdentityHashMap<>();
        for (RenderSection s : access.gdyn$sections().values()) {
            if (s == null || s.isDisposed() || !s.isBuilt()) continue;
            float x = (float) (s.getOriginX() - origin.x), y = (float) (s.getOriginY() - origin.y), z = (float) (s.getOriginZ() - origin.z);
            if (!frustum.testAab(x, y, z, x + 16, y + 16, z + 16)) continue;
            if (blocks != null) {
                collect(s.getCulledBlockEntities(), blocks);
                collect(s.getGlobalBlockEntities(), blocks);
            }
            if (!geometry || (s.getFlags() & 1) == 0) continue;
            ChunkRenderList list = listsByRegion.computeIfAbsent(s.getRegion(), ChunkRenderList::new);
            if (fresh.put(list, Boolean.TRUE) == null) {
                list.reset(id, true); // opaque passes consume insertion order
                used.add(list);
            }
            if (list.size() < 256) list.add(s.getSectionIndex(), s.getFlags());
        }
        listsByRegion.values().removeIf(list -> !fresh.containsKey(list));
        if (used.isEmpty()) return;
        ChunkRenderListIterable lists = reverse -> {
            if (!reverse) return used.iterator();
            ObjectArrayList<ChunkRenderList> r = new ObjectArrayList<>(used);
            java.util.Collections.reverse(r);
            return r.iterator();
        };
        // 正交视图：把 Sodium 的相机放到光源一侧很远处，面剔除才对；矩阵补上这段平移
        Vec3 eye = origin;
        Matrix4f matrix = viewProj;
        if (orthoDir != null && orthoDir.lengthSquared() > 1e-10f) {
            Vector3f d = new Vector3f(orthoDir).normalize(4096f);
            eye = origin.add(d.x, d.y, d.z);
            matrix = new Matrix4f(viewProj).translate(d.x, d.y, d.z);
        }
        script = scriptId == null ? null : ShaderFx.sodiumBlockShader(scriptId);
        fbo = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        glGetIntegerv(GL_VIEWPORT, viewport);
        if (script != null) {
            var u = script.getUniform("ViewPass");
            if (u != null) u.set(1f);
            var f = script.getUniform("FogStart");
            if (f != null) f.set(Float.MAX_VALUE);
        }
        // Sodium 0.8 caches draw commands by region/pass, not by camera.
        invalidateBatches(used);
        drawing = true;
        try (CommandList commands = RenderDevice.INSTANCE.createCommandList()) {
            var matrices = new ChunkRenderMatrices(matrix, new Matrix4f());
            var camera = new CameraTransform(eye.x, eye.y, eye.z);
            var renderer = access.gdyn$renderer();
            renderer.render(matrices, commands, lists, DefaultTerrainRenderPasses.SOLID, camera, false);
            renderer.render(matrices, commands, lists, DefaultTerrainRenderPasses.CUTOUT, camera, false);
            commands.flush();
        } finally {
            drawing = false;
            invalidateBatches(used);
            if (script != null) {
                var u = script.getUniform("ViewPass");
                if (u != null) u.set(0f);
            }
            script = null;
            rebind();
        }
    }

    private static void invalidateBatches(List<ChunkRenderList> lists) {
        for (var list : lists) {
            list.getRegion().clearCachedBatchFor(DefaultTerrainRenderPasses.SOLID);
            list.getRegion().clearCachedBatchFor(DefaultTerrainRenderPasses.CUTOUT);
        }
    }

    private static void collect(@Nullable BlockEntity[] from, List<BlockEntity> to) {
        if (from == null) return;
        for (var b : from) if (b != null && com.gaodynasty.gdynworld.internal.client.fx.TerrainViews.hasSheet(b)) to.add(b);
    }
}
