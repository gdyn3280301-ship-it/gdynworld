package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.npc.NpcModel;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;

import java.nio.FloatBuffer;
import java.util.*;

import static org.lwjgl.opengl.GL32C.*;

/** Render-thread only. Share geometry across skins, not across model bakes.
 * A palette belongs to one draw, never to a living entity or a future frame. */
public final class NpcInstances {
    private static final int ROWS = 1024, BYTES = ROWS * 16;
    private static final class Model {
        final NpcMesh[] meshes = new NpcMesh[4];
        final Map<ResourceLocation, Batch> skins = new HashMap<>();
        final Set<ResourceLocation> seen = new HashSet<>();
    }
    private static final class Batch {
        final RenderType layer;
        final Copies[] groups = new Copies[4];
        int idle;
        Batch(ResourceLocation skin) { layer = RenderType.entityCutoutNoCull(skin); }
    }
    private static final class Copies {
        final NpcMesh mesh;
        final RenderType layer;
        float[] data = new float[0];
        int count;
        Copies(NpcMesh mesh, RenderType layer) { this.mesh = mesh; this.layer = layer; }

        void add(ModelPart[] parts, PoseStack pose, int light) {
            int stride = mesh.rows * 4, offset = count * stride;
            if (data.length < offset + stride)
                data = Arrays.copyOf(data, Math.max(4 * stride, data.length * 2));
            for (int i = 0; i < mesh.bones; i++) {
                pose.pushPose();
                try {
                    parts[i].translateAndRotate(pose);
                    var m = pose.last().pose();
                    data[offset++] = m.m00(); data[offset++] = m.m10(); data[offset++] = m.m20(); data[offset++] = m.m30();
                    data[offset++] = m.m01(); data[offset++] = m.m11(); data[offset++] = m.m21(); data[offset++] = m.m31();
                    data[offset++] = m.m02(); data[offset++] = m.m12(); data[offset++] = m.m22(); data[offset++] = m.m32();
                } finally { pose.popPose(); }
            }
            data[offset] = (light >> 4) & 15;
            data[offset+1] = (light >> 20) & 15;
            if (count++ == 0) pending.add(this);
        }
    }
    private static final Map<NpcModel, Model> models = new IdentityHashMap<>();
    private static final List<Copies> pending = new ArrayList<>();
    private static final FloatBuffer staging = BufferUtils.createFloatBuffer(ROWS * 4);
    private static final Matrix4f matrix = new Matrix4f();
    private static final float[] projection = new float[16];
    private static int program, ubo, viewProj, light0, light1, fogShape, fogRange, fogColor, stride, proxy;
    private static boolean enabled, failed, useProxy;
    private static int instances, proxies, draws;

    private NpcInstances() {}
    public static int instances() { return instances; }
    public static int proxies() { return proxies; }
    public static int draws() { return draws; }

    static void begin() {
        instances = proxies = draws = 0;
        enabled = !failed && RenderMode.custom() && !RenderMode.shaderPack() && !Minecraft.useShaderTransparency()
                && GdynClientConfig.entityBatching() && GdynClientConfig.fastNpcModels() && GdynClientConfig.npcInstancing();
        useProxy = enabled && GdynClientConfig.npcFarProxy();
        for (Model model : models.values()) {
            model.seen.clear();
            model.skins.values().removeIf(b -> ++b.idle > 120);
        }
    }

    public static boolean offer(NpcModel model, ModelPart[] parts, ResourceLocation skin, int lod,
                                PoseStack pose, VertexConsumer to, int light, int overlay, int color) {
        if (!enabled || skin == null || color != -1 || overlay != OverlayTexture.NO_OVERLAY
                || parts.length != 12 || !EntityBatch.accepts(to, skin) || ZoomPass.active()
                || !RenderSystem.isOnRenderThread() || !RenderMode.custom()) return false;
        int bones = lod == 2 ? 6 : 12;
        if (Math.abs(pose.last().pose().determinant3x3()) < 1e-12f) return false;
        for (int i = 0; i < parts.length; i++) {
            var p = parts[i];
            if (p.xScale == 0 || p.yScale == 0 || p.zScale == 0
                    || !((Object)p instanceof NpcModel.Children c) || c.gdynworld$hasChildren()
                    || (i < bones ? !p.visible || p.skipDraw : p.visible && !p.skipDraw)) return false;
        }
        Model layout = models.computeIfAbsent(model, ignored -> new Model());
        Batch batch = layout.skins.get(skin);
        if (batch == null) {
            // A unique skin is cheaper on the normal path. Promote on the second occurrence.
            if (layout.seen.add(skin)) return false;
            layout.skins.put(skin, batch = new Batch(skin));
        }
        batch.idle = 0;
        // Bit 0 removes the outer skin only at the existing far LOD.
        int kind = (lod == 2 ? 1 : 0) | (lod > 0 && useProxy ? 2 : 0);
        Copies group = batch.groups[kind];
        if (group == null) {
            if (layout.meshes[kind] == null) {
                try (var state = new PassState(0, false)) {
                    if (program == 0) initialize();
                    layout.meshes[kind] = new NpcMesh(parts, bones, kind >= 2);
                } catch (RuntimeException ex) {
                    disable(ex);
                    return false;
                }
            }
            batch.groups[kind] = group = new Copies(layout.meshes[kind], batch.layer);
        }
        group.add(parts, pose, light);
        return true;
    }

    private static void initialize() {
        var vanilla = GameRenderer.getRendertypeEntityCutoutShader();
        if (vanilla == null || vanilla.LIGHT0_DIRECTION == null || vanilla.LIGHT1_DIRECTION == null
                || glGetInteger(GL_MAX_UNIFORM_BLOCK_SIZE) < BYTES) throw new IllegalStateException("Unsupported NPC palette");
        program = PassState.program("npc_instances", "npc_instances", "Position", "UV", "Normal", "BackPosition", "BackUV", "BackNormal");
        int block = glGetUniformBlockIndex(program, "Palette");
        if (block < 0) throw new IllegalStateException("Missing NPC palette");
        glUniformBlockBinding(program, block, 0);
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program, "Skin"), 0);
        glUniform1i(glGetUniformLocation(program, "Lightmap"), 1);
        viewProj = glGetUniformLocation(program, "ViewProj");
        light0 = glGetUniformLocation(program, "Light0");
        light1 = glGetUniformLocation(program, "Light1");
        fogShape = glGetUniformLocation(program, "FogShape");
        fogRange = glGetUniformLocation(program, "FogRange");
        fogColor = glGetUniformLocation(program, "FogColor");
        stride = glGetUniformLocation(program, "Stride");
        proxy = glGetUniformLocation(program, "Proxy");
        ubo = glGenBuffers();
    }

    static void flush() {
        if (pending.isEmpty()) return;
        int oldBuffer = glGetInteger(GL_UNIFORM_BUFFER_BINDING);
        int oldBase = glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, 0);
        long start = glGetInteger64i(GL_UNIFORM_BUFFER_START, 0);
        long length = glGetInteger64i(GL_UNIFORM_BUFFER_SIZE, 0);
        try {
            for (Copies group : pending) draw(group);
        } catch (RuntimeException e) {
            disable(e);
        } finally {
            if (oldBase != 0 && length > 0) glBindBufferRange(GL_UNIFORM_BUFFER, 0, oldBase, start, length);
            else glBindBufferBase(GL_UNIFORM_BUFFER, 0, oldBase);
            glBindBuffer(GL_UNIFORM_BUFFER, oldBuffer);
            for (Copies group : pending) group.count = 0;
            pending.clear();
        }
    }

    private static void draw(Copies group) {
        group.layer.setupRenderState();
        try (var state = new PassState(2)) {
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glDepthMask(true);
            glUseProgram(program);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, RenderSystem.getShaderTexture(0));
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D, RenderSystem.getShaderTexture(2));
            matrix.set(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix()).get(projection);
            glUniformMatrix4fv(viewProj, false, projection);
            var vanilla = GameRenderer.getRendertypeEntityCutoutShader();
            RenderSystem.setupShaderLights(vanilla);
            glUniform3fv(light0, vanilla.LIGHT0_DIRECTION.getFloatBuffer().duplicate().position(0).limit(3));
            glUniform3fv(light1, vanilla.LIGHT1_DIRECTION.getFloatBuffer().duplicate().position(0).limit(3));
            glUniform1i(fogShape, RenderSystem.getShaderFogShape().getIndex());
            glUniform2f(fogRange, RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd());
            glUniform4fv(fogColor, RenderSystem.getShaderFogColor());
            NpcMesh mesh = group.mesh;
            glUniform1i(stride, mesh.rows);
            glUniform1i(proxy, mesh.proxy ? 1 : 0);
            glBindVertexArray(mesh.vao);
            glBindBuffer(GL_UNIFORM_BUFFER, ubo);
            int limit = ROWS / mesh.rows;
            for (int i = 0; i < group.count; i += limit) {
                int n = Math.min(limit, group.count - i);
                staging.clear().put(group.data, i * mesh.rows * 4, n * mesh.rows * 4).flip();
                glBufferData(GL_UNIFORM_BUFFER, BYTES, GL_STREAM_DRAW);
                glBufferSubData(GL_UNIFORM_BUFFER, 0, staging);
                glBindBufferBase(GL_UNIFORM_BUFFER, 0, ubo);
                glDrawArraysInstanced(GL_TRIANGLES, 0, mesh.vertices, n);
                RenderProfile.draw();
                draws++;
                instances += n;
                if (mesh.proxy) proxies += n;
            }
        } finally { group.layer.clearRenderState(); }
    }

    private static void disable(RuntimeException ex) {
        enabled = false;
        failed = true;
        com.mojang.logging.LogUtils.getLogger().warn("NPC instancing disabled until reload", ex);
    }

    static void clear() {
        enabled = failed = false;
        pending.clear();
        for (Model m : models.values()) for (NpcMesh mesh : m.meshes) if (mesh != null) mesh.close();
        models.clear();
        if (program != 0) glDeleteProgram(program);
        if (ubo != 0) glDeleteBuffers(ubo);
        program = ubo = 0;
    }
}
