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
 *   <li>每帧只画看得见的：超过 {@link Shaders#RANGE} 格、不在视野里的跳过，最多 {@value #MAX_DRAWN} 个（近的优先）。</li>
 *   <li>地面和公告板在粒子之后画（深度测试开、不写深度、双面），屏幕效果画在 HUD 底下。</li>
 *   <li><b>扭曲</b>：着色器声明了 {@code uniform sampler2D SceneSampler;} 的，画之前把当前画面拷一份给它（每帧最多拷一次，没有扭曲效果就不拷），
 *       着色器按 {@code gl_FragCoord.xy / ScreenSize} 加偏移读背后的画面，就能做热浪、折射、冲击波扭曲、整屏扭曲。</li>
 * </ul>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ShaderFx {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_DRAWN = 64;
    private static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script_shaders");

    private record Instance(long handle, ResourceLocation shader, Shaders.Shape shape, float size, float y, int ticks, int color,
                            float[] params, Vec3 pos, int entity, Vec3 pos2, int entity2, long start) {}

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

    /** 资源包里的着色器：读 json 看要不要当前画面。 */
    private static boolean jsonNeedsScene(ResourceLocation id) {
        try {
            var res = Minecraft.getInstance().getResourceManager().getResource(
                    ResourceLocation.fromNamespaceAndPath(id.getNamespace(), "shaders/core/" + id.getPath() + ".json"));
            if (res.isPresent()) {
                try (var reader = res.get().openAsReader()) {
                    return reader.lines().anyMatch(l -> l.contains(SCENE));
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
            if (!model && json.contains(SCENE)) {
                NEEDS_SCENE.add(id);
            } else {
                NEEDS_SCENE.remove(id);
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
        if (mc.level == null) {
            return;
        }
        stop(handle);
        ACTIVE.add(new Instance(handle, shader, Shaders.shapeOf(look), Shaders.sizeOf(look), Shaders.yOf(look), Shaders.ticksOf(look),
                Shaders.colorOf(look), Shaders.paramsOf(look).clone(), pos, entity, pos2, entity2, mc.level.getGameTime()));
    }

    public static void stop(long handle) {
        ACTIVE.removeIf(i -> i.handle == handle);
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
            if (jsonNeedsScene(id)) {
                NEEDS_SCENE.add(id);
            } else {
                NEEDS_SCENE.remove(id);
            }
        } catch (Exception e) {
            FAILED.add(id);
            LOGGER.error("Script shader {} could not be loaded (expected assets/{}/shaders/core/{}.json)", id, id.getNamespace(), id.getPath(), e);
        }
        return s;
    }

    private static void clearCache() {
        CACHE.values().forEach(ShaderInstance::close);
        CACHE.clear();
        MODEL_CACHE.values().forEach(ShaderInstance::close);
        MODEL_CACHE.clear();
        MODEL_FAILED.clear();
        NEEDS_SCENE.clear();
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

    private static boolean bind(Instance i, double now) {
        ShaderInstance s = shader(i.shader);
        if (s == null) {
            return false;
        }
        double age = Math.max(0, now - i.start);
        s.safeGetUniform("Time").set((float) (age / 20.0));
        s.safeGetUniform("Progress").set(i.ticks > 0 ? (float) Math.min(1.0, age / i.ticks) : 0.0F);
        s.safeGetUniform("Params").set(i.params[0], i.params[1], i.params[2], i.params[3]);
        if (NEEDS_SCENE.contains(i.shader)) {
            copyScene(false);   // 扭曲：给它当前画面（这一帧只拷一次）
            s.setSampler(SCENE, scene.getColorTextureId());
        }
        RenderSystem.setShader(() -> s);
        return true;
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
        List<Instance> drawn = new ArrayList<>();
        List<Vec3> centers = new ArrayList<>();
        List<Vec3> ends = new ArrayList<>();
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
            AABB box = new AABB(c, end).inflate(i.size);
            if (box.getCenter().distanceToSqr(cam) > Shaders.RANGE * Shaders.RANGE || !event.getFrustum().isVisible(box)) {
                continue;
            }
            drawn.add(i);
            centers.add(c);
            ends.add(end);
        }
        if (drawn.isEmpty()) {
            return;
        }
        Integer[] order = new Integer[drawn.size()];
        for (int k = 0; k < order.length; k++) {
            order[k] = k;
        }
        java.util.Arrays.sort(order, java.util.Comparator.comparingDouble(k -> centers.get(k).distanceToSqr(cam)));
        Matrix4f m = event.getPoseStack().last().pose();
        Vector3f left = event.getCamera().getLeftVector(), up = event.getCamera().getUpVector();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try {
            for (int k = 0; k < Math.min(MAX_DRAWN, order.length); k++) {
                Instance i = drawn.get(order[k]);
                if (!bind(i, now)) {
                    continue;
                }
                Vec3 c = centers.get(order[k]).subtract(cam);
                float x = (float) c.x, y = (float) c.y, z = (float) c.z, r = i.size;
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
                    b.addVertex(m, x - sx, y - sy, z - sz).setUv(0, 0).setColor(i.color);
                    b.addVertex(m, x + sx, y + sy, z + sz).setUv(0, 1).setColor(i.color);
                    b.addVertex(m, ex + sx, ey + sy, ez + sz).setUv(1, 1).setColor(i.color);
                    b.addVertex(m, ex - sx, ey - sy, ez - sz).setUv(1, 0).setColor(i.color);
                } else if (i.shape == Shaders.Shape.GROUND) {
                    y += 0.02F;   // 贴地，避免和地面打架
                    b.addVertex(m, x - r, y, z - r).setUv(0, 0).setColor(i.color);
                    b.addVertex(m, x - r, y, z + r).setUv(0, 1).setColor(i.color);
                    b.addVertex(m, x + r, y, z + r).setUv(1, 1).setColor(i.color);
                    b.addVertex(m, x + r, y, z - r).setUv(1, 0).setColor(i.color);
                } else {
                    float lx = left.x() * r, ly = left.y() * r, lz = left.z() * r;
                    float ux = up.x() * r, uy = up.y() * r, uz = up.z() * r;
                    b.addVertex(m, x + lx - ux, y + ly - uy, z + lz - uz).setUv(0, 1).setColor(i.color);
                    b.addVertex(m, x - lx - ux, y - ly - uy, z - lz - uz).setUv(1, 1).setColor(i.color);
                    b.addVertex(m, x - lx + ux, y - ly + uy, z - lz + uz).setUv(1, 0).setColor(i.color);
                    b.addVertex(m, x + lx + ux, y + ly + uy, z + lz + uz).setUv(0, 0).setColor(i.color);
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
                if (i.shape != Shaders.Shape.SCREEN || !bind(i, now)) {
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
