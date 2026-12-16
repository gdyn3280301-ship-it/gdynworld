package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.RenderViews;
import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.util.*;
import java.util.function.Predicate;

import static org.lwjgl.opengl.GL32C.*;

/**
 * 脚本登记的额外视图（{@link RenderViews}）：在 AFTER_SKY（RenderFrame.begin）按预算把已编译的区块段和附近的动态模型画进各自的深度图或图集一块。
 * 只读 ViewArea 里现成的网格，不排区块编译、不加载区块；动态模型复用副视图的 ViewActors（不推进主画面的挂点、骨骼、对象历史）。
 * 着色器按 publish 前缀读矩阵、范围、状态和纹理（{@link #bind}）。
 */
public final class ViewPasses {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_VIEWS = 16;
    private static final long IDLE = 2_000_000_000L;

    static final class Surface {
        int fbo, depth, color, size;
        boolean withColor;
        long used;
        int users;

        void ensure(int resolution, boolean colored) {
            if (fbo != 0 && size == resolution && withColor == colored) {
                glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo);
                return;
            }
            close();
            fbo = glGenFramebuffers();
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fbo);
            depth = PassState.texture(GL_DEPTH_COMPONENT24, resolution, resolution);
            PassState.attach(GL_DEPTH_ATTACHMENT, depth);
            if (colored) {
                color = PassState.texture(GL_RGBA8, resolution, resolution);
                PassState.attach(GL_COLOR_ATTACHMENT0, color);
                glDrawBuffer(GL_COLOR_ATTACHMENT0);
            } else glDrawBuffer(GL_NONE);
            PassState.check();
            size = resolution;
            withColor = colored;
        }

        long bytes() { return fbo == 0 ? 0 : (withColor ? 8L : 4L) * size * size; }

        void close() {
            if (fbo != 0) glDeleteFramebuffers(fbo);
            if (depth != 0) glDeleteTextures(depth);
            if (color != 0) glDeleteTextures(color);
            fbo = depth = color = size = 0;
        }
    }

    static final class View implements RenderViews.View {
        final RenderViews.Builder spec;
        final Class<?> owner = ScriptOwner.caller();
        final Surface own = new Surface();
        final Matrix4f matrix = new Matrix4f(), published = new Matrix4f();
        Vec3 origin = Vec3.ZERO;
        long used, rendered;
        int frame = Integer.MIN_VALUE / 2;
        boolean valid, closed;

        View(RenderViews.Builder spec) {
            this.spec = spec;
            this.used = System.nanoTime();
        }

        @Override public Matrix4f matrix() { return new Matrix4f(matrix); }
        @Override public Vec3 origin() { return origin; }
        @Override public boolean valid() { return valid && !closed; }

        @Override public void close() {
            if (closed) return;
            closed = true;
            var next = new ArrayList<>(views);
            next.remove(this);
            views = List.copyOf(next);
            if (spec.atlas != null) {
                Surface a = atlases.get(spec.atlas);
                if (a != null && --a.users <= 0) dispose(() -> { a.close(); atlases.remove(spec.atlas, a); });
            }
            dispose(own::close);
        }

        Surface surface() {
            return spec.atlas == null ? own : atlases.get(spec.atlas);
        }
    }

    private static List<View> views = List.of();
    private static final Map<String, Surface> atlases = new HashMap<>();
    private static int frames, cursor;
    private static ViewActors actors;
    private static boolean actorsFailed, failed;
    private static final List<BlockEntity> blocks = new ArrayList<>();
    private static final Matrix4f scratch = new Matrix4f();

    private ViewPasses() {}

    public static RenderViews.View add(RenderViews.Builder spec) {
        if (views.size() >= MAX_VIEWS) throw new IllegalStateException("At most " + MAX_VIEWS + " views");
        for (View v : views) if (v.spec.id.equals(spec.id)) throw new IllegalStateException("View " + spec.id + " already installed");
        if (spec.atlas != null) {
            Surface a = atlases.computeIfAbsent(spec.atlas, k -> new Surface());
            if (a.users > 0 && a.size != 0 && a.size != spec.atlasSize) throw new IllegalStateException("Atlas " + spec.atlas + " size mismatch");
            a.users++;
        }
        var view = new View(spec);
        var next = new ArrayList<>(views);
        next.add(view);
        views = List.copyOf(next);
        return view;
    }

    @Nullable
    public static String unavailable() {
        if (TerrainViews.replaced()) return "sodium";
        if (RenderMode.shaderPack()) return "shader_pack";
        if (!RenderMode.custom()) return "custom_rendering_off";
        return null;
    }

    private static void dispose(Runnable gl) {
        if (com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) gl.run();
        else com.mojang.blaze3d.systems.RenderSystem.recordRenderCall(gl::run);
    }

    // ---- 画 ----

    /** 每帧一次（AFTER_SKY，主画面）：按预算重画到期的视图。 */
    static void render(Vec3 camera, long now) {
        frames++;
        if (views.isEmpty()) return;
        idle(now);
        if (failed || unavailable() != null) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || !((Object) mc.levelRenderer instanceof WorldPass.TerrainSource source)) return;
        var area = source.gdynworld$area();
        if (area == null || area.sections == null) return;
        int pressure = RenderProfile.budget.level();
        boolean fast = mc.options.graphicsMode().get() == net.minecraft.client.GraphicsStatus.FAST;
        long budget = pressure >= 3 ? 0 : (4L << 20) >> ((fast ? 1 : 0) + pressure);
        if (budget == 0) return;
        long spent = 0;
        List<View> list = views;
        int n = list.size();
        try (var state = new PassState(3)) {
            boolean scissor = glIsEnabled(GL_SCISSOR_TEST);
            try {
                for (int k = 0; k < n; k++) {
                    View v = list.get((cursor + k) % n);
                    if (v.closed) continue;
                    if (v.valid && now - v.used >= IDLE) continue;          // 没人读：不画
                    if (v.valid && frames - v.frame < v.spec.every) continue;
                    long pixels = (long) v.spec.resolution * v.spec.resolution;
                    if (spent + pixels > budget && spent > 0) continue;     // 超预算：沿用旧图（至少画一个，免得大视图永远画不上）
                    if (!draw(v, area, camera, fast)) continue;
                    spent += pixels;
                }
            } finally {
                if (scissor) glEnable(GL_SCISSOR_TEST);
                else glDisable(GL_SCISSOR_TEST);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Render views disabled", e);
            release();
            failed = true;
        }
        cursor = (cursor + 1) % Math.max(1, n);
    }

    private static boolean draw(View v, net.minecraft.client.renderer.ViewArea area, Vec3 camera, boolean fast) {
        var spec = v.spec;
        Vec3 origin;
        try {
            origin = spec.origin != null ? spec.origin.get() : camera;
            if (origin == null || !Double.isFinite(origin.lengthSqr())) return false;
            if (!matrixFor(v, origin)) return false;
        } catch (Throwable t) {
            LOGGER.error("Render view {} supplier failed; view removed", spec.id, t);
            v.close();
            return false;
        }
        Surface target = v.surface();
        int x = 0, y = 0, size = spec.resolution;
        if (spec.atlas != null) {
            target.ensure(spec.atlasSize, false);
            x = spec.atlasX;
            y = spec.atlasY;
        } else target.ensure(size, spec.color);
        target.used = System.nanoTime();
        glViewport(x, y, size, size);
        glEnable(GL_SCISSOR_TEST);
        glScissor(x, y, size, size);
        glDepthMask(true);
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LEQUAL);
        glClearBufferfv(GL_DEPTH, 0, new float[] {1});
        if (target.withColor) glClearBufferfv(GL_COLOR, 0, new float[] {0.43f, 0.63f, 0.82f, 1});
        var frustum = new FrustumIntersection(scratch);
        blocks.clear();
        if (spec.terrain) terrain(v, area, origin, frustum);
        else if (spec.blockEntities) collectBlocks(area, origin, frustum);
        if (spec.entities || spec.blockEntities) actors(v, origin, frustum, fast);
        v.matrix.set(scratch);
        v.origin = origin;
        v.frame = frames;
        v.rendered = System.nanoTime();
        v.valid = true;
        RenderProfile.terrain(false);
        return true;
    }

    /** 算这一帧的视图矩阵（相对视图原点）进 scratch。 */
    private static boolean matrixFor(View v, Vec3 origin) {
        var spec = v.spec;
        if (spec.matrix != null) {
            Matrix4f m = spec.matrix.get();
            if (m == null || !m.isFinite()) return false;
            scratch.set(m);
            return true;
        }
        if (spec.direction != null) {
            Vector3f d = spec.direction.get();
            if (d == null || !(d.lengthSquared() > 1e-10f) || !d.isFinite()) return false;
            TerrainViews.orthographic(scratch, origin, new Vector3f(d).normalize(), spec.extent, spec.resolution);
            return true;
        }
        float[] p = spec.perspective.get();
        if (p == null || p.length < 3 || !Float.isFinite(p[0] + p[1] + p[2])) return false;
        scratch.setPerspective((float) Math.toRadians(Math.clamp(p[2], 5, 170)), 1, spec.near, spec.far)
                .rotateX((float) Math.toRadians(Math.clamp(p[1], -90, 90)))
                .rotateY((float) Math.toRadians(p[0] + 180));
        return true;
    }

    private static void collectBlocks(net.minecraft.client.renderer.ViewArea area, Vec3 origin, FrustumIntersection frustum) {
        for (var section : area.sections) {
            if (section == null) continue;
            var p = section.getOrigin();
            float x = (float) (p.getX() - origin.x), y = (float) (p.getY() - origin.y), z = (float) (p.getZ() - origin.z);
            if (!frustum.testAab(x, y, z, x + 16, y + 16, z + 16)) continue;
            for (var block : section.getCompiled().getRenderableBlockEntities())
                if (ViewActors.sheet(block) != null) blocks.add(block);
        }
    }

    private static void terrain(View v, net.minecraft.client.renderer.ViewArea area, Vec3 origin, FrustumIntersection frustum) {
        var mc = Minecraft.getInstance();
        ShaderInstance script = v.spec.terrainShader == null ? null : ShaderFx.blockShader(v.spec.terrainShader);
        int program;
        com.mojang.blaze3d.shaders.Uniform chunk = null;
        if (script != null) {
            program = script.getId();
            glUseProgram(program);
            set(script, "ProjMat", scratch);
            set(script, "ModelViewMat", new Matrix4f());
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
            mc.gameRenderer.lightTexture().turnOnLightLayer();   // 原版本来每帧就这样设，拿它的纹理号
            glBindTexture(GL_TEXTURE_2D, com.mojang.blaze3d.systems.RenderSystem.getShaderTexture(2));
        } else {
            program = TerrainViews.program();
            if (program == 0) return;
            glUseProgram(program);
            glUniformMatrix4fv(glGetUniformLocation(program, "transform"), false, scratch.get(new float[16]));
        }
        int offset = script == null ? glGetUniformLocation(program, "offset") : -1;
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getId());
        for (var section : area.sections) {
            if (section == null) continue;
            var p = section.getOrigin();
            float x = (float) (p.getX() - origin.x), y = (float) (p.getY() - origin.y), z = (float) (p.getZ() - origin.z);
            if (!frustum.testAab(x, y, z, x + 16, y + 16, z + 16)) continue;
            var compiled = section.getCompiled();
            if (v.spec.blockEntities) for (var block : compiled.getRenderableBlockEntities())
                if (ViewActors.sheet(block) != null) blocks.add(block);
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
        com.mojang.blaze3d.vertex.VertexBuffer.unbind();
        if (script != null) {
            var u = script.getUniform("ViewPass");
            if (u != null) u.set(0f);   // 主画面下次 apply 时传 0
        }
    }

    private static void set(ShaderInstance s, String name, Matrix4f m) {
        var u = s.getUniform(name);
        if (u == null) return;
        u.set(m);
        u.upload();
    }

    private static void actors(View v, Vec3 origin, FrustumIntersection frustum, boolean fast) {
        if (actorsFailed) return;
        int program = TerrainViews.program();
        if (program == 0) return;
        try {
            if (actors == null) actors = new ViewActors();
            List<BlockEntity> list = v.spec.blockEntities ? blocks : List.of();
            var stream = actors.collect(origin, frustum, !v.spec.color, fast, RenderFrame.partial, list);
            if (stream.empty() || !v.spec.entities && list.isEmpty()) return;
            glUseProgram(program);
            glUniformMatrix4fv(glGetUniformLocation(program, "transform"), false, scratch.get(new float[16]));
            glUniform3f(glGetUniformLocation(program, "offset"), 0, 0, 0);
            stream.draw(program);
        } catch (RuntimeException e) {
            actorsFailed = true;
            LOGGER.warn("Render view models disabled", e);
        }
    }

    // ---- 着色器读 ----

    /** 给着色器填 publish 前缀的矩阵、范围、状态和纹理；读过就算「有人用」。 */
    static void bind(ShaderInstance shader) {
        List<View> list = views;
        if (list.isEmpty()) return;
        long now = System.nanoTime();
        Vec3 camera = RenderFrame.camera();
        for (View v : list) {
            String p = v.spec.publish;
            if (p == null || v.closed) continue;
            var matrix = shader.getUniform(p + "Matrix");
            var info = shader.getUniform(p + "Info");
            if (matrix == null && info == null) continue;
            v.used = now;
            Surface s = v.surface();
            boolean ok = v.valid && s != null && s.depth != 0;
            if (matrix != null) {
                v.published.set(v.matrix).translate((float) (camera.x - v.origin.x), (float) (camera.y - v.origin.y), (float) (camera.z - v.origin.z));
                matrix.set(v.published);
            }
            if (info != null) info.set(ok ? 1f : 0f, v.spec.resolution, ok ? frames - v.frame : 0f, v.spec.atlas == null ? v.spec.resolution : v.spec.atlasSize);
            var region = shader.getUniform(p + "Region");
            if (region != null) {
                if (v.spec.atlas == null) region.set(0f, 0f, 1f, 1f);
                else {
                    float a = v.spec.atlasSize;
                    region.set(v.spec.atlasX / a, v.spec.atlasY / a, (v.spec.atlasX + v.spec.resolution) / a, (v.spec.atlasY + v.spec.resolution) / a);
                }
            }
            shader.setSampler(p + "Depth", ok ? s.depth : DepthCopy.far());
            if (v.spec.color) shader.setSampler(p + "Color", ok && s.color != 0 ? s.color : DepthCopy.far());
        }
    }

    // ---- 生命周期 ----

    /** 读的人走了：两秒没画、两秒没读的图放掉。 */
    static void idle(long now) {
        for (View v : views) {
            if (v.valid && now - v.used >= 2 * IDLE && v.own.fbo != 0) {
                v.own.close();
                v.valid = false;
            }
        }
        for (Surface a : atlases.values()) if (a.fbo != 0 && now - a.used >= 2 * IDLE) {
            a.close();
            for (View v : views) if (v.spec.atlas != null && atlases.get(v.spec.atlas) == a) v.valid = false;
        }
    }

    static long bytes() {
        long total = 0;
        for (View v : views) total += v.own.bytes();
        for (Surface a : atlases.values()) total += a.bytes();
        return total;
    }

    public static void clear() {
        for (View v : views) v.closed = true;
        views = List.of();
        dispose(ViewPasses::release);
    }

    public static void purge(Predicate<Class<?>> stale) {
        for (View v : views) if (ScriptOwner.stale(stale, v.owner)) v.close();
    }

    static void release() {
        for (View v : views) {
            v.own.close();
            v.valid = false;
        }
        for (Surface a : atlases.values()) a.close();
        if (views.isEmpty()) atlases.clear();
        if (actors != null) actors.close();
        actors = null;
        actorsFailed = false;
        failed = false;
    }
}
