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
 *   <li>{@code local:} 开头的是服务端发来的源码（{@link com.gaodynasty.gdynworld.internal.fx.ShaderSync}）：收到就在渲染线程热编译，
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

    private static boolean modelLightLastFrame;
    private static final PostStages<Instance> stages = new PostStages<>();
    private static boolean earlyRegistered, frameReady;
    private static double postTime;
    private static int shadowTexture;
    private static boolean shadowAttempted;

    private static boolean worldPass(Instance effect) {
        return effect.shape==Shaders.Shape.SCREEN && effect.uniforms.containsKey("WorldPost");
    }

    private static boolean allowedPost(Instance effect) {
        var limit=effect.uniforms.get("MaxPressure");
        return worldPass(effect) && (limit==null || limit.length==1 && RenderProfile.budget.level()<=limit[0])
                && com.gaodynasty.gdynworld.internal.client.RenderMode.custom();
    }

    static boolean needsMaterials() {
        if(modelLightLastFrame) return true;
        for(var effect:ACTIVE) if(LIGHT.equals(effect.shader)
                || (effect.uniforms.containsKey("MaterialInput") && allowedPost(effect))) return true;
        return false;
    }

    private static final List<Instance> ACTIVE = new ArrayList<>();
    private static final Map<ResourceLocation, ShaderInstance> CACHE = new HashMap<>();
    private static final Set<ResourceLocation> FAILED = new HashSet<>();
    private static final Set<ResourceLocation> NEEDS_SCENE = new HashSet<>();
    private static final Set<ResourceLocation> NEEDS_DEPTH = new HashSet<>();
    private static final Set<ResourceLocation> NEEDS_VIEW = new HashSet<>();
    /** 声明了 OpaqueDepthSampler / WorldDepthSampler 的（任何格式的程序）。 */
    private static final Set<ResourceLocation> NEEDS_OPAQUE = new HashSet<>();
    private static final Set<ResourceLocation> NEEDS_WORLD_DEPTH = new HashSet<>();
    private static int frameCounter;
    private static boolean handWanted;
    private static final ResourceLocation VIEW = ResourceLocation.fromNamespaceAndPath("gdynworld","world_view");
    private static int viewTexture;
    private static long viewOwner;
    private static final float[] FLAG_ONE = {1f};
    private static final float[] ORDER_FOCUS = {100f};
    private static final float[] ORDER_GRADE = {200f};
    private static final ResourceLocation SWARM = ResourceLocation.fromNamespaceAndPath("gdynworld","swarm");
    private static int swarmVao;
    private static final ResourceLocation LIGHT = ResourceLocation.fromNamespaceAndPath("gdynworld","point_light");
    private static final ResourceLocation DECAL = ResourceLocation.fromNamespaceAndPath("gdynworld","projected_decal");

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
    private static final java.util.regex.Pattern SAMPLER = java.util.regex.Pattern.compile("uniform\\s+[iu]?sampler2D\\s+(\\w+)\\s*;");

    /** First use selects the vertex format. Recompile only variants that have actually been requested. */
    public static void receive(com.gaodynasty.gdynworld.internal.fx.ShaderSync.Source src) {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(() -> receive(src));
            return;
        }
        ResourceLocation id = ResourceLocation.parse(src.name());
        if (src.removed()) {
            SOURCES.remove(src.name());
            forget(id);
            return;
        }
        SOURCES.put(src.name(), src);
        if (MODEL_CACHE.containsKey(id) || MODEL_FAILED.contains(id)) compileServer(id, src, MODEL);
        if (BLOCK_CACHE.containsKey(id) || BLOCK_FAILED.contains(id)) compileServer(id, src, BLOCK);
        if (PARTICLE_CACHE.containsKey(id) || PARTICLE_FAILED.contains(id)) compileServer(id, src, PARTICLE);
        if (CACHE.containsKey(id) || FAILED.contains(id)) compileServer(id, src, QUAD);
        if (SODIUM_CACHE.containsKey(id) || SODIUM_FAILED.contains(id)) compileSodium(id);
    }

    private static void forget(ResourceLocation id) {
        RenderFrame.targets.invalidate();
        var world = CACHE.remove(id);
        var model = MODEL_CACHE.remove(id);
        if (world != null) world.close();
        if (model != null) model.close();
        var block = BLOCK_CACHE.remove(id);
        if (block != null) block.close();
        FAILED.remove(id);
        MODEL_FAILED.remove(id);
        BLOCK_FAILED.remove(id);
        var particle = PARTICLE_CACHE.remove(id);
        if (particle != null) particle.close();
        PARTICLE_FAILED.remove(id);
        var sodium = SODIUM_CACHE.remove(id);
        if (sodium != null) sodium.close();
        SODIUM_FAILED.remove(id);
        NEEDS_SCENE.remove(id);
        NEEDS_DEPTH.remove(id);
        NEEDS_VIEW.remove(id);
        NEEDS_OPAQUE.remove(id);
        NEEDS_WORLD_DEPTH.remove(id);
    }

    // ---- 模型着色器（实体顶点格式，ModelFx 用）----

    private static final Map<ResourceLocation, ShaderInstance> MODEL_CACHE = new HashMap<>();
    private static final Set<ResourceLocation> MODEL_FAILED = new HashSet<>();
    private static final Map<ResourceLocation, ShaderInstance> BLOCK_CACHE = new HashMap<>();
    private static final Set<ResourceLocation> BLOCK_FAILED = new HashSet<>();
    private static final int QUAD = 0, MODEL = 1, BLOCK = 2, PARTICLE = 3;
    private static final Map<ResourceLocation, ShaderInstance> PARTICLE_CACHE = new HashMap<>();
    private static final Set<ResourceLocation> PARTICLE_FAILED = new HashSet<>();

    /** 粒子 / 天气着色器（原版 {@code PARTICLE} 顶点格式：Position、UV0、Color、UV2）。服务端的要自带 .vsh。 */
    @Nullable
    public static ShaderInstance particleShader(ResourceLocation id) {
        ShaderInstance s = PARTICLE_CACHE.get(id);
        if (s != null || PARTICLE_FAILED.contains(id)) return s;
        if (com.gaodynasty.gdynworld.internal.fx.ShaderSync.external(id.getNamespace())) {
            var src = SOURCES.get(id.toString());
            if (src != null) compileServer(id, src, PARTICLE);
            else PARTICLE_FAILED.add(id);
            return PARTICLE_CACHE.get(id);
        }
        try {
            s = new ShaderInstance(Minecraft.getInstance().getResourceManager(), id, DefaultVertexFormat.PARTICLE);
            PARTICLE_CACHE.put(id, s);
        } catch (Exception e) {
            PARTICLE_FAILED.add(id);
            LOGGER.error("Particle shader {} could not be loaded (expected assets/{}/shaders/core/{}.json)", id, id.getNamespace(), id.getPath(), e);
        }
        return s;
    }

    /**
     * 地形着色器（原版 {@code BLOCK} 顶点格式，区块分层绘制用）。服务端的用源码现场编，资源包的按资源 ID 加载。
     * 材质 ID 在顶点属性位置 5（{@code layout(location = 5) in uint MaterialId;}，要 #version 330）。
     */
    @Nullable
    public static ShaderInstance blockShader(ResourceLocation id) {
        ShaderInstance s = BLOCK_CACHE.get(id);
        if (s != null || BLOCK_FAILED.contains(id)) {
            return s;
        }
        if (com.gaodynasty.gdynworld.internal.fx.ShaderSync.external(id.getNamespace())) {
            var src = SOURCES.get(id.toString());
            if (src != null) {
                compileServer(id, src, BLOCK);
            } else {
                BLOCK_FAILED.add(id);
            }
            return BLOCK_CACHE.get(id);
        }
        try {
            s = new ShaderInstance(Minecraft.getInstance().getResourceManager(), id, DefaultVertexFormat.BLOCK);
            BLOCK_CACHE.put(id, s);
            mark(NEEDS_OPAQUE, id, jsonNeeds(id, OPAQUE_DEPTH));
        } catch (Exception e) {
            BLOCK_FAILED.add(id);
            LOGGER.error("Terrain shader {} could not be loaded (expected assets/{}/shaders/core/{}.json)", id, id.getNamespace(), id.getPath(), e);
        }
        return s;
    }

    // ---- Sodium 版地形着色器：同一份 BLOCK 着色器加前置代码，读 Sodium 的压缩顶点 ----

    private static final Map<ResourceLocation, ShaderInstance> SODIUM_CACHE = new HashMap<>();
    private static final Set<ResourceLocation> SODIUM_FAILED = new HashSet<>();
    private static final String SODIUM_NS = "gdynsodium";

    /**
     * 地形着色器的 Sodium 版（「游戏与地形接入」层用）。脚本写的仍是原版 BLOCK 格式的契约：Position / Color / UV0 / UV2 / Normal /
     * MaterialId、ChunkOffset、Sampler0 / Sampler2、雾 uniform；这里在编译前把它们接到 Sodium 的属性和 uniform 上，脚本自己的
     * uniform 和采样器照旧经 {@link ShaderInstance} 设。编不出来返回 null（这一层照 Sodium 原样画）。
     */
    @Nullable
    public static ShaderInstance sodiumBlockShader(ResourceLocation id) {
        ShaderInstance s = SODIUM_CACHE.get(id);
        if (s != null || SODIUM_FAILED.contains(id)) return s;
        compileSodium(id);
        return SODIUM_CACHE.get(id);
    }

    private static void compileSodium(ResourceLocation id) {
        Minecraft mc = Minecraft.getInstance();
        var rm = mc.getResourceManager();
        var packs = rm.listPacks().findFirst();
        if (packs.isEmpty()) return;
        int version = VERSIONS.merge(id + "#sodium", 1, Integer::sum);
        String base = id.getNamespace() + "/" + id.getPath() + "__s" + version;
        try {
            boolean server = com.gaodynasty.gdynworld.internal.fx.ShaderSync.external(id.getNamespace());
            var src = server ? SOURCES.get(id.toString()) : null;
            if (server && src == null) throw new IllegalStateException("no source");
            String json = server ? (src.json().isBlank() ? generatedJson(src, id, id.getPath(), BLOCK) : src.json())
                    : readText(rm, id.withPath("shaders/core/" + id.getPath() + ".json"));
            var d = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
            String vsh = stageText(rm, id, src, d.get("vertex").getAsString(), ".vsh");
            String fsh = stageText(rm, id, src, d.get("fragment").getAsString(), ".fsh");
            d.addProperty("vertex", SODIUM_NS + ":" + base);
            d.addProperty("fragment", SODIUM_NS + ":" + base);
            Map<String, String> files = Map.of(
                    "shaders/core/" + base + ".json", d.toString(),
                    "shaders/core/" + base + ".vsh", com.gaodynasty.gdynworld.internal.fx.ShaderIncludes.upgraded(vsh, SodiumGlsl.main(vsh, true)),
                    "shaders/core/" + base + ".fsh", com.gaodynasty.gdynworld.internal.fx.ShaderIncludes.upgraded(fsh, SodiumGlsl.main(fsh, false)));
            net.minecraft.server.packs.resources.ResourceProvider provider = loc -> {
                if (loc.getNamespace().equals(SODIUM_NS)) {
                    String text = files.get(loc.getPath());
                    return text == null ? java.util.Optional.empty() : java.util.Optional.of(textResource(packs.get(), text));
                }
                var r = rm.getResource(loc);
                if (r.isEmpty() || !loc.getPath().endsWith(".glsl")) return r;
                String text;
                try (var in = r.get().open()) {
                    text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                } catch (java.io.IOException e) {
                    return r;
                }
                return java.util.Optional.of(textResource(r.get().source(), SodiumGlsl.include(text)));   // #moj_import 的公共文件也去掉被接管的声明
            };
            ShaderInstance fresh = new ShaderInstance(provider, ResourceLocation.fromNamespaceAndPath(SODIUM_NS, base), DefaultVertexFormat.BLOCK);
            if (org.lwjgl.opengl.GL20C.glGetProgrami(fresh.getId(), org.lwjgl.opengl.GL20C.GL_LINK_STATUS) == 0) {
                String reason = org.lwjgl.opengl.GL20C.glGetProgramInfoLog(fresh.getId());
                fresh.close();
                throw new IllegalStateException(reason);
            }
            ShaderInstance old = SODIUM_CACHE.put(id, fresh);
            mark(NEEDS_OPAQUE, id, json.contains(OPAQUE_DEPTH));
            if (old != null) old.close();
            SODIUM_FAILED.remove(id);
            LOGGER.info("Terrain shader {} compiled for Sodium (version {})", id, version);
        } catch (Exception e) {
            LOGGER.error("Terrain shader {} failed to compile for Sodium; Sodium keeps drawing this layer: {}", id, reason(id, e), e);
            if (mc.player != null && mc.player.hasPermissions(2)) {
                com.gaodynasty.gdynworld.api.script.client.ClientNotices.say(com.gaodynasty.gdynworld.api.script.Notices.SHADERS, net.minecraft.network.chat.Component.translatable("shader.gdynworld.compile_failed",
                        id + " (Sodium)", reason(id, e)).withColor(0xFF6A5F));
            }
            if (!SODIUM_CACHE.containsKey(id)) SODIUM_FAILED.add(id);
        }
    }

    private static String stageText(net.minecraft.server.packs.resources.ResourceManager rm, ResourceLocation id,
                                    @Nullable com.gaodynasty.gdynworld.internal.fx.ShaderSync.Source src, String name, String ext) throws java.io.IOException {
        if (src != null && name.equals(id.toString())) {
            String t = ext.equals(".vsh") ? src.vsh() : src.fsh();
            if (!t.isBlank()) return t;
        }
        ResourceLocation n = ResourceLocation.parse(name);
        return readText(rm, n.withPath("shaders/core/" + n.getPath() + ext));
    }

    private static String readText(net.minecraft.server.packs.resources.ResourceManager rm, ResourceLocation loc) throws java.io.IOException {
        try (var in = rm.getResourceOrThrow(loc).open()) {
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static net.minecraft.server.packs.resources.Resource textResource(net.minecraft.server.packs.PackResources pack, String text) {
        byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return new net.minecraft.server.packs.resources.Resource(pack, () -> new java.io.ByteArrayInputStream(bytes));
    }

    /** 模型着色器（{@code NEW_ENTITY} 格式）：资源包的按资源 ID 加载，服务端的用源码现场编。加载失败返回 null。 */
    @Nullable
    public static ShaderInstance modelShader(ResourceLocation id) {
        ShaderInstance s = MODEL_CACHE.get(id);
        if (s != null || MODEL_FAILED.contains(id)) {
            return s;
        }
        if (com.gaodynasty.gdynworld.internal.fx.ShaderSync.external(id.getNamespace())) {
            var src = SOURCES.get(id.toString());
            if (src != null) {
                compileServer(id, src, MODEL);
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

    /** 报错里的文件号和行号换成包里真实的文件。 */
    private static String reason(ResourceLocation id, Exception e) {
        var src = SOURCES.get(id.toString());
        String message = String.valueOf(e.getMessage());
        return src == null ? message : com.gaodynasty.gdynworld.internal.fx.ShaderIncludes.explain(message, src.fsh(), src.vsh());
    }

    /** 热编译一份服务端着色器。成功替换旧版；失败留着旧版。 */
    private static void compileServer(ResourceLocation id, com.gaodynasty.gdynworld.internal.fx.ShaderSync.Source src, int kind) {
        compileServer(id,src,kind,kind == BLOCK && com.gaodynasty.gdynworld.internal.client.physics.PieceArena.enabled());
    }

    private static void compileServer(ResourceLocation id, com.gaodynasty.gdynworld.internal.fx.ShaderSync.Source src,
                                      int kind, boolean indirect) {
        boolean model = kind == MODEL;
        String vertex = indirect ? com.gaodynasty.gdynworld.internal.client.physics.PieceArena.variant(src.vsh()) : src.vsh();
        int version = VERSIONS.merge(src.name(), 1, Integer::sum);
        String program = id.getPath() + (kind == MODEL ? "__m" : kind == BLOCK ? "__b" : kind == PARTICLE ? "__p" : "__v") + version;
        Map<ResourceLocation, ShaderInstance> cache = kind == MODEL ? MODEL_CACHE : kind == BLOCK ? BLOCK_CACHE : kind == PARTICLE ? PARTICLE_CACHE : CACHE;
        Set<ResourceLocation> failed = kind == MODEL ? MODEL_FAILED : kind == BLOCK ? BLOCK_FAILED : kind == PARTICLE ? PARTICLE_FAILED : FAILED;
        Minecraft mc = Minecraft.getInstance();
        var packs = mc.getResourceManager().listPacks().findFirst();
        if (packs.isEmpty()) {
            return;
        }
        try {
            String json;
            if(src.json().isBlank()) json=generatedJson(src,id,program,kind);
            else {
                var descriptor=com.google.gson.JsonParser.parseString(src.json()).getAsJsonObject();
                // The files refer to their stable ID. Only this compilation uses the versioned program.
                for(String stage:List.of("fragment","vertex")) {
                    if(descriptor.has(stage) && id.toString().equals(descriptor.get(stage).getAsString()))
                        descriptor.addProperty(stage,id.getNamespace()+":"+program);
                }
                json=descriptor.toString();
                if (kind == QUAD) readBlend(id, descriptor);
            }
            net.minecraft.server.packs.resources.ResourceProvider provider = loc -> {
                if (loc.getNamespace().equals(id.getNamespace())) {
                    String path = loc.getPath();
                    String text = path.equals("shaders/core/" + program + ".json") ? json
                            : path.equals("shaders/core/" + program + ".fsh") ? src.fsh()
                            : path.equals("shaders/core/" + program + ".vsh") && !vertex.isBlank() ? vertex : null;
                    if (text == null) {
                        return java.util.Optional.empty();
                    }
                    byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    return java.util.Optional.of(new net.minecraft.server.packs.resources.Resource(packs.get(),
                            () -> new java.io.ByteArrayInputStream(bytes)));
                }
                return mc.getResourceManager().getResource(loc);   // 内置顶点着色器、#moj_import 走资源包
            };
            ShaderInstance fresh = new ShaderInstance(provider,
                    ResourceLocation.fromNamespaceAndPath(id.getNamespace(), program),
                    kind == MODEL ? DefaultVertexFormat.NEW_ENTITY : kind == BLOCK ? DefaultVertexFormat.BLOCK
                            : kind == PARTICLE ? DefaultVertexFormat.PARTICLE : DefaultVertexFormat.POSITION_TEX_COLOR);
            // Minecraft can log a link failure and still return a ShaderInstance.
            if (org.lwjgl.opengl.GL20C.glGetProgrami(fresh.getId(),org.lwjgl.opengl.GL20C.GL_LINK_STATUS)==0) {
                String reason=org.lwjgl.opengl.GL20C.glGetProgramInfoLog(fresh.getId());
                fresh.close();
                throw new IllegalStateException(reason);
            }
            ShaderInstance old = cache.put(id, fresh);
            mark(NEEDS_OPAQUE, id, json.contains(OPAQUE_DEPTH));
            mark(NEEDS_WORLD_DEPTH, id, json.contains(WORLD_DEPTH));
            if (kind == QUAD) {
                mark(NEEDS_SCENE, id, json.contains(RenderFrame.SCENE));
                mark(NEEDS_DEPTH, id, json.contains(RenderFrame.DEPTH));
                mark(NEEDS_VIEW, id, json.contains("ViewSampler"));
            }
            if (old != null) {
                RenderFrame.targets.invalidate();
                old.close();
            }
            failed.remove(id);
            LOGGER.info("Script shader {} compiled (version {}{})", id, version, model ? ", model" : kind == BLOCK ? ", terrain" : "");
        } catch (Exception e) {
            if (indirect && !vertex.equals(src.vsh())) {
                LOGGER.warn("Terrain instance variant unavailable for {}, retrying ordinary shader", id);
                compileServer(id,src,kind,false);
                return;
            }
            LOGGER.error("Script shader {} failed to compile; keeping the previous version: {}", id, reason(id, e), e);
            if (mc.player != null && mc.player.hasPermissions(2)) {
                com.gaodynasty.gdynworld.api.script.client.ClientNotices.say(com.gaodynasty.gdynworld.api.script.Notices.SHADERS, net.minecraft.network.chat.Component.translatable("shader.gdynworld.compile_failed",
                        id.toString(), reason(id, e)).withColor(0xFF6A5F));
            }
            if (!cache.containsKey(id)) {
                failed.add(id);   // 从来没编成过：先不画
            }
        }
    }

    /** 没写 json 时按源码里声明的 uniform 生成（顶点着色器不写就用内置的 gdynworld:fx_quad）。 */
    private static String generatedJson(com.gaodynasty.gdynworld.internal.fx.ShaderSync.Source src, ResourceLocation id, String program, int kind) {
        boolean model = kind == MODEL;
        boolean ownVertex = !src.vsh().isBlank();
        if ((kind == BLOCK || kind == PARTICLE) && !ownVertex) {
            throw new IllegalStateException((kind == BLOCK ? "Terrain" : "Particle") + " shader " + src.name() + " needs its own .vsh");
        }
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
        String ns = id.getNamespace();
        return "{\"blend\":{\"func\":\"add\",\"srcrgb\":\"srcalpha\",\"dstrgb\":\"1-srcalpha\"},"
                + "\"vertex\":\"" + (ownVertex ? ns + ":" + program : GdynWorld.MOD_ID + (model ? ":model_fx" : ":fx_quad")) + "\","
                + "\"fragment\":\"" + ns + ":" + program + "\","
                + (model ? "\"attributes\":[\"Position\",\"Color\",\"UV0\",\"UV1\",\"UV2\",\"Normal\"],"
                         : kind == BLOCK ? "\"attributes\":[\"Position\",\"Color\",\"UV0\",\"UV2\",\"Normal\"],"
                         : kind == PARTICLE ? "\"attributes\":[\"Position\",\"UV0\",\"Color\",\"UV2\"],"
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
        var effect = new Instance(handle, shader, shape, size, Shaders.yOf(look), Shaders.ticksOf(look),
                Shaders.colorOf(look), Shaders.paramsOf(look).clone(), pos, entity, pos2, entity2, start,
                h, Shaders.topOf(look), Map.copyOf(Shaders.texturesOf(look)), new HashMap<>(defaultUniforms(shader, shape, Shaders.uniformsOf(look))), mesh, reach);
        register(effect);
        if (handle > 0) {
            CLIENT_OWNERS.tag(handle);
            if (CLIENT_OWNERS.size() > 256 + 2 * ACTIVE.size()) {   // 到期的特效不经过 stop：记录攒多了按还在的清一次
                java.util.Set<Long> live = new java.util.HashSet<>();
                for (Instance i : ACTIVE) live.add(i.handle());
                CLIENT_OWNERS.retain(live::contains);
            }
        }
    }

    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<Long> CLIENT_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();

    /** 引擎用：热重载只换了几个脚本时，停掉被换掉的脚本放的特效。 */
    public static void purgeClient(java.util.function.Predicate<Class<?>> stale) {
        CLIENT_OWNERS.purge(stale, ShaderFx::stop);
    }

    private static void register(Instance effect) {
        // Maintain only the post-processing subsequence. Equal ranks keep registration order.
        int at = ACTIVE.size();
        int rank = postRank(effect);
        if (rank != Integer.MAX_VALUE) {
            for (int n = 0; n < ACTIVE.size(); n++) {
                int other = postRank(ACTIVE.get(n));
                if (other != Integer.MAX_VALUE && other > rank) {
                    at = n;
                    break;
                }
            }
        }
        ACTIVE.add(at, effect);
        if (worldPass(effect) && PostStages.stage(effect.uniforms.get("PostStage"))<PostStages.FINAL)
            earlyRegistered=true;
    }

    private static Map<String, float[]> defaultUniforms(ResourceLocation shader, Shaders.Shape shape, Map<String, float[]> source) {
        if (!GdynWorld.MOD_ID.equals(shader.getNamespace())) {
            return Map.copyOf(source);
        }
        String path = shader.getPath();
        if (shape == Shaders.Shape.SCREEN && ("depth_focus".equals(path) || "color_grade".equals(path))) {
            Map<String, float[]> map = new HashMap<>(source);
            map.putIfAbsent("WorldPost", FLAG_ONE);
            map.putIfAbsent("PostOrder", "depth_focus".equals(path) ? ORDER_FOCUS : ORDER_GRADE);
            return Map.copyOf(map);
        }
        if ("volume_mist".equals(path) || "energy_field".equals(path)) {
            if (source.containsKey("VolumePass")) return Map.copyOf(source);
            Map<String, float[]> map = new HashMap<>(source);
            map.put("VolumePass", FLAG_ONE);
            return Map.copyOf(map);
        }
        return Map.copyOf(source);
    }

    private static int postRank(Instance effect) {
        if (!worldPass(effect)) return Integer.MAX_VALUE;
        var order = effect.uniforms.get("PostOrder");
        return order != null && order.length == 1 && Float.isFinite(order[0])
                ? Math.clamp((int)order[0], -32768, 32767) : 0;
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

    public static void set(long handle, String uniform, float[] values) {
        for (var i : ACTIVE) if (i.handle == handle) {
            i.uniforms.put(uniform, values);
            return;
        }
    }

    public static void stop(long handle) {
        ACTIVE.removeIf(i -> i.handle == handle);
        if (stages.planned) stages.removeIf(i -> i.handle == handle);
    }

    /** 正在放的一次性画面特效全停掉，挂着不停的留着。 */
    public static void clearPassing() {
        ACTIVE.removeIf(i -> i.ticks > 0);
        if (stages.planned) stages.removeIf(i -> i.ticks > 0);
    }

    /** 清掉所有客户端脚本创建的着色器（正句柄），保留服务端发来的（负句柄）。客户端脚本重载/卸载时调用。 */
    public static void clearClient() {
        CLIENT_OWNERS.clear();
        ACTIVE.removeIf(i -> i.handle > 0);
        stages.removeIf(i -> i.handle > 0);
        RenderFrame.targets.invalidate();
    }

    @Nullable
    private static ShaderInstance shader(ResourceLocation id) {
        ShaderInstance s = CACHE.get(id);
        if (s != null || FAILED.contains(id)) {
            return s;
        }
        if (com.gaodynasty.gdynworld.internal.fx.ShaderSync.external(id.getNamespace())) {
            var src = SOURCES.get(id.toString());   // 服务端的：还没收到就先不画
            if (src != null) {
                compileServer(id, src, QUAD);
            }
            return CACHE.get(id);
        }
        try {
            s = new ShaderInstance(Minecraft.getInstance().getResourceManager(), id, DefaultVertexFormat.POSITION_TEX_COLOR);
            CACHE.put(id, s);
            mark(NEEDS_SCENE, id, jsonNeeds(id, RenderFrame.SCENE));
            mark(NEEDS_DEPTH, id, jsonNeeds(id, RenderFrame.DEPTH));
            mark(NEEDS_VIEW, id, jsonNeeds(id,"ViewSampler"));
            try (var reader = Minecraft.getInstance().getResourceManager().openAsReader(ResourceLocation.fromNamespaceAndPath(id.getNamespace(), "shaders/core/" + id.getPath() + ".json"))) {
                readBlend(id, com.google.gson.JsonParser.parseReader(reader).getAsJsonObject());
            }
            mark(NEEDS_OPAQUE, id, jsonNeeds(id, OPAQUE_DEPTH));
            mark(NEEDS_WORLD_DEPTH, id, jsonNeeds(id, WORLD_DEPTH));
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
        beginWorld();
        RenderFrame.release();
        if (swarmVao!=0) org.lwjgl.opengl.GL30C.glDeleteVertexArrays(swarmVao);
        swarmVao=0;
        CACHE.values().forEach(ShaderInstance::close);
        CACHE.clear();
        MODEL_CACHE.values().forEach(ShaderInstance::close);
        MODEL_CACHE.clear();
        MODEL_FAILED.clear();
        BLOCK_CACHE.values().forEach(ShaderInstance::close);
        BLOCK_CACHE.clear();
        BLOCK_FAILED.clear();
        PARTICLE_CACHE.values().forEach(ShaderInstance::close);
        PARTICLE_CACHE.clear();
        PARTICLE_FAILED.clear();
        SODIUM_CACHE.values().forEach(ShaderInstance::close);
        SODIUM_CACHE.clear();
        SODIUM_FAILED.clear();
        NEEDS_SCENE.clear();
        NEEDS_DEPTH.clear();
        NEEDS_VIEW.clear();
        NEEDS_OPAQUE.clear();
        NEEDS_WORLD_DEPTH.clear();
        SHAPES.clear();
        FAILED.clear();   // 服务端的源码还在，下次用时重新编
    }

    @SubscribeEvent
    static void onReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> RenderSystem.recordRenderCall(ShaderFx::onResources));
    }

    /** 着色器一个字都没变，编好的程序、曝光和历史帧就留着；跟图集、模型有关的每次都重来，图集重拼后贴图的位置全变了。 */
    private static void onResources() {
        boolean shaders = com.gaodynasty.gdynworld.internal.client.reload.ShaderFiles.takeChanged();
        if (shaders) {
            clearCache();
        } else {
            FAILED.clear();   // 上次没编成的再试一次
            MODEL_FAILED.clear();
            BLOCK_FAILED.clear();
            PARTICLE_FAILED.clear();
            SODIUM_FAILED.clear();
            RenderFrame.refresh();
        }
        BlockTones.clear();
        ComputePasses.onResourceReload();
        com.gaodynasty.gdynworld.internal.client.far.FarTerrain.reload(shaders);
        ItemBatch.reload(shaders);
        com.gaodynasty.gdynworld.internal.client.fx.emitter.EmitterFx.reload(shaders);
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ACTIVE.clear();
        earlyRegistered=false;
        beginWorld();
        modelLightLastFrame=false;
        Runnable cleanup = () -> {
            viewTexture=0;
            RenderFrame.release();
            PassState.forgetSources();
            for (String name : SOURCES.keySet()) {
                forget(ResourceLocation.parse(name));
            }
            SOURCES.clear();
            VERSIONS.clear();
        };
        if (RenderSystem.isOnRenderThread()) cleanup.run();
        else RenderSystem.recordRenderCall(cleanup::run);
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

    private static boolean medium(Instance effect) {
        return effect.uniforms.containsKey("VolumePass");
    }

    private static boolean bind(Instance i, double now, Vec3 center) {
        double age = Math.max(0, now - i.start);
        return bindShader(i.shader, i.size, (float) (age / 20.0), i.ticks > 0 ? (float) Math.min(1.0, age / i.ticks) : 0.0F, i.params,
                center, i.textures, i.uniforms);
    }

    private static final Map<ShaderInstance, Map<String, String>> LAST_INPUTS = new java.util.WeakHashMap<>();

    /** 上次给过、这次没给的图要摘掉：着色器会一直记着，图放掉以后再绑就报错。 */
    private static void forgetInputs(ShaderInstance s, Map<String, String> textures) {
        Map<String, String> last = LAST_INPUTS.put(s, textures);
        if (last == null || last == textures) return;
        for (String key : last.keySet())
            if (!key.equals(PostTargets.OUTPUT) && !textures.containsKey(key)) s.setSampler(key.startsWith("@") ? key.substring(key.indexOf(':') + 1) : key, null);
    }

    /** 绑一个着色器并设好所有 uniform、贴图。{@code center} 是锚点相对镜头的位置。 */
    private static boolean bindShader(ResourceLocation id, float radius, float time, float progress, float[] params, Vec3 center,
                                      Map<String, String> textures, Map<String, float[]> uniforms) {
        ShaderInstance s = shader(id);
        if (s == null) {
            return false;
        }
        forgetInputs(s, textures);
        s.safeGetUniform("EffectRadius").set(radius);
        s.safeGetUniform("Time").set(time);
        s.safeGetUniform("Progress").set(progress);
        s.safeGetUniform("Params").set(params[0], params[1], params[2], params[3]);
        s.safeGetUniform("Center").set((float) center.x, (float) center.y, (float) center.z);
        if (NEEDS_VIEW.contains(id)) {
            if(viewTexture==0) return false;
            s.setSampler("ViewSampler",viewTexture);
        }
        if (uniforms.containsKey("CaptureColor") && uniforms.containsKey("WorldPost")
                && !RenderFrame.captureStream(true,NEEDS_DEPTH.contains(id))) return false;
        if (!RenderFrame.bind(s,NEEDS_SCENE.contains(id),NEEDS_DEPTH.contains(id))) return false;
        if (NEEDS_OPAQUE.contains(id)) {
            int opaque = DepthCopy.OPAQUE.texture();
            if (opaque == 0) return false;   // 还没到不透明边界
            s.setSampler(OPAQUE_DEPTH, opaque);
        }
        if (NEEDS_WORLD_DEPTH.contains(id)) {
            int world = DepthCopy.WORLD.texture();
            if (world == 0) return false;    // 只在画手之后的阶段有
            s.setSampler(WORLD_DEPTH, world);
        }
        if (LIGHT.equals(id) || uniforms.containsKey("MaterialInput")) PbrBuffer.bind(s);
        for (var e : textures.entrySet()) {
            String key = e.getKey();
            if (key.startsWith("@")) {
                if (!uniforms.containsKey("WorldPost")) return false;
                if (PostTargets.OUTPUT.equals(key)) continue;
                boolean previous = key.startsWith(PostTargets.HISTORY);
                if (!previous && !key.startsWith(PostTargets.INPUT)) return false;
                String source = e.getValue();
                int texture = previous ? RenderFrame.targets.read(source, true)
                        : source.startsWith("terrain:") ? TerrainPasses.output(source.substring(8))
                        : source.startsWith(ObjectPasses.PREFIX) ? TerrainPasses.output(source)
                        : RenderFrame.targets.read(source, false);
                if (texture < 0) return false;
                String sampler = key.substring(key.indexOf(':')+1);
                if (previous) s.safeGetUniform(sampler+"Valid").set(texture == 0 ? 0f : 1f);
                if (texture == 0) texture = RenderFrame.sceneTexture();
                if (texture == 0) return false;
                s.setSampler(sampler,texture);
                continue;
            }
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
        if (uniforms.containsKey("TemporalInput")) {
            if (!frameReady) return false;
            RenderFrame.bindHistory(s);
        }
        RenderSystem.setShader(() -> s);
        if (!uniforms.containsKey("WorldPost")) blend(id);
        return true;
    }

    /** 着色器 json 里写的混合方式（源、目标），没写或就是默认的不在里面。原版读到这一段是不理的。 */
    private static final Map<ResourceLocation, int[]> BLENDS = new HashMap<>();

    private static void readBlend(ResourceLocation id, @Nullable com.google.gson.JsonObject json) {
        BLENDS.remove(id);
        if (json == null || !json.has("blend")) return;
        var b = json.getAsJsonObject("blend");
        int src = factor(b, "srcrgb", 770), dst = factor(b, "dstrgb", 771);
        if (src != 770 || dst != 771) BLENDS.put(id, new int[]{src, dst});
    }

    private static int factor(com.google.gson.JsonObject blend, String key, int without) {
        if (!blend.has(key)) return without;
        return switch (blend.get(key).getAsString()) {
            case "0" -> 0;
            case "1" -> 1;
            case "srccolor" -> 768;
            case "1-srccolor" -> 769;
            case "srcalpha" -> 770;
            case "1-srcalpha" -> 771;
            case "dstcolor" -> 774;
            case "1-dstcolor" -> 775;
            default -> without;
        };
    }

    private static void blend(ResourceLocation id) {
        int[] b = BLENDS.get(id);
        if (b == null) RenderSystem.defaultBlendFunc();
        else RenderSystem.blendFuncSeparate(b[0], b[1], 0, 1);
    }

    /**
     * 客户端脚本在渲染阶段里现画一块网格（不登记、不排序，这一帧画完就没了）：{@code origin} 是网格原点的世界坐标。
     * 时间 {@code Time} 是游戏时间（秒），{@code Progress} 是 0。
     */
    public static void drawNow(ResourceLocation id, Shaders.Look look, com.gaodynasty.gdynworld.api.script.client.Mesh mesh, Vec3 origin,
                               Vec3 cam, Matrix4f pose, float partial) {
        Minecraft mc = Minecraft.getInstance();
        if (mesh.vertices() < 3 || mc.level == null) {
            return;
        }
        Vec3 c = origin.add(0, Shaders.yOf(look), 0).subtract(cam);
        if (!bindShader(id, Shaders.sizeOf(look), (float) ((mc.level.getGameTime() + partial) / 20.0), 0, Shaders.paramsOf(look), c,
                Shaders.texturesOf(look), Shaders.uniformsOf(look))) {
            return;
        }
        if (LIGHT.equals(id) && Shaders.paramsOf(look)[1]>0) {
            EffectBlocks.bind(mc.level,c.add(cam),CACHE.get(id),true);
        }
        var mv = RenderSystem.getModelViewStack();
        mv.pushMatrix();
        mv.mul(pose);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.enableBlend();
        blend(id);
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try {
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            emit(b, mesh, (float) c.x, (float) c.y, (float) c.z, Shaders.colorOf(look));
            MeshData data = b.build();
            if (data != null) {
                BufferUploader.drawWithShader(data);
                RenderProfile.draw();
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

    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST)
    static void onCapture(RenderLevelStageEvent event) {
        if (ZoomPass.active()) return;
        // Terrain and entities can change both attachments between script stages.
        RenderFrame.invalidate();
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            viewTexture=0;
            RenderFrame.begin(event);
            frameReady=true;
            if (earlyRegistered) plan(event);
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) RenderFrame.finishParticles();
    }

    @SubscribeEvent
    static void onRenderLevel(RenderLevelStageEvent event) {
        if (ZoomPass.active()) return;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        int candidates=com.gaodynasty.gdynworld.internal.client.asset.GlbLights.finish();
        modelLightLastFrame=candidates>0;
        SceneLightTable.models(candidates);
        if (SceneLightTable.painted()) candidates = 0;   // 光影自己画这些灯
        if (ACTIVE.isEmpty() && candidates==0) return;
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
        for (Instance i : ACTIVE) {
            if (i.shape == Shaders.Shape.SCREEN) {
                continue;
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
        if(candidates>0) {
            int slots=mc.options.graphicsMode().get()==net.minecraft.client.GraphicsStatus.FAST?4:16;
            for(var existing:drawn) if(LIGHT.equals(existing.shader)) slots--;
            slots=Math.min(slots,MAX_DRAWN-drawn.size());
            for(int index=0;index<candidates && slots>0;index++) {
                var source=com.gaodynasty.gdynworld.internal.client.asset.GlbLights.get(index);
                Vec3 pos=source.center();
                float radius=source.radius();
                if(!event.getFrustum().isVisible(new AABB(pos,pos).inflate(radius))) continue;
                drawn.add(new Instance(source.key(),LIGHT,Shaders.Shape.BILLBOARD,radius,0,0,source.color(),
                        new float[]{source.power(),1,0,0},pos,-1,pos,-1,0,0,0,Map.of(),Map.of(),null,radius));
                centers.add(pos);
                ends.add(pos);
                slots--;
            }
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
        boolean fast = mc.options.graphicsMode().get()==net.minecraft.client.GraphicsStatus.FAST;
        boolean custom = com.gaodynasty.gdynworld.internal.client.RenderMode.custom();
        int volumes = fast ? 1 : 4;
        int lights = fast ? 4 : 16;
        int decals = lights * 2;
        int swarms = lights;
        int count = 0;
        for (int k=0;k<n && count<MAX_DRAWN;k++) {
            int index=order[k];
            ResourceLocation shader=drawn.get(index).shader;
            if (LIGHT.equals(shader) && lights--<=0 || DECAL.equals(shader) && decals--<=0
                    || SWARM.equals(shader) && (!custom || swarms--<=0)
                    || medium(drawn.get(index)) && (!custom || volumes--<=0)) continue;
            order[count++]=index;
        }
        RenderProfile.effects(n,count);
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
        RenderProfile.begin(RenderTimers.Stage.EFFECTS);
        try {
            for (int k = 0; k < count; k++) {
                Instance i = drawn.get(order[k]);
                Vec3 c = centers.get(order[k]).subtract(cam);
                if (!bind(i, now, c)) {
                    continue;
                }
                float x = (float) c.x, y = (float) c.y, z = (float) c.z, r = i.size;
                if (medium(i)) {
                    // Reduce the cost when the projected volume covers most of the screen.
                    boolean near = c.lengthSqr() < 4.0*r*r;
                    CACHE.get(i.shader).safeGetUniform("StepLimit").set(RenderProfile.budget.taps(fast ? 8 : near ? 12 : 20));
                }
                if (LIGHT.equals(i.shader) && i.params[1]>0 || SWARM.equals(i.shader) && i.params[2]<0) {
                    EffectBlocks.bind(mc.level,centers.get(order[k]),CACHE.get(i.shader),LIGHT.equals(i.shader));
                }
                if (SWARM.equals(i.shader)) {
                    drawSwarm(i,mc);
                    continue;
                }
                if (i.mesh != null || i.shape.ordinal() >= Shaders.Shape.SPHERE.ordinal()) {
                    BufferBuilder t = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
                    emit(t, i.mesh != null ? i.mesh : shapeMesh(i), x, y + (i.shape == Shaders.Shape.RING ? 0.02F : 0), z, i.color);
                    MeshData tm = t.build();
                    if (tm != null) {
                        BufferUploader.drawWithShader(tm);
                        RenderProfile.draw();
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
                        b.build(); // end this empty batch before the next begin()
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
                    boolean additive = LIGHT.equals(i.shader);
                    if (additive) RenderSystem.blendFuncSeparate(org.lwjgl.opengl.GL11.GL_SRC_ALPHA,
                            org.lwjgl.opengl.GL11.GL_ONE,org.lwjgl.opengl.GL11.GL_ZERO,org.lwjgl.opengl.GL11.GL_ONE);
                    try { BufferUploader.drawWithShader(mesh); RenderProfile.draw(); }
                    finally { if (additive) RenderSystem.defaultBlendFunc(); }
                }
            }
        } finally {
            RenderProfile.end(RenderTimers.Stage.EFFECTS);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            mv.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    // One instanced draw per emitter. All particles are functions of seed and game time.
    private static void drawSwarm(Instance i,Minecraft mc) {
        var shader=CACHE.get(SWARM);
        int max=mc.options.graphicsMode().get()==net.minecraft.client.GraphicsStatus.FAST?256:2048;
        int count=RenderProfile.budget.particles(Math.clamp(i.params[0]>0?(int)i.params[0]:384,1,max));
        int previous=org.lwjgl.opengl.GL30C.glGetInteger(org.lwjgl.opengl.GL30C.GL_VERTEX_ARRAY_BINDING);
        if(swarmVao==0) swarmVao=org.lwjgl.opengl.GL30C.glGenVertexArrays();
        try {
            shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLES,RenderSystem.getModelViewMatrix(),
                    RenderSystem.getProjectionMatrix(),mc.getWindow());
            shader.safeGetUniform("Tint").set((i.color>>>16&255)/255f,(i.color>>>8&255)/255f,
                    (i.color&255)/255f,(i.color>>>24)/255f);
            shader.apply();
            org.lwjgl.opengl.GL30C.glBindVertexArray(swarmVao);
            org.lwjgl.opengl.GL31C.glDrawArraysInstanced(org.lwjgl.opengl.GL30C.GL_TRIANGLES,0,6,count);
            RenderProfile.draw();
            RenderProfile.particles(count);
        } finally {
            shader.clear();
            org.lwjgl.opengl.GL30C.glBindVertexArray(previous);
        }
    }

    // World depth is cleared for the hand immediately after AFTER_LEVEL. Keep HUD effects separate.
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    static void finishWorld(RenderLevelStageEvent event) {
        if (ZoomPass.active()) return;
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            if (!stages.planned) return;
            var stage = event.getStage();
            if (stage==RenderLevelStageEvent.Stage.AFTER_SKY) early(PostStages.SKY);
            else if (stage==RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) early(PostStages.SOLID);
            else if (stage==RenderLevelStageEvent.Stage.AFTER_ENTITIES) early(PostStages.ENTITIES);
            else if (stage==RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) early(PostStages.BLOCK_ENTITIES);
            else if (stage==RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) early(PostStages.TRANSLUCENT);
            else if (stage==RenderLevelStageEvent.Stage.AFTER_PARTICLES) early(PostStages.PARTICLES);
            else if (stage==RenderLevelStageEvent.Stage.AFTER_WEATHER) early(PostStages.WEATHER);
            return;
        }
        boolean completed=false;
        try { worldPost(event); completed=true; }
        finally {
            RenderFrame.finishHistory(completed && frameReady);
            if (!completed || !frameReady) RenderFrame.targets.invalidate();
            RenderFrame.targets.finish();
            stages.clear();
            frameReady=false;
            RenderFrame.invalidate();
            RenderProfile.finish();
        }
    }

    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    static void profileHud(net.neoforged.neoforge.client.event.RenderGuiEvent.Post event) {
        RenderProfile.hud(event.getGuiGraphics());
    }

    @Nullable public static com.gaodynasty.gdynworld.api.render.SceneFrame sceneFrame() {
        return RenderSystem.isOnRenderThread() && frameReady ? RenderFrame.publish() : null;
    }

    public static void cameraCut() {
        RenderSystem.assertOnRenderThread();
        RenderFrame.history.cut();
    }

    @Nullable public static com.gaodynasty.gdynworld.api.render.SceneFrame previousFrame() {
        return RenderSystem.isOnRenderThread() && frameReady ? RenderFrame.history.previous() : null;
    }

    static void beginWorld() {
        frameCounter++;
        if (frameReady || stages.planned) {
            RenderFrame.history.clear();
            RenderFrame.targets.invalidate();
        }
        stages.clear();
        frameReady=false;
        shadowTexture=viewTexture=0;
        shadowAttempted=false;
    }

    private static void plan(RenderLevelStageEvent event) {
        postTime=now(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        earlyRegistered=false;
        stages.planned=true;
        for (var effect:ACTIVE) {
            if (effect.shape!=Shaders.Shape.SCREEN) continue;
            if (worldPass(effect)) {
                int phase=PostStages.stage(effect.uniforms.get("PostStage"));
                if (phase==PostStages.HAND) continue;   // 手持物阶段在帧外单独跑
                if (phase>0 && phase<PostStages.FINAL) earlyRegistered=true;
                if (allowedPost(effect)) stages.add(phase,effect);
            } else if (VIEW.equals(effect.shader)) {
                stages.add(PostStages.FINAL,effect);
            }
        }
        boolean routing=false;
        var targets=RenderFrame.targets;
        for (int phase=1;phase<=PostStages.FINAL;phase++) {
            if (!stages.has(phase)) continue;
            for (var effect:stages.at(phase)) {
                if (effect.textures.isEmpty() || !worldPass(effect)) continue;
                if (!routing) {
                    var mc=Minecraft.getInstance();
                    var main=mc.getMainRenderTarget();
                    targets.begin(mc.level,main.width,main.height,RenderFrame.worldHdr());
                    routing=true;
                }
                targets.declare(effect.handle,effect.textures,effect.uniforms.get("TargetSpec"),
                        phase!=PostStages.FINAL && RenderFrame.worldHdr());
            }
        }
        if (routing) targets.prepare();
        else targets.close();
    }

    static void beforeTone() { early(PostStages.BEFORE_TONE); }

    static final String OPAQUE_DEPTH = "OpaqueDepthSampler", WORLD_DEPTH = "WorldDepthSampler";

    /** 每帧一个编号，各种「这一帧拷过没有」用。 */
    static int frameId() { return frameCounter; }

    public static boolean needsOpaqueDepth(ResourceLocation id) { return NEEDS_OPAQUE.contains(id); }

    /** All opaque world geometry is submitted (entities, block entities, banners, glints); translucent terrain not yet. */
    public static void opaque() {
        if (ZoomPass.active()) return;
        ObjectPasses.draw();
        if (com.gaodynasty.gdynworld.internal.client.RenderMode.custom() && wantsOpaqueDepth()) DepthCopy.OPAQUE.copy();
        early(PostStages.OPAQUE);
    }

    private static boolean wantsOpaqueDepth() {
        if (TerrainPasses.wantsOpaqueDepth()) return true;
        for (var i : ACTIVE) if (i.shape == Shaders.Shape.SCREEN && NEEDS_OPAQUE.contains(i.shader)) return true;
        return false;
    }

    // ---- 手持物阶段（GameRendererMixin）：世界画完、原版清深度画手之后，GUI 之前 ----

    /** 原版清深度画手之前：有手持物阶段的通道就记下，要世界深度的先拷一份。 */
    public static void beforeHand() {
        handWanted = false;
        if (ACTIVE.isEmpty() || !com.gaodynasty.gdynworld.internal.client.RenderMode.custom()) return;
        boolean world = false;
        for (var i : ACTIVE) {
            if (!allowedPost(i) || PostStages.stage(i.uniforms.get("PostStage")) != PostStages.HAND) continue;
            handWanted = true;
            if (NEEDS_WORLD_DEPTH.contains(i.shader)) world = true;
        }
        if (world) DepthCopy.WORLD.copy();
    }

    /** 手画完以后。这里的通道读不到命名目标（帧内路由已经结束），可以读 SceneSampler（含手）、DepthSampler（只有手，别处是 1）、WorldDepthSampler。 */
    public static void afterHand(float partial) {
        if (!handWanted) return;
        handWanted = false;
        if (!RenderFrame.beginGroup()) return;
        boolean depth=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_DEPTH_TEST);
        boolean blend=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
        boolean cull=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_CULL_FACE);
        var before=RenderSystem.getShader();
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        try {
            double time = now(partial);
            for (var i : List.copyOf(ACTIVE)) {
                if (!allowedPost(i) || PostStages.stage(i.uniforms.get("PostStage")) != PostStages.HAND) continue;
                if (i.textures.containsKey(PostTargets.OUTPUT) || !bind(i, time, Vec3.ZERO)) continue;
                var handShader = CACHE.get(i.shader);
                RenderFrame.bindPost(handShader, PostStages.HAND);
                var ts = handShader.getUniform("TargetSize");
                if (ts != null) {
                    var main = Minecraft.getInstance().getMainRenderTarget();
                    ts.set((float) main.width, (float) main.height);
                }
                drawPost(i.color);
            }
        } finally {
            RenderSystem.setShader(()->before);
            if(cull) RenderSystem.enableCull();
            if(depth) RenderSystem.enableDepthTest();
            if(blend) RenderSystem.enableBlend();
            RenderFrame.endGroup();
        }
    }

    private static void early(int phase) {
        if (!frameReady || !stages.take(phase) || stages.at(phase).isEmpty()) return;
        boolean fast=Minecraft.getInstance().options.graphicsMode().get()==net.minecraft.client.GraphicsStatus.FAST;
        drawGroup(phase,fast);
    }

    private static int shadow(boolean fast) {
        if (!shadowAttempted) {
            shadowAttempted=true;
            RenderProfile.begin(RenderTimers.Stage.SHADOW);
            try { shadowTexture=RenderFrame.shadow(fast); }
            finally { RenderProfile.end(RenderTimers.Stage.SHADOW); }
        }
        return TerrainViews.available() ? shadowTexture : 0;
    }

    private static void worldPost(RenderLevelStageEvent event) {
        RenderFrame.invalidate();
        if (ACTIVE.isEmpty() && !stages.planned) RenderFrame.targets.close();
        else if (!stages.planned) plan(event);
        boolean scripted=false;
        Instance view=null;
        for (var i:stages.at(PostStages.FINAL)) {
            if (worldPass(i)) scripted=true;
            else if (VIEW.equals(i.shader)) view=i;
        }
        if(!scripted && view==null) return;
        boolean fast=Minecraft.getInstance().options.graphicsMode().get()==net.minecraft.client.GraphicsStatus.FAST;
        if(view!=null) {
            viewOwner=view.handle;
            RenderProfile.begin(RenderTimers.Stage.VIEW);
            try { viewTexture=RenderFrame.view(view.uniforms.get("ViewOrigin"),view.params,fast); }
            finally { RenderProfile.end(RenderTimers.Stage.VIEW); }
        }
        if (!TerrainViews.available()) viewTexture=0;
        if(!scripted) return;
        drawGroup(PostStages.FINAL,fast);
    }

    private static void drawGroup(int phase,boolean fast) {
        if (!RenderFrame.beginGroup()) return;
        try {
            drawChecked(phase,fast);
        } finally { RenderFrame.endGroup(); }
    }

    private static void drawChecked(int phase,boolean fast) {
        boolean depth=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_DEPTH_TEST);
        boolean blend=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
        boolean cull=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_CULL_FACE);
        var before=RenderSystem.getShader();
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        try {
            if (stages.at(phase).isEmpty()) return;
            boolean finalGroup=phase==PostStages.FINAL;
            if (finalGroup) RenderProfile.begin(RenderTimers.Stage.POST);
            try {
                for (var effect:stages.at(phase)) {
                    if (worldPass(effect)) scriptedPass(effect,phase,fast);
                }
            } finally {
                if (finalGroup) RenderProfile.end(RenderTimers.Stage.POST);
            }
        } finally {
            RenderSystem.setShader(()->before);
            if(cull) RenderSystem.enableCull();
            if(depth) RenderSystem.enableDepthTest();
            if(blend) RenderSystem.enableBlend();
        }
    }

    private static void scriptedPass(Instance effect,int phase,boolean fast) {
        if (!frameReady || !RenderFrame.canRoute()) return;
        if (phase<PostStages.PARTICLES && effect.uniforms.containsKey("MaterialInput")) return;
        boolean wantsShadow=effect.uniforms.containsKey("ShadowInput");
        var direction=effect.uniforms.get("ShadowVector");
        if ((wantsShadow || direction!=null) && phase<PostStages.PARTICLES) return;
        if (wantsShadow && direction!=null) return;
        boolean exposure=effect.uniforms.containsKey("ExposureInput");
        if (exposure && (phase!=PostStages.FINAL || !RenderFrame.worldHdr() || WorldExposure.meterTexture()==0)) return;
        boolean secondary=effect.uniforms.containsKey("SecondaryInput");
        if (secondary && (phase!=PostStages.FINAL || viewTexture==0)) return;
        int depthMap=0;
        if (direction!=null || wantsShadow) {
            if (shader(effect.shader)==null) return;
            depthMap=direction==null ? shadow(fast) : RenderFrame.directional(direction,fast);
            if (!TerrainViews.available()) viewTexture=0;
            if (depthMap==0) return;
        }
        if (!bind(effect,postTime,Vec3.ZERO)) return;
        var shader=CACHE.get(effect.shader);
        RenderFrame.bindPost(shader,phase);
        if (depthMap!=0) {
            shader.setSampler("ShadowMap",depthMap);
            if (wantsShadow) shader.safeGetUniform("SunMatrix").set(TerrainViews.lightMatrix());
            shader.safeGetUniform("ShadowMatrix").set(wantsShadow?TerrainViews.lightMatrix():TerrainViews.directionMatrix());
            var light=wantsShadow?RenderFrame.sunlight():TerrainViews.direction();
            shader.safeGetUniform("ShadowDirection").set(light.x,light.y,light.z);
        }
        if (exposure) shader.setSampler("ExposureSampler",WorldExposure.meterTexture());
        if (secondary) {
            shader.setSampler("ViewDepth",TerrainViews.viewDepth());
            shader.safeGetUniform("ViewMatrix").set(TerrainViews.viewMatrix());
            RenderFrame.bindViewOffset(shader);
        }
        var targets=RenderFrame.targets;
        shader.safeGetUniform("TapCount").set(RenderProfile.budget.taps(fast?6:12));
        String output = effect.textures.get(PostTargets.OUTPUT);
        var size = shader.getUniform("TargetSize");
        if (size != null) {
            var main = Minecraft.getInstance().getMainRenderTarget();
            size.set((float)(output == null ? main.width : targets.width(output)),
                    (float)(output == null ? main.height : targets.height(output)));
        }
        boolean timing = RenderProfile.beginPass(output, effect.shader);
        try {
            if (output == null) drawPost(effect.color);
            else targets.draw(output, effect.handle, () -> quad(IDENTITY,1,1,effect.color));
        } finally {
            if (timing) RenderProfile.endPass();
            if (!effect.textures.isEmpty()) targets.consumed(effect.handle,effect.textures);
        }
    }

    private static void drawPost(int color) {
        quad(IDENTITY,1,1,color);
        RenderFrame.colorChanged();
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
        RenderFrame.beginScreen();
        try {
            for (Instance i : List.copyOf(ACTIVE)) {
                if (i.shape != Shaders.Shape.SCREEN || worldPass(i) || !bind(i, now, Vec3.ZERO)) {
                    continue;
                }
                if(VIEW.equals(i.shader)) {
                    if(viewTexture==0 || i.handle!=viewOwner) continue;
                    var s=CACHE.get(VIEW);
                    if(i.params[3]<0) continue;
                    float[] rect=i.uniforms.get("ViewRect");
                    if(rect==null || rect.length!=4) s.safeGetUniform("ViewRect").set(.96f-.28f*h/w,.04f,.28f*h/w,.28f);
                }
                quad(m,w,h,i.color);
                RenderFrame.colorChanged();   // 下一个屏幕效果要看到这一个画上去的
            }
        } finally {
            RenderFrame.endScreen();
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        }
    }

    private static void quad(Matrix4f m,float w,float h,int color) {
        BufferBuilder b=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
        b.addVertex(m,0,0,0).setUv(0,0).setColor(color);
        b.addVertex(m,0,h,0).setUv(0,1).setColor(color);
        b.addVertex(m,w,h,0).setUv(1,1).setColor(color);
        b.addVertex(m,w,0,0).setUv(1,0).setColor(color);
        MeshData mesh=b.build();
        if(mesh!=null) { BufferUploader.drawWithShader(mesh); RenderProfile.draw(); }
    }
    private static final Matrix4f IDENTITY=new Matrix4f();
}
