package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.TerrainLayers;
import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.lwjgl.opengl.GL32C.*;

/**
 * 地形分层换着色器：原版 {@code renderSectionLayer} 绑程序之前换成脚本的 {@code BLOCK} 格式程序，原版的区块网格、视锥、排序、图集、
 * ChunkOffset、光照纹理、雾和矩阵照用。声明了输出的层在这一层画的时候另绑一个帧缓冲：0 号是当前画面颜色，深度是当前画面深度，
 * 1 号起是脚本的输出目标（每帧第一次写时清零），层画完换回原来的帧缓冲。后处理通道用 {@code terrain:<名字>} 读这些目标。
 * 只在原版区块渲染器下生效：Sodium / Embeddium（Iris 依赖 Sodium）替换了这一层，Iris 光影包开着时也让出。
 */
public final class TerrainPasses {
    private static final Logger LOGGER = LogUtils.getLogger();

    public static final class Pass implements RenderHooks.Binding {
        final TerrainLayers.Layer layer;
        final ResourceLocation shader;
        final List<TerrainLayers.Output> outputs;
        final Map<String, Supplier<float[]>> uniforms;
        final List<TerrainLayers.AtlasInput> atlas;
        final boolean depthWrite;
        final Class<?> owner = ScriptOwner.caller();
        boolean closed;

        Pass(TerrainLayers.Layer layer, ResourceLocation shader, List<TerrainLayers.Output> outputs, Map<String, Supplier<float[]>> uniforms,
             List<TerrainLayers.AtlasInput> atlas, boolean depthWrite) {
            this.atlas = atlas;
            this.depthWrite = depthWrite;
            this.layer = layer;
            this.shader = shader;
            this.outputs = outputs;
            this.uniforms = uniforms;
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            var next = new ArrayList<>(passes);
            next.remove(this);
            passes = List.copyOf(next);
        }
    }

    static final class Target {
        int texture, w, h, cleared = -1;
        TerrainLayers.Format format;
    }

    private static List<Pass> passes = List.of();
    private static final Map<String, Target> targets = new HashMap<>();
    private static int frame, mrtFbo, previousFbo = -1, attached, maxBuffers;
    private static boolean blendWasOn, depthMaskWas, depthChanged;
    private static Boolean perTarget;
    @Nullable private static Pass current;

    private TerrainPasses() {}

    @Nullable
    public static String unavailable() {
        return RenderCapabilities.first(com.gaodynasty.gdynworld.api.render.RenderSupport.Feature.TERRAIN_LAYERS);
    }

    /** OpenGL 4.0 或 ARB_draw_buffers_blend：逐目标的混合函数和方程。只在渲染线程第一次问时查。 */
    public static boolean perTargetBlend() {
        if (perTarget == null) {
            if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) return false;
            var caps = org.lwjgl.opengl.GL.getCapabilities();
            perTarget = caps.OpenGL40 || caps.GL_ARB_draw_buffers_blend;
        }
        return perTarget;
    }

    public static Pass add(TerrainLayers.Layer layer, ResourceLocation shader, List<TerrainLayers.Output> outputs,
                           Map<String, Supplier<float[]>> uniforms, List<TerrainLayers.AtlasInput> atlas, boolean depthWrite) {
        var pass = new Pass(layer, shader, List.copyOf(outputs), Map.copyOf(uniforms), List.copyOf(atlas), depthWrite);
        var next = new ArrayList<>(passes);
        next.add(pass);
        passes = List.copyOf(next);
        return pass;
    }

    public static boolean active() {
        return !passes.isEmpty();
    }

    /** 有没有半透明层的通道要读不透明深度（不透明边界时决定拷不拷）。 */
    static boolean wantsOpaqueDepth() {
        for (Pass p : passes) {
            if (!p.closed && (p.layer == TerrainLayers.Layer.TRANSLUCENT || p.layer == TerrainLayers.Layer.TRIPWIRE)
                    && ShaderFx.needsOpaqueDepth(p.shader)) return true;
        }
        return false;
    }

    // ---- 渲染线程挂点（LevelRendererMixin） ----

    public static void frameBegin() {
        frame++;
        ObjectPasses.frameBegin();
    }

    /** 每帧结束（含异常）：还绑着就换回去。 */
    public static void frameEnd() {
        ObjectPasses.frameEnd();
        if (previousFbo >= 0) restore();
        restoreDepth();
        current = null;
    }

    /**
     * 物体身上的方块（自己的网格、自己的姿态）用这一层的地形通道画：着色器要声明 {@code uniform mat4 BodyMat;}（网格坐标 → 相对相机，区块是单位阵），
     * 没声明就返回 null，照原版画。返回后先 {@link #beginDraw}，画完 {@link #endDraw}。
     */
    @Nullable
    public static ShaderInstance chooseBody(RenderType type) {
        ShaderInstance s = choose(type, null);
        if (s == null || s.getUniform("BodyMat") != null) return s;
        current = null;
        return null;
    }

    public static ShaderInstance choose(RenderType type, ShaderInstance original) {
        current = null;
        Pass pass = passFor(type);
        if (pass == null) return original;
        ShaderInstance s = ShaderFx.blockShader(pass.shader);
        if (s == null || !prepare(pass, s, pass.layer)) return original;
        current = pass;
        return s;
    }

    /**
     * Sodium 后端：这一层有脚本通道就返回准备好 uniform 的 Sodium 版程序（同一份着色器加前置代码），没有返回 null。
     * 之后照原版路径的顺序：程序绑好后 {@link #beginDraw}，画完 {@link #endDraw}。
     */
    @Nullable
    public static ShaderInstance sodiumChoose(RenderType type) {
        current = null;
        Pass pass = passFor(type);
        if (pass == null) return null;
        ShaderInstance s = ShaderFx.sodiumBlockShader(pass.shader);
        if (s == null || !prepare(pass, s, pass.layer)) return null;
        current = pass;
        return s;
    }

    private static final ResourceLocation FAR = ResourceLocation.fromNamespaceAndPath("gdynworld", "far");

    /** 远景也写进这两张图，见 {@link TerrainLayers#far}。 */
    public static Pass addFar(TerrainLayers.Output normal, TerrainLayers.Output light) {
        return add(null, FAR, List.of(normal, light), Map.of(), List.of(), true);
    }

    /** 远景画之前（程序已经绑好）：有光影要它的底色就换到多输出，返回 true，画完 {@link #endDraw}。 */
    public static boolean beginFar() {
        current = null;
        if (passes.isEmpty() || unavailable() != null) return false;
        for (Pass p : passes) if (p.layer == null && !p.closed) current = p;
        if (current == null) return false;
        beginDraw();
        if (previousFbo >= 0) return true;
        endDraw();
        return false;
    }

    @Nullable
    private static Pass passFor(RenderType type) {
        if (passes.isEmpty() || ZoomPass.active() || unavailable() != null) return null;   // 和 unavailable() 同一套规则（含自定义渲染总开关）
        TerrainLayers.Layer layer = layerOf(type);
        if (layer == null) return null;
        Pass pass = null;
        for (Pass p : passes) if (p.layer == layer && !p.closed) pass = p;   // 后登记的生效
        return pass;
    }

    private static boolean prepare(Pass pass, ShaderInstance s, TerrainLayers.Layer layer) {
        for (var e : pass.uniforms.entrySet()) {
            float[] v;
            try {
                v = e.getValue().get();
            } catch (Throwable t) {
                LOGGER.error("Terrain pass uniform {} failed; pass removed", e.getKey(), t);
                pass.close();
                return false;
            }
            var u = s.getUniform(e.getKey());
            if (u == null || v == null) continue;
            switch (v.length) {
                case 1 -> u.set(v[0]);
                case 2 -> u.set(v[0], v[1]);
                case 3 -> u.set(v[0], v[1], v[2]);
                case 4 -> u.set(v[0], v[1], v[2], v[3]);
                default -> u.set(v);
            }
        }
        for (var in : pass.atlas) {
            int texture = switch (in.kind()) {
                case RECTS -> TerrainAtlas.rects();
                case MATERIAL -> TerrainAtlas.material();
                case FRAMES -> TerrainAtlas.frames();
                case DATA -> TerrainAtlas.data(in.suffix(), in.fallback());
            };
            s.setSampler(in.sampler(), texture);
        }
        if (ShaderFx.needsOpaqueDepth(pass.shader)) {
            int opaque = layer == TerrainLayers.Layer.TRANSLUCENT || layer == TerrainLayers.Layer.TRIPWIRE ? DepthCopy.OPAQUE.texture() : 0;
            s.setSampler("OpaqueDepthSampler", opaque != 0 ? opaque : DepthCopy.far());
        }
        SkyInputs.bind(s);
        ViewPasses.bind(s);
        GpuRes.bind(s);
        RenderFrame.bindHistory(s);   // 上一帧矩阵（PrevViewProjMat、PrevCameraDelta、FrameJitter），地形算速度用
        return true;
    }

    /** 程序 apply 之后、画区块之前。 */
    public static void beginDraw() {
        Pass pass = current;
        if (pass == null) return;
        if (!pass.depthWrite) {
            depthMaskWas = org.lwjgl.opengl.GL11C.glGetBoolean(GL_DEPTH_WRITEMASK);
            depthChanged = true;
            com.mojang.blaze3d.systems.RenderSystem.depthMask(false);
        }
        if (pass.outputs.isEmpty()) return;
        int fb = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        if (fb == 0) return;
        int color = attachment(GL_COLOR_ATTACHMENT0), depth = attachment(GL_DEPTH_ATTACHMENT);
        if (color == 0 || depth == 0) return;
        boolean stencil = attachment(GL_STENCIL_ATTACHMENT) == depth;
        var main = Minecraft.getInstance().getMainRenderTarget();
        int w = main.width, h = main.height;
        if (maxBuffers == 0) maxBuffers = glGetInteger(GL_MAX_DRAW_BUFFERS);
        int count = Math.min(pass.outputs.size(), maxBuffers - 1);
        int texture = glGetInteger(GL_TEXTURE_BINDING_2D);
        int[] buffers = new int[count + 1];
        try {
            if (mrtFbo == 0) mrtFbo = glGenFramebuffers();
            previousFbo = fb;
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, mrtFbo);
            glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_TEXTURE_2D, 0, 0);
            glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, 0, 0);
            glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color, 0);
            glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, stencil ? GL_DEPTH_STENCIL_ATTACHMENT : GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depth, 0);
            buffers[0] = GL_COLOR_ATTACHMENT0;
            for (int i = 0; i < count; i++) {
                var out = pass.outputs.get(i);
                Target t = target(out.name(), out.format(), w, h);
                glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT1 + i, GL_TEXTURE_2D, t.texture, 0);
                buffers[i + 1] = GL_COLOR_ATTACHMENT1 + i;
            }
            for (int i = count; i < attached; i++) {
                glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT1 + i, GL_TEXTURE_2D, 0, 0);
            }
            attached = count;
            glDrawBuffers(buffers);
            int status = glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER);
            if (status != GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("framebuffer status 0x" + Integer.toHexString(status));
            clearOnce(pass.outputs, 1, count, "");
            blendWasOn = glIsEnabled(GL_BLEND);
            applyBlend(pass.outputs, 1, count);
        } catch (RuntimeException error) {
            LOGGER.error("Terrain pass outputs unavailable; outputs of this pass are dropped", error);
            restore();
            pass.close();
        } finally {
            glBindTexture(GL_TEXTURE_2D, texture);
        }
    }

    /** 区块画完、程序 clear 之前。 */
    public static void endDraw() {
        if (previousFbo >= 0) restore();
        restoreDepth();
        current = null;
    }

    private static void restore() {
        resetBlend(1, attached, blendWasOn);
        blendWasOn = false;
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, previousFbo);
        previousFbo = -1;
    }

    private static void restoreDepth() {
        if (!depthChanged) return;
        depthChanged = false;
        com.mojang.blaze3d.systems.RenderSystem.depthMask(depthMaskWas);
    }

    /** 第 first 号起 count 个输出：这一帧第一次写时清成各自的清除值。key 前缀用来区分地形和对象的目标。 */
    static void clearOnce(List<TerrainLayers.Output> outputs, int first, int count, String prefix) {
        for (int i = 0; i < count; i++) {
            var out = outputs.get(i);
            Target t = targets.get(prefix + out.name());
            if (t == null || t.cleared == frame) continue;
            t.cleared = frame;
            float[] c = out.clear();
            if (t.format.integer()) glClearBufferuiv(GL_COLOR, first + i, new int[] {(int) c[0], (int) c[1], (int) c[2], (int) c[3]});
            else glClearBufferfv(GL_COLOR, first + i, c);
        }
    }

    // 上下文不到 4.0、只有扩展时，4.0 的函数指针是空的，调了整个进程会退出
    private static boolean core40() {
        return org.lwjgl.opengl.GL.getCapabilities().OpenGL40;
    }

    private static void blendEquationSeparatei(int i, int rgb, int a) {
        if (core40()) org.lwjgl.opengl.GL40C.glBlendEquationSeparatei(i, rgb, a);
        else org.lwjgl.opengl.ARBDrawBuffersBlend.glBlendEquationSeparateiARB(i, rgb, a);
    }

    private static void blendEquationi(int i, int mode) {
        blendEquationSeparatei(i, mode, mode);
    }

    private static void blendFuncSeparatei(int i, int srcRgb, int dstRgb, int srcA, int dstA) {
        if (core40()) org.lwjgl.opengl.GL40C.glBlendFuncSeparatei(i, srcRgb, dstRgb, srcA, dstA);
        else org.lwjgl.opengl.ARBDrawBuffersBlend.glBlendFuncSeparateiARB(i, srcRgb, dstRgb, srcA, dstA);
    }

    private static void blendFunci(int i, int src, int dst) {
        blendFuncSeparatei(i, src, dst, src, dst);
    }

    /** 按输出声明设第 first 号起 count 个绘制缓冲的混合（REPLACE 或不支持逐目标混合时关掉）。 */
    static void applyBlend(List<TerrainLayers.Output> outputs, int first, int count) {
        boolean custom = perTargetBlend();
        for (int k = 0; k < count; k++) {
            int i = first + k;
            var blend = outputs.get(k).blend();
            if (blend == TerrainLayers.Blend.REPLACE || !custom) {
                glDisablei(GL_BLEND, i);   // 数据输出默认不混合
                continue;
            }
            glEnablei(GL_BLEND, i);
            switch (blend) {
                case ALPHA -> {
                    blendEquationi(i, GL_FUNC_ADD);
                    blendFuncSeparatei(i, GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
                }
                case ADD -> {
                    blendEquationi(i, GL_FUNC_ADD);
                    blendFunci(i, GL_ONE, GL_ONE);
                }
                case MIN -> blendEquationi(i, GL_MIN);
                case MAX -> blendEquationi(i, GL_MAX);
                default -> {}
            }
        }
    }

    /** 绘制缓冲的混合状态是整个上下文的：把第 first 号起 count 个对齐全局那份（原版状态缓存只管全局）。 */
    static void resetBlend(int first, int count, boolean enabled) {
        if (count <= 0) return;
        if (perTargetBlend()) {
            int srcRgb = glGetInteger(GL_BLEND_SRC_RGB), dstRgb = glGetInteger(GL_BLEND_DST_RGB);
            int srcA = glGetInteger(GL_BLEND_SRC_ALPHA), dstA = glGetInteger(GL_BLEND_DST_ALPHA);
            int eqRgb = glGetInteger(GL_BLEND_EQUATION_RGB), eqA = glGetInteger(GL_BLEND_EQUATION_ALPHA);
            for (int i = first; i < first + count; i++) {
                blendFuncSeparatei(i, srcRgb, dstRgb, srcA, dstA);
                blendEquationSeparatei(i, eqRgb, eqA);
            }
        }
        for (int i = first; i < first + count; i++) {
            if (enabled) glEnablei(GL_BLEND, i);
            else glDisablei(GL_BLEND, i);
        }
    }

    static int attachment(int point) {
        if (glGetFramebufferAttachmentParameteri(GL_DRAW_FRAMEBUFFER, point, GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) != GL_TEXTURE) return 0;
        return glGetFramebufferAttachmentParameteri(GL_DRAW_FRAMEBUFFER, point, GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
    }

    /** 目标池（地形和对象通道共用；对象的键带 {@code object:} 前缀）。 */
    static Target target(String key, TerrainLayers.Format f, int w, int h) {
        Target t = targets.computeIfAbsent(key, k -> new Target());
        if (t.texture != 0 && t.w == w && t.h == h && t.format == f) return t;
        if (t.texture != 0) glDeleteTextures(t.texture);
        int unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
        t.texture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, t.texture);
        glTexImage2D(GL_TEXTURE_2D, 0, glFormat(f), w, h, 0, f.integer() ? GL_RED_INTEGER : GL_RGBA,
                f.integer() ? GL_UNSIGNED_INT : GL_FLOAT, 0L);
        int filter = f.integer() ? GL_NEAREST : GL_LINEAR;
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
        t.w = w;
        t.h = h;
        t.format = f;
        t.cleared = -1;
        return t;
    }

    /** 后处理读 {@code terrain:<名字>}：这一帧写过才给，否则 -1。 */
    public static int output(String name) {
        Target t = targets.get(name);
        return t == null || t.cleared != frame ? -1 : t.texture;
    }

    /** 显存估算（性能面板用）。 */
    public static long bytes() {
        long total = 0;
        for (Target t : targets.values()) total += (long) t.w * t.h * t.format.bytes();
        return total + TerrainAtlas.bytes();
    }

    @Nullable
    private static TerrainLayers.Layer layerOf(RenderType type) {
        if (type == RenderType.solid()) return TerrainLayers.Layer.SOLID;
        if (type == RenderType.cutoutMipped()) return TerrainLayers.Layer.CUTOUT_MIPPED;
        if (type == RenderType.cutout()) return TerrainLayers.Layer.CUTOUT;
        if (type == RenderType.translucent()) return TerrainLayers.Layer.TRANSLUCENT;
        if (type == RenderType.tripwire()) return TerrainLayers.Layer.TRIPWIRE;
        return null;
    }

    public static void clear() {
        for (Pass p : passes) p.closed = true;
        passes = List.of();
        release();
    }

    public static void purge(Predicate<Class<?>> stale) {
        for (Pass p : passes) if (ScriptOwner.stale(stale, p.owner)) p.close();
        if (passes.isEmpty()) release();
    }

    /** 地形和对象通道都没了才放掉目标池（渲染线程）。 */
    static void release() {
        if (!passes.isEmpty() || ObjectPasses.active()) return;
        if (targets.isEmpty() && mrtFbo == 0) return;
        if (!com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) {
            com.mojang.blaze3d.systems.RenderSystem.recordRenderCall(TerrainPasses::release);
            return;
        }
        for (Target t : targets.values()) if (t.texture != 0) glDeleteTextures(t.texture);
        targets.clear();
        if (mrtFbo != 0) glDeleteFramebuffers(mrtFbo);
        mrtFbo = 0;
        attached = 0;
        TerrainAtlas.release();
    }

    /** 执行层：公共格式到 OpenGL 内部格式（换后端只改这里）。 */
    static int glFormat(TerrainLayers.Format f) {
        return switch (f) {
            case RGBA8 -> GL_RGBA8;
            case RGBA16F -> GL_RGBA16F;
            case RG16F -> GL_RG16F;
            case R16F -> GL_R16F;
            case R32F -> GL_R32F;
            case R16UI -> GL_R16UI;
            case R32UI -> GL_R32UI;
            case RGBA16UI -> GL_RGBA16UI;
        };
    }
}
