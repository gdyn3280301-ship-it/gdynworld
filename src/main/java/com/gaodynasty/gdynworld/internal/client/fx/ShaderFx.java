package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 客户端：脚本着色器效果（{@link Shaders} / {@code ClientShaders}）。每个效果是一块四边形，用资源 ID 指定的核心着色器画。
 * <ul>
 *   <li>着色器第一次用时加载（{@code POSITION_TEX_COLOR}），缓存；资源重载时全部关掉重来；加载失败的记一次日志，之后不再试。</li>
 *   <li>{@code server:} 开头的是服务端发来的源码（{@link com.gaodynasty.gdynworld.internal.fx.ShaderSync}）：收到就在渲染线程热编译，
 *       成功替换旧版，失败保留旧版、记日志并提示 OP。程序名带版本号，新旧两版能同时存在，编好了才放掉旧的。</li>
 *   <li>每帧只画看得见的：超过 {@link Shaders#RANGE} 格、不在视野里的跳过，最多 {@value #MAX_DRAWN} 个（近的优先）。
 *       名额和距离边界都带滞回：上一帧画了的要被明显更近的挤掉才让出来，不会在名额边上、距离边上一帧有一帧没（远处弹幕闪）。
 *       画的时候从远到近，半透明叠在一起的顺序稳定。</li>
 *   <li>地面和公告板在粒子之后画（深度测试开、不写深度、双面），屏幕效果画在 HUD 底下。</li>
 *   <li><b>扭曲</b>：着色器声明了 {@code uniform sampler2D SceneSampler;} 的，画之前把当前画面拷一份给它（每帧最多拷一次，没有扭曲效果就不拷），
 *       着色器按 {@code gl_FragCoord.xy / ScreenSize} 加偏移读背后的画面，就能做热浪、折射、冲击波扭曲、整屏扭曲。</li>
 * </ul>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ShaderFx {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_DRAWN = 160;
    /** 上一帧画了的（句柄）：滞回用。 */
    /** 上一帧画了的（句柄）；和 {@link #SHOWN_NEXT} 每帧交换，不新建。 */
    private static it.unimi.dsi.fastutil.longs.LongOpenHashSet shown = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private static it.unimi.dsi.fastutil.longs.LongOpenHashSet SHOWN_NEXT = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    /** 每帧复用的缓冲（只在渲染线程用）。 */
    private static final List<Instance> DRAWN = new ArrayList<>();
    private static final List<Vec3> CENTERS = new ArrayList<>(), ENDS = new ArrayList<>();
    private static int[] order = new int[64];
    private static double[] keys = new double[64];
    /** 上一帧画了的：比较时距离平方乘这个（约等于近 20%），距离边界放宽到 1.15 倍。 */
    private static final double KEEP = 0.64, KEEP_RANGE = 1.15 * 1.15;
    private static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script_shaders");

    private record Instance(long handle, ResourceLocation shader, Shaders.Shape shape, float size, float y, int ticks, int color,
                            float[] params, Vec3 pos, int entity, Vec3 pos2, int entity2, long start,
                            float height, float top, Map<String, String> textures, Map<String, float[]> uniforms,
                            @Nullable com.gaodynasty.gdynworld.api.script.client.Mesh mesh, float reach) {}

    private static final List<Instance> ACTIVE = new ArrayList<>();
    private static final Map<ResourceLocation, ShaderInstance> CACHE = new HashMap<>();
    private static final Set<ResourceLocation> FAILED = new HashSet<>();
    /** 要当前画面的着色器（声明了 SceneSampler）。 */
    private static final Set<ResourceLocation> NEEDS_SCENE = new HashSet<>();
    /** 当前画面的拷贝（扭曲用），和这一帧拷过没有。 */
    @Nullable
    private static com.mojang.blaze3d.pipeline.TextureTarget scene;
    private static long sceneFrame = -1;
    private static final String SCENE = "SceneSampler";
    /** 要深度的着色器（声明了 DepthSampler）和深度的拷贝。 */
    private static final Set<ResourceLocation> NEEDS_DEPTH = new HashSet<>();
    private static final String DEPTH = "DepthSampler";
    @Nullable
    private static com.mojang.blaze3d.pipeline.TextureTarget depth;
    private static long depthFrame = -1;

    /** 把主画面的深度拷出来（这一帧拷过就不再拷）。 */
    private static void copyDepth() {
        Minecraft mc = Minecraft.getInstance();
        long frame = mc.getFrameTimeNs();
        if (frame == depthFrame && depth != null) {
            return;
        }
        depthFrame = frame;
        var main = mc.getMainRenderTarget();
        if (depth == null) {
            depth = new com.mojang.blaze3d.pipeline.TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
        } else if (depth.width != main.width || depth.height != main.height) {
            depth.resize(main.width, main.height, Minecraft.ON_OSX);
        }
        depth.copyDepthFrom(main);
        main.bindWrite(false);
    }

    // ---- 每帧的公共 uniform（世界阶段算一次，屏幕效果也用这一份） ----

    private static final Matrix4f INV_PROJ = new Matrix4f(), INV_VIEW = new Matrix4f();
    private static Vec3 frameCam = Vec3.ZERO;
    private static final Vector3f SUN = new Vector3f(0, 1, 0);

    private static void captureFrame(Matrix4f proj, Matrix4f view, Vec3 cam, float partial) {
        proj.invert(INV_PROJ);
        view.invert(INV_VIEW);
        frameCam = cam;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            double t = mc.level.getTimeOfDay(partial) * Math.PI * 2;   // 原版天空：先绕 Y 转 -90°，再绕 X 转太阳角
            SUN.set((float) -Math.sin(t), (float) Math.cos(t), 0);
        }
    }

    /** 把主画面拷到 scene（这一帧拷过就不再拷）。 */
    private static void copyScene(boolean force) {
        Minecraft mc = Minecraft.getInstance();
        long frame = mc.getFrameTimeNs();
        if (!force && frame == sceneFrame && scene != null) {
            return;
        }
        sceneFrame = frame;
        var main = mc.getMainRenderTarget();
        if (scene == null) {
            scene = new com.mojang.blaze3d.pipeline.TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        } else if (scene.width != main.width || scene.height != main.height) {
            scene.resize(main.width, main.height, Minecraft.ON_OSX);
        }
        com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER, scene.frameBufferId);
        com.mojang.blaze3d.platform.GlStateManager._glBlitFrameBuffer(0, 0, main.width, main.height, 0, 0, scene.width, scene.height,
                org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT, org.lwjgl.opengl.GL11.GL_NEAREST);
        main.bindWrite(false);
    }

    /** 资源包里的着色器：读 json 看要不要当前画面 / 深度。 */
    private static boolean jsonNeeds(ResourceLocation id, String what) {
        try {
            var res = Minecraft.getInstance().getResourceManager().getResource(
                    ResourceLocation.fromNamespaceAndPath(id.getNamespace(), "shaders/core/" + id.getPath() + ".json"));
            if (res.isPresent()) {
                try (var reader = res.get().openAsReader()) {
                    return reader.lines().anyMatch(l -> l.contains(what));
                }
            }
        } catch (Exception ignored) {
            // 读不到：按不需要
        }
        return false;
    }

    private ShaderFx() {}

    // ---- 服务端发来的源码：热编译 ----

    private static final Map<String, com.gaodynasty.gdynworld.internal.fx.ShaderSync.Source> SOURCES = new HashMap<>();
    /** 每个服务端着色器编过几次（程序名带上它，新旧两版不冲突）。 */
    private static final Map<String, Integer> VERSIONS = new HashMap<>();
    private static final java.util.regex.Pattern UNIFORM =
            java.util.regex.Pattern.compile("uniform\\s+(float|vec2|vec3|vec4|mat4|int)\\s+(\\w+)\\s*;");
    private static final java.util.regex.Pattern SAMPLER = java.util.regex.Pattern.compile("uniform\\s+sampler2D\\s+(\\w+)\\s*;");

    /** 收到服务端的一份源码：存下来，马上编（删掉的就关掉）。 */
    public static void receive(com.gaodynasty.gdynworld.internal.fx.ShaderSync.Source src) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(com.gaodynasty.gdynworld.internal.fx.ShaderSync.NAMESPACE, src.name());
        if (src.removed()) {
            SOURCES.remove(src.name());
            RenderSystem.recordRenderCall(() -> {
                ShaderInstance old = CACHE.remove(id);
                if (old != null) {
                    old.close();
                }
                FAILED.remove(id);
            });
            return;
        }
        SOURCES.put(src.name(), src);
        RenderSystem.recordRenderCall(() -> {
            if (MODEL_CACHE.containsKey(id) || MODEL_FAILED.contains(id)) {
                compileServer(id, src, true);   // 当模型着色器用过：也热编译一遍
            }
            if (CACHE.containsKey(id) || FAILED.contains(id) || !MODEL_CACHE.containsKey(id)) {
                compileServer(id, src, false);
            }
        });
    }

    // ---- 模型着色器（实体顶点格式，ModelFx 用）----

    private static final Map<ResourceLocation, ShaderInstance> MODEL_CACHE = new HashMap<>();
    private static final Set<ResourceLocation> MODEL_FAILED = new HashSet<>();

    /** 模型着色器（{@code NEW_ENTITY} 格式）：资源包的按资源 ID 加载，服务端的用源码现场编。加载失败返回 null。 */
    @Nullable
    public static ShaderInstance modelShader(ResourceLocation id) {
        ShaderInstance s = MODEL_CACHE.get(id);
        if (s != null || MODEL_FAILED.contains(id)) {
            return s;
        }
        if (id.getNamespace().equals(com.gaodynasty.gdynworld.internal.fx.ShaderSync.NAMESPACE)) {
            var src = SOURCES.get(id.getPath());
            if (src != null) {
                compileServer(id, src, true);
            }
            return MODEL_CACHE.get(id);
        }
        try {
            s = new ShaderInstance(Minecraft.getInstance().getResourceManager(), id, DefaultVertexFormat.NEW_ENTITY);
            MODEL_CACHE.put(id, s);
        } catch (Exception e) {
            MODEL_FAILED.add(id);
            LOGGER.error("Model shader {} could not be loaded (expected assets/{}/shaders/core/{}.json)", id, id.getNamespace(), id.getPath(), e);
        }
        return s;
    }

    /** 热编译一份服务端着色器。成功替换旧版；失败留着旧版。 */
    private static void compileServer(ResourceLocation id, com.gaodynasty.gdynworld.internal.fx.ShaderSync.Source src, boolean model) {
        int version = VERSIONS.merge(src.name(), 1, Integer::sum);
        String program = src.name() + (model ? "__m" : "__v") + version;
        Map<ResourceLocation, ShaderInstance> cache = model ? MODEL_CACHE : CACHE;
        Set<ResourceLocation> failed = model ? MODEL_FAILED : FAILED;
        Minecraft mc = Minecraft.getInstance();
        var packs = mc.getResourceManager().listPacks().findFirst();
        if (packs.isEmpty()) {
            return;
        }
        String json = !src.json().isBlank() ? src.json() : generatedJson(src, program, model);
        net.minecraft.server.packs.resources.ResourceProvider provider = loc -> {
            if (loc.getNamespace().equals(com.gaodynasty.gdynworld.internal.fx.ShaderSync.NAMESPACE)) {
                String path = loc.getPath();
                String text = path.equals("shaders/core/" + program + ".json") ? json
                        : path.equals("shaders/core/" + program + ".fsh") ? src.fsh()
                        : path.equals("shaders/core/" + program + ".vsh") && !src.vsh().isBlank() ? src.vsh() : null;
                if (text == null) {
                    return java.util.Optional.empty();
                }
                byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                return java.util.Optional.of(new net.minecraft.server.packs.resources.Resource(packs.get(),
                        () -> new java.io.ByteArrayInputStream(bytes)));
            }
            return mc.getResourceManager().getResource(loc);   // 内置顶点着色器、#moj_import 走资源包
        };
        try {
            ShaderInstance fresh = new ShaderInstance(provider,
                    ResourceLocation.fromNamespaceAndPath(com.gaodynasty.gdynworld.internal.fx.ShaderSync.NAMESPACE, program),
                    model ? DefaultVertexFormat.NEW_ENTITY : DefaultVertexFormat.POSITION_TEX_COLOR);
            ShaderInstance old = cache.put(id, fresh);
            if (!model) {
                mark(NEEDS_SCENE, id, json.contains(SCENE));
                mark(NEEDS_DEPTH, id, json.contains(DEPTH));
            }
            if (old != null) {
                old.close();
            }
            failed.remove(id);
            LOGGER.info("Script shader {} compiled (version {}{})", id, version, model ? ", model" : "");
        } catch (Exception e) {
            LOGGER.error("Script shader {} failed to compile; keeping the previous version", id, e);
            if (mc.player != null && mc.player.hasPermissions(2)) {
                mc.player.displayClientMessage(net.minecraft.network.chat.Component.translatable("shader.gdynworld.compile_failed",
                        id.toString(), String.valueOf(e.getMessage())).withColor(0xFF6A5F), false);
            }
            if (!cache.containsKey(id)) {
                failed.add(id);   // 从来没编成过：先不画
            }
        }
    }

    /** 没写 json 时按源码里声明的 uniform 生成（顶点着色器不写就用内置的 gdynworld:fx_quad）。 */
    private static String generatedJson(com.gaodynasty.gdynworld.internal.fx.ShaderSync.Source src, String program, boolean model) {
        boolean ownVertex = !src.vsh().isBlank();
        Map<String, String> uniforms = new java.util.LinkedHashMap<>();
        if (!ownVertex) {
            uniforms.put("ModelViewMat", "mat4");
            uniforms.put("ProjMat", "mat4");
        }
        uniforms.putIfAbsent("ScreenSize", "vec2");
        for (String code : List.of(src.vsh(), src.fsh())) {
            var m = UNIFORM.matcher(code);
            while (m.find()) {
                uniforms.putIfAbsent(m.group(2), m.group(1));
            }
        }
        StringBuilder samplers = new StringBuilder(model && !ownVertex ? "{\"name\":\"Sampler2\"}" : "");   // 内置模型顶点着色器读光照
        for (String code : List.of(src.vsh(), src.fsh())) {
            var m = SAMPLER.matcher(code);
            while (m.find()) {
                if (samplers.indexOf("\"" + m.group(1) + "\"") < 0) {
                    samplers.append(samplers.length() > 0 ? "," : "").append("{\"name\":\"").append(m.group(1)).append("\"}");
                }
            }
        }
        StringBuilder u = new StringBuilder();
        for (var e : uniforms.entrySet()) {
            if (u.length() > 0) {
                u.append(",\n");
            }
            u.append(switch (e.getValue()) {
                case "mat4" -> "{\"name\":\"" + e.getKey() + "\",\"type\":\"matrix4x4\",\"count\":16,\"values\":[1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]}";
                case "int" -> "{\"name\":\"" + e.getKey() + "\",\"type\":\"int\",\"count\":1,\"values\":[0]}";
                default -> {
                    int n = switch (e.getValue()) { case "vec2" -> 2; case "vec3" -> 3; case "vec4" -> 4; default -> 1; };
                    yield "{\"name\":\"" + e.getKey() + "\",\"type\":\"float\",\"count\":" + n + ",\"values\":["
                            + String.join(",", java.util.Collections.nCopies(n, "0")) + "]}";
                }
            });
        }
        String ns = com.gaodynasty.gdynworld.internal.fx.ShaderSync.NAMESPACE;
        return "{\"blend\":{\"func\":\"add\",\"srcrgb\":\"srcalpha\",\"dstrgb\":\"1-srcalpha\"},"
                + "\"vertex\":\"" + (ownVertex ? ns + ":" + program : GdynWorld.MOD_ID + (model ? ":model_fx" : ":fx_quad")) + "\","
                + "\"fragment\":\"" + ns + ":" + program + "\","
                + (model ? "\"attributes\":[\"Position\",\"Color\",\"UV0\",\"UV1\",\"UV2\",\"Normal\"],"
                         : "\"attributes\":[\"Position\",\"UV0\",\"Color\"],")
                + "\"samplers\":[" + samplers + "],\"uniforms\":[" + u + "]}";
    }

    /** 放一个（服务端发来的句柄是负数，客户端脚本的是正数）。 */
    public static void play(long handle, ResourceLocation shader, Shaders.Look look, Vec3 pos, int entity) {
        play(handle, shader, look, pos, entity, pos, -1);
    }

    /** 同上，光束的另一头（点或者实体）。 */
    public static void play(long handle, ResourceLocation shader, Shaders.Look look, Vec3 pos, int entity, Vec3 pos2, int entity2) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            add(handle, shader, look, pos, entity, pos2, entity2, null, mc.level.getGameTime());
        }
    }

    /** 同上，从游戏刻 {@code start} 算起（预告：后来才收到的也按原来的进度画）。 */
    public static void playFrom(long handle, ResourceLocation shader, Shaders.Look look, Vec3 pos, int entity, Vec3 pos2, int entity2, long start) {
        add(handle, shader, look, pos, entity, pos2, entity2, null, start);
    }

    /** 客户端脚本的自定义网格（坐标相对锚点）。 */
    public static void playMesh(long handle, ResourceLocation shader, Shaders.Look look, com.gaodynasty.gdynworld.api.script.client.Mesh mesh,
                                Vec3 pos, int entity) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            add(handle, shader, look, pos, entity, pos, -1, mesh, mc.level.getGameTime());
        }
    }

    private static void add(long handle, ResourceLocation shader, Shaders.Look look, Vec3 pos, int entity, Vec3 pos2, int entity2,
                            @Nullable com.gaodynasty.gdynworld.api.script.client.Mesh mesh, long start) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        stop(handle);
        Shaders.Shape shape = mesh != null ? Shaders.Shape.SPHERE : Shaders.shapeOf(look);
        float size = Shaders.sizeOf(look), h = Shaders.heightOf(look);
        float reach = mesh != null ? meshReach(mesh) : switch (shape) {
            case CYLINDER -> Math.max(size, Math.max(Shaders.topOf(look), h));
            case TORUS -> size + Math.max(0, h);
            default -> size;
        };
        ACTIVE.add(new Instance(handle, shader, shape, size, Shaders.yOf(look), Shaders.ticksOf(look),
                Shaders.colorOf(look), Shaders.paramsOf(look).clone(), pos, entity, pos2, entity2, start,
                h, Shaders.topOf(look), Map.copyOf(Shaders.texturesOf(look)), Map.copyOf(Shaders.uniformsOf(look)), mesh, reach));
    }

    private static float meshReach(com.gaodynasty.gdynworld.api.script.client.Mesh mesh) {
        float[] d = mesh.raw();
        float r = 0;
        for (int k = 0; k < mesh.vertices(); k++) {
            r = Math.max(r, d[k * 6] * d[k * 6] + d[k * 6 + 1] * d[k * 6 + 1] + d[k * 6 + 2] * d[k * 6 + 2]);
        }
        return (float) Math.sqrt(r);
    }

    /** 3D 形状的网格（按参数缓存）。 */
    private static final Map<String, com.gaodynasty.gdynworld.api.script.client.Mesh> SHAPES = new java.util.LinkedHashMap<>(64, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, com.gaodynasty.gdynworld.api.script.client.Mesh> e) {
            return size() > 64;
        }
    };

    private static com.gaodynasty.gdynworld.api.script.client.Mesh shapeMesh(Instance i) {
        String key = i.shape + "/" + i.size + "/" + i.height + "/" + i.top;
        return SHAPES.computeIfAbsent(key, k -> switch (i.shape) {
            case SPHERE -> com.gaodynasty.gdynworld.api.script.client.Mesh.sphere(i.size, 32);
            case DOME -> com.gaodynasty.gdynworld.api.script.client.Mesh.dome(i.size, 32);
            case CYLINDER -> com.gaodynasty.gdynworld.api.script.client.Mesh.cylinder(i.size, i.top >= 0 ? i.top : i.size, i.height > 0 ? i.height : i.size * 2, 48);
            case TORUS -> com.gaodynasty.gdynworld.api.script.client.Mesh.torus(i.size, i.height > 0 ? i.height : i.size * 0.2, 48);
            case RING -> com.gaodynasty.gdynworld.api.script.client.Mesh.ring(i.height >= 0 ? i.height : i.size * 0.8, i.size, 64);
            default -> new com.gaodynasty.gdynworld.api.script.client.Mesh();
        });
    }

    public static void stop(long handle) {
        ACTIVE.removeIf(i -> i.handle == handle);
    }

    /** 清掉所有客户端脚本创建的着色器（正句柄），保留服务端发来的（负句柄）。客户端脚本重载/卸载时调用。 */
    public static void clearClient() {
        ACTIVE.removeIf(i -> i.handle > 0);
    }

    @Nullable
    private static ShaderInstance shader(ResourceLocation id) {
        ShaderInstance s = CACHE.get(id);
        if (s != null || FAILED.contains(id)) {
            return s;
        }
        if (id.getNamespace().equals(com.gaodynasty.gdynworld.internal.fx.ShaderSync.NAMESPACE)) {
            var src = SOURCES.get(id.getPath());   // 服务端的：还没收到就先不画
            if (src != null) {
                compileServer(id, src, false);
            }
            return CACHE.get(id);
        }
        try {
            s = new ShaderInstance(Minecraft.getInstance().getResourceManager(), id, DefaultVertexFormat.POSITION_TEX_COLOR);
            CACHE.put(id, s);
            mark(NEEDS_SCENE, id, jsonNeeds(id, SCENE));
            mark(NEEDS_DEPTH, id, jsonNeeds(id, DEPTH));
        } catch (Exception e) {
            FAILED.add(id);
            LOGGER.error("Script shader {} could not be loaded (expected assets/{}/shaders/core/{}.json)", id, id.getNamespace(), id.getPath(), e);
        }
        return s;
    }

    private static void mark(Set<ResourceLocation> set, ResourceLocation id, boolean on) {
        if (on) {
            set.add(id);
        } else {
            set.remove(id);
        }
    }

    private static void clearCache() {
        CACHE.values().forEach(ShaderInstance::close);
        CACHE.clear();
        MODEL_CACHE.values().forEach(ShaderInstance::close);
        MODEL_CACHE.clear();
        MODEL_FAILED.clear();
        NEEDS_SCENE.clear();
        NEEDS_DEPTH.clear();
        SHAPES.clear();
        FAILED.clear();   // 服务端的源码还在，下次用时重新编
    }

    @SubscribeEvent
    static void onReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> RenderSystem.recordRenderCall(ShaderFx::clearCache));
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ACTIVE.clear();
        SOURCES.clear();   // 换服：上一个服的着色器不留
        RenderSystem.recordRenderCall(() -> {
            CACHE.entrySet().removeIf(e -> {
                if (e.getKey().getNamespace().equals(com.gaodynasty.gdynworld.internal.fx.ShaderSync.NAMESPACE)) {
                    e.getValue().close();
                    return true;
                }
                return false;
            });
        });
    }

    @SubscribeEvent
    static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(VanillaGuiLayers.CROSSHAIR, LAYER, ShaderFx::renderScreen);
    }

    /** 过期的、跟着的实体没了的去掉；返回这一帧的时间（秒）和进度要用的「现在」。 */
    private static double now(float partial) {
        Minecraft mc = Minecraft.getInstance();
        long gameTime = mc.level != null ? mc.level.getGameTime() : 0;
        ACTIVE.removeIf(i -> (i.ticks > 0 && gameTime - i.start >= i.ticks)
                || (i.entity >= 0 && gameTime - i.start > 20 && (mc.level == null || mc.level.getEntity(i.entity) == null))
                || (i.entity2 >= 0 && gameTime - i.start > 20 && (mc.level == null || mc.level.getEntity(i.entity2) == null)));   // 跟着的实体没了就停（刚放的给 1 秒：实体可能还没同步过来）
        return gameTime + partial;
    }

    private static boolean bind(Instance i, double now, Vec3 center) {
        double age = Math.max(0, now - i.start);
        return bindShader(i.shader, (float) (age / 20.0), i.ticks > 0 ? (float) Math.min(1.0, age / i.ticks) : 0.0F, i.params,
                center, i.textures, i.uniforms);
    }

    /** 绑一个着色器并设好所有 uniform、贴图。{@code center} 是锚点相对镜头的位置。 */
    private static boolean bindShader(ResourceLocation id, float time, float progress, float[] params, Vec3 center,
                                      Map<String, String> textures, Map<String, float[]> uniforms) {
        ShaderInstance s = shader(id);
        if (s == null) {
            return false;
        }
        s.safeGetUniform("Time").set(time);
        s.safeGetUniform("Progress").set(progress);
        s.safeGetUniform("Params").set(params[0], params[1], params[2], params[3]);
        s.safeGetUniform("Center").set((float) center.x, (float) center.y, (float) center.z);
        s.safeGetUniform("CameraPos").set((float) frameCam.x, (float) frameCam.y, (float) frameCam.z);
        s.safeGetUniform("SunDir").set(SUN.x, SUN.y, SUN.z);
        s.safeGetUniform("InvProjMat").set(INV_PROJ);
        s.safeGetUniform("InvViewMat").set(INV_VIEW);
        if (NEEDS_SCENE.contains(id)) {
            copyScene(false);   // 扭曲：给它当前画面（这一帧只拷一次）
            s.setSampler(SCENE, scene.getColorTextureId());
        }
        if (NEEDS_DEPTH.contains(id)) {
            copyDepth();
            s.setSampler(DEPTH, depth.getDepthTextureId());
        }
        for (var e : textures.entrySet()) {
            ResourceLocation tex = com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.texture(e.getValue());
            if (tex == null) {
                return false;   // 外置贴图还没下好：这一帧先不画
            }
            s.setSampler(e.getKey(), Minecraft.getInstance().getTextureManager().getTexture(tex).getId());
        }
        for (var e : uniforms.entrySet()) {
            var u = s.getUniform(e.getKey());
            if (u != null) {
                float[] v = e.getValue();
                switch (v.length) {
                    case 1 -> u.set(v[0]);
                    case 2 -> u.set(v[0], v[1]);
                    case 3 -> u.set(v[0], v[1], v[2]);
                    case 4 -> u.set(v[0], v[1], v[2], v[3]);
                    default -> u.set(v);
                }
            }
        }
        RenderSystem.setShader(() -> s);
        return true;
    }

    /**
     * 客户端脚本在渲染阶段里现画一块网格（不登记、不排序，这一帧画完就没了）：{@code origin} 是网格原点的世界坐标。
     * 时间 {@code Time} 是游戏时间（秒），{@code Progress} 是 0。
     */
    public static void drawNow(ResourceLocation id, Shaders.Look look, com.gaodynasty.gdynworld.api.script.client.Mesh mesh, Vec3 origin,
                               Vec3 cam, Matrix4f pose, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mesh.vertices() < 3 || mc.level == null || pack() && NEEDS_SCENE.contains(id)) {
            return;
        }
        Vec3 c = origin.add(0, Shaders.yOf(look), 0).subtract(cam);
        if (!bindShader(id, (float) ((mc.level.getGameTime() + partial) / 20.0), 0, Shaders.paramsOf(look), c,
                Shaders.texturesOf(look), Shaders.uniformsOf(look))) {
            return;
        }
        var mv = RenderSystem.getModelViewStack();
        mv.pushMatrix();
        mv.mul(pose);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try {
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            emit(b, mesh, (float) c.x, (float) c.y, (float) c.z, Shaders.colorOf(look));
            MeshData data = b.build();
            if (data != null) {
                BufferUploader.drawWithShader(data);
            }
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            mv.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** 网格顶点（加上偏移；顶点颜色乘上整体颜色）。 */
    private static void emit(BufferBuilder b, com.gaodynasty.gdynworld.api.script.client.Mesh mesh, float ox, float oy, float oz, int tint) {
        float[] d = mesh.raw();
        int n = mesh.vertices() / 3 * 3;
        boolean plain = tint == 0xFFFFFFFF;
        for (int k = 0; k < n; k++) {
            int o = k * 6;
            int c = Float.floatToRawIntBits(d[o + 5]);
            if (!plain) {
                c = mul(c, tint);
            }
            b.addVertex(d[o] + ox, d[o + 1] + oy, d[o + 2] + oz).setUv(d[o + 3], d[o + 4]).setColor(c);
        }
    }

    private static int mul(int a, int b) {
        int r = 0;
        for (int sh = 0; sh < 32; sh += 8) {
            int x = (a >>> sh) & 0xFF, y = (b >>> sh) & 0xFF;
            r |= ((x * y + 127) / 255) << sh;
        }
        return r;
    }

    private static boolean pack() {
        return com.gaodynasty.gdynworld.internal.client.RenderMode.shaderPack();
    }

    /** 世界阶段开始时记下矩阵（屏幕效果、着色器里的 InvProjMat / InvViewMat 用）。 */
    @SubscribeEvent
    static void onCapture(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            Matrix4f view = new Matrix4f(RenderSystem.getModelViewMatrix());
            if (event.getPoseStack() != null) {
                view.mul(event.getPoseStack().last().pose());
            }
            captureFrame(event.getProjectionMatrix(), view, event.getCamera().getPosition(),
                    event.getPartialTick().getGameTimeDeltaPartialTick(false));
        }
    }

    @SubscribeEvent
    static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || ACTIVE.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double now = now(partial);
        Vec3 cam = event.getCamera().getPosition();
        // 看得见的、近的优先，最多 MAX_DRAWN 个
        List<Instance> drawn = DRAWN;
        List<Vec3> centers = CENTERS;
        List<Vec3> ends = ENDS;
        drawn.clear();
        centers.clear();
        ends.clear();
        boolean pack = com.gaodynasty.gdynworld.internal.client.RenderMode.shaderPack();
        for (Instance i : ACTIVE) {
            if (i.shape == Shaders.Shape.SCREEN || pack && NEEDS_SCENE.contains(i.shader)) {
                continue;   // 开着光影时画面不在原版的帧缓冲里，拷不到：要拷画面的扭曲效果不画，其余照画
            }
            Vec3 c = i.pos;
            if (i.entity >= 0 && mc.level != null) {
                Entity e = mc.level.getEntity(i.entity);
                if (e != null) {
                    c = e.getPosition(partial);
                }
            }
            c = c.add(0, i.y, 0);
            Vec3 end = c;
            if (i.shape == Shaders.Shape.BEAM) {
                end = i.pos2;
                if (i.entity2 >= 0 && mc.level != null && mc.level.getEntity(i.entity2) instanceof Entity e2) {
                    end = e2.getPosition(partial);
                }
                end = end.add(0, i.y, 0);
            }
            AABB box = new AABB(c, end).inflate(i.reach);
            double range = (double) Shaders.RANGE * Shaders.RANGE * (shown.contains(i.handle()) ? KEEP_RANGE : 1.0);
            if (box.getCenter().distanceToSqr(cam) > range || !event.getFrustum().isVisible(box)) {
                continue;
            }
            drawn.add(i);
            centers.add(c);
            ends.add(end);
        }
        if (drawn.isEmpty()) {
            shown.clear();
            return;
        }
        int n = drawn.size();
        if (order.length < n) {
            order = new int[Math.max(n, order.length * 2)];
            keys = new double[order.length];
        }
        int[] order = ShaderFx.order;
        double[] key = keys;
        for (int k = 0; k < n; k++) {
            order[k] = k;
            key[k] = centers.get(k).distanceToSqr(cam) * (shown.contains(drawn.get(k).handle()) ? KEEP : 1.0);
        }
        it.unimi.dsi.fastutil.ints.IntArrays.quickSort(order, 0, n, (a, b) -> Double.compare(key[a], key[b]));   // 选名额：近的优先，上一帧画了的占便宜
        int count = Math.min(MAX_DRAWN, n);
        SHOWN_NEXT.clear();
        for (int k = 0; k < count; k++) {
            SHOWN_NEXT.add(drawn.get(order[k]).handle());
        }
        var swap = shown;
        shown = SHOWN_NEXT;
        SHOWN_NEXT = swap;
        for (int k = 0; k < count; k++) {
            key[order[k]] = centers.get(order[k]).distanceToSqr(cam);   // 画的顺序按真实距离
        }
        it.unimi.dsi.fastutil.ints.IntArrays.quickSort(order, 0, count, (a, b) -> {
            int c = Double.compare(key[b], key[a]);   // 画：从远到近，同距离按句柄（顺序稳定）
            return c != 0 ? c : Long.compare(drawn.get(a).handle(), drawn.get(b).handle());
        });
        Matrix4f m = event.getPoseStack().last().pose();
        Vector3f left = event.getCamera().getLeftVector(), up = event.getCamera().getUpVector();
        var mv = RenderSystem.getModelViewStack();
        mv.pushMatrix();
        mv.mul(m);   // 顶点直接用相对镜头的世界坐标（fragPos 就是它），姿态矩阵并进模型视图
        RenderSystem.applyModelViewMatrix();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try {
            for (int k = 0; k < count; k++) {
                Instance i = drawn.get(order[k]);
                Vec3 c = centers.get(order[k]).subtract(cam);
                if (!bind(i, now, c)) {
                    continue;
                }
                float x = (float) c.x, y = (float) c.y, z = (float) c.z, r = i.size;
                if (i.mesh != null || i.shape.ordinal() >= Shaders.Shape.SPHERE.ordinal()) {
                    BufferBuilder t = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
                    emit(t, i.mesh != null ? i.mesh : shapeMesh(i), x, y + (i.shape == Shaders.Shape.RING ? 0.02F : 0), z, i.color);
                    MeshData tm = t.build();
                    if (tm != null) {
                        BufferUploader.drawWithShader(tm);
                    }
                    continue;
                }
                BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                if (i.shape == Shaders.Shape.BEAM) {
                    // 光束：两头之间一条带子，侧向 = 光束方向 × 看过去的方向（永远面向镜头）。uv.x 沿光束 0→1，uv.y 横跨 0→1
                    Vec3 e = ends.get(order[k]).subtract(cam);
                    Vec3 dir = e.subtract(c);
                    Vec3 view = c.add(e).scale(0.5);
                    Vec3 side = dir.cross(view);
                    if (side.lengthSqr() < 1.0E-8) {
                        continue;
                    }
                    side = side.normalize().scale(r);
                    float sx = (float) side.x, sy = (float) side.y, sz = (float) side.z;
                    float ex = (float) e.x, ey = (float) e.y, ez = (float) e.z;
                    b.addVertex(x - sx, y - sy, z - sz).setUv(0, 0).setColor(i.color);
                    b.addVertex(x + sx, y + sy, z + sz).setUv(0, 1).setColor(i.color);
                    b.addVertex(ex + sx, ey + sy, ez + sz).setUv(1, 1).setColor(i.color);
                    b.addVertex(ex - sx, ey - sy, ez - sz).setUv(1, 0).setColor(i.color);
                } else if (i.shape == Shaders.Shape.GROUND) {
                    y += 0.02F;   // 贴地，避免和地面打架
                    b.addVertex(x - r, y, z - r).setUv(0, 0).setColor(i.color);
                    b.addVertex(x - r, y, z + r).setUv(0, 1).setColor(i.color);
                    b.addVertex(x + r, y, z + r).setUv(1, 1).setColor(i.color);
                    b.addVertex(x + r, y, z - r).setUv(1, 0).setColor(i.color);
                } else {
                    float lx = left.x() * r, ly = left.y() * r, lz = left.z() * r;
                    float ux = up.x() * r, uy = up.y() * r, uz = up.z() * r;
                    b.addVertex(x + lx - ux, y + ly - uy, z + lz - uz).setUv(0, 1).setColor(i.color);
                    b.addVertex(x - lx - ux, y - ly - uy, z - lz - uz).setUv(1, 1).setColor(i.color);
                    b.addVertex(x - lx + ux, y - ly + uy, z - lz + uz).setUv(1, 0).setColor(i.color);
                    b.addVertex(x + lx + ux, y + ly + uy, z + lz + uz).setUv(0, 0).setColor(i.color);
                }
                MeshData mesh = b.build();
                if (mesh != null) {
                    BufferUploader.drawWithShader(mesh);
                }
            }
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            mv.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** 屏幕效果：铺满整个屏幕（HUD 底下）。 */
    private static void renderScreen(GuiGraphics g, DeltaTracker delta) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        double now = now(delta.getGameTimeDeltaPartialTick(false));
        float w = g.guiWidth(), h = g.guiHeight();
        Matrix4f m = g.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        try {
            for (Instance i : List.copyOf(ACTIVE)) {
                if (i.shape != Shaders.Shape.SCREEN || pack() && NEEDS_SCENE.contains(i.shader) || !bind(i, now, Vec3.ZERO)) {
                    continue;
                }
                BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                b.addVertex(m, 0, 0, 0).setUv(0, 0).setColor(i.color);
                b.addVertex(m, 0, h, 0).setUv(0, 1).setColor(i.color);
                b.addVertex(m, w, h, 0).setUv(1, 1).setColor(i.color);
                b.addVertex(m, w, 0, 0).setUv(1, 0).setColor(i.color);
                MeshData mesh = b.build();
                if (mesh != null) {
                    BufferUploader.drawWithShader(mesh);
                }
            }
        } finally {
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        }
    }
}
