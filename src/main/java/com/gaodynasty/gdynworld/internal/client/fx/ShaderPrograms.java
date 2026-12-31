package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Render-thread shader compilation and cache ownership, independent of effect submission. */
final class ShaderPrograms {
    private ShaderPrograms() {}
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String OPAQUE_DEPTH = ShaderFx.OPAQUE_DEPTH, WORLD_DEPTH = ShaderFx.WORLD_DEPTH;
    private static final Map<ResourceLocation, ShaderInstance> CACHE = new HashMap<>();
    private static final Set<ResourceLocation> FAILED = new HashSet<>();
    private static final Set<ResourceLocation> NEEDS_SCENE = new HashSet<>();
    private static final Set<ResourceLocation> NEEDS_DEPTH = new HashSet<>();
    private static final Set<ResourceLocation> NEEDS_VIEW = new HashSet<>();
    /** 声明了 OpaqueDepthSampler / WorldDepthSampler 的（任何格式的程序）。 */
    private static final Set<ResourceLocation> NEEDS_OPAQUE = new HashSet<>();
    private static final Set<ResourceLocation> NEEDS_WORLD_DEPTH = new HashSet<>();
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
        BLENDS.remove(id);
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
            int[] pendingBlend = null;
            if(src.json().isBlank()) json=generatedJson(src,id,program,kind);
            else {
                var descriptor=com.google.gson.JsonParser.parseString(src.json()).getAsJsonObject();
                // The files refer to their stable ID. Only this compilation uses the versioned program.
                for(String stage:List.of("fragment","vertex")) {
                    if(descriptor.has(stage) && id.toString().equals(descriptor.get(stage).getAsString()))
                        descriptor.addProperty(stage,id.getNamespace()+":"+program);
                }
                json=descriptor.toString();
                if (kind == QUAD) pendingBlend = readBlend(descriptor);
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
                setBlend(id, pendingBlend);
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
    @Nullable
    static ShaderInstance shader(ResourceLocation id) {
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
            var resources = Minecraft.getInstance().getResourceManager();
            String json = readText(resources, id.withPath("shaders/core/" + id.getPath() + ".json"));
            int[] blend = readBlend(com.google.gson.JsonParser.parseString(json).getAsJsonObject());
            s = new ShaderInstance(resources, id, DefaultVertexFormat.POSITION_TEX_COLOR);
            CACHE.put(id, s);
            mark(NEEDS_SCENE, id, json.contains(RenderFrame.SCENE));
            mark(NEEDS_DEPTH, id, json.contains(RenderFrame.DEPTH));
            mark(NEEDS_VIEW, id, json.contains("ViewSampler"));
            mark(NEEDS_OPAQUE, id, json.contains(OPAQUE_DEPTH));
            mark(NEEDS_WORLD_DEPTH, id, json.contains(WORLD_DEPTH));
            setBlend(id, blend);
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
    /** 着色器 json 里写的混合方式（源、目标），没写或就是默认的不在里面。原版读到这一段是不理的。 */
    private static final Map<ResourceLocation, int[]> BLENDS = new HashMap<>();

    private static void setBlend(ResourceLocation id, int[] factors) {
        if (factors == null) BLENDS.remove(id);
        else BLENDS.put(id, factors);
    }

    private static int[] readBlend(@Nullable com.google.gson.JsonObject json) {
        if (json == null || !json.has("blend")) return null;
        var b = json.getAsJsonObject("blend");
        int src = factor(b, "srcrgb", 770), dst = factor(b, "dstrgb", 771);
        return src != 770 || dst != 771 ? new int[]{src, dst} : null;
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

    static void blend(ResourceLocation id) {
        int[] b = BLENDS.get(id);
        if (b == null) RenderSystem.defaultBlendFunc();
        else RenderSystem.blendFuncSeparate(b[0], b[1], 0, 1);
    }

    static ShaderInstance cached(ResourceLocation id) { return CACHE.get(id); }
    static boolean needsView(ResourceLocation id) { return NEEDS_VIEW.contains(id); }
    static boolean needsScene(ResourceLocation id) { return NEEDS_SCENE.contains(id); }
    static boolean needsDepth(ResourceLocation id) { return NEEDS_DEPTH.contains(id); }
    static boolean needsOpaque(ResourceLocation id) { return NEEDS_OPAQUE.contains(id); }
    static boolean needsWorldDepth(ResourceLocation id) { return NEEDS_WORLD_DEPTH.contains(id); }

    static void clear() {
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
        BLENDS.clear();
        FAILED.clear();
    }

    static void retryFailures() {
        FAILED.clear();   // 上次没编成的再试一次
        MODEL_FAILED.clear();
        BLOCK_FAILED.clear();
        PARTICLE_FAILED.clear();
        SODIUM_FAILED.clear();
    }

    static void disconnect() {
        for (String name : SOURCES.keySet()) {
            forget(ResourceLocation.parse(name));
        }
        SOURCES.clear();
        VERSIONS.clear();
    }
}
