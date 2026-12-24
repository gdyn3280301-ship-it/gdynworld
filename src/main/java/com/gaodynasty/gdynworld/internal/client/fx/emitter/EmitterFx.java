package com.gaodynasty.gdynworld.internal.client.fx.emitter;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.render.SceneLights;
import com.gaodynasty.gdynworld.api.ui.Curve;
import com.gaodynasty.gdynworld.api.ui.Gradient;
import com.gaodynasty.gdynworld.internal.client.RenderMode;
import com.gaodynasty.gdynworld.internal.client.asset.ClientAssets;
import com.gaodynasty.gdynworld.internal.client.fx.EmitterScene;
import com.gaodynasty.gdynworld.internal.client.fx.PassState;
import com.gaodynasty.gdynworld.internal.fx.EmitterNet;
import com.gaodynasty.gdynworld.internal.fx.EmitterSpec;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.DoubleSupplier;

import static org.lwjgl.opengl.GL32C.*;

/**
 * 组合特效的发射层，客户端这边：正在放的发射器、整屏粒子上限和降档、画。
 * 平时粒子的运动由显卡算，一个发射器一次画完；开着光影包或者着色器编不过时改由处理器算，走原版粒子的着色器。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class EmitterFx {
    private EmitterFx() {}

    private static final int TOTAL = 16384, TRAIL_STEPS = 8;
    private static final double FAR = 128;
    private static final float[][] CORNERS = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};

    private static final class Live {
        final EmitterNet.Play play;
        final ClientLevel level;
        final EmitterSim sim;
        final Vec3 origin;
        /** 现在发射口在哪。 */
        Vec3 place;
        final Vector3f direction;
        boolean gone;
        int buffer, view;
        /** 编辑器里预览的，时间由编辑器说了算（秒）。平时是空的，跟着游戏时间走。 */
        final @Nullable DoubleSupplier clock;

        Live(EmitterNet.Play play, ClientLevel level, @Nullable DoubleSupplier clock) {
            this.clock = clock;
            this.play = play;
            this.level = level;
            origin = place = play.pos();
            direction = play.direction();
            sim = new EmitterSim(play.spec(), play.seed(), play.seconds());
        }

        void free() {
            if (view != 0) glDeleteTextures(view);
            if (buffer != 0) glDeleteBuffers(buffer);
            view = buffer = 0;
        }
    }

    private static final List<Live> LIVE = new ArrayList<>();
    private static int program, vao, particles;
    private static boolean failed;
    private static long drawNanos, cardNanos;
    private static final int[] TIMER = new int[2];
    private static boolean timing;
    /** 测试用：不管能不能都让处理器算。 */
    public static boolean onCpu;

    public static void play(EmitterNet.Play p) { play(p, null); }

    public static void play(EmitterNet.Play p, @Nullable DoubleSupplier clock) {
        var level = Minecraft.getInstance().level;
        if (level == null || LIVE.size() >= 256) return;
        remove(p.handle());
        LIVE.add(new Live(p, level, clock));
    }

    /** 马上没有。 */
    public static void remove(long handle) {
        LIVE.removeIf(l -> {
            if (l.play.handle() != handle) return false;
            l.free();
            return true;
        });
    }

    /** 不再喷新的，已经喷出来的走完。 */
    public static void stop(long handle) {
        for (Live l : LIVE) if (l.play.handle() == handle) l.gone = true;
    }

    public static void clear() {
        LIVE.forEach(Live::free);
        LIVE.clear();
        particles = 0;
    }

    /** 现在有多少粒子活着、几个发射器、上一帧画它们花了处理器多久（毫秒）。 */
    public static int particles() { return particles; }
    public static int emitters() { return LIVE.size(); }
    public static double drawMs() { return drawNanos / 1e6; }
    /** 显卡画它们花了多久（毫秒）。有人问过才量，处理器算的时候是 0。 */
    public static double cardMs() {
        asked = 60;
        return cardNanos / 1e6;
    }
    private static int asked;

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (LIVE.isEmpty() || mc.isPaused()) return;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        LIVE.removeIf(l -> {
            boolean drop = l.level != mc.level || l.clock == null && l.sim.done() || l.gone && l.sim.live() == 0 || l.place.distanceToSqr(eye) > 160 * 160;
            if (drop) l.free();
            return drop;
        });
        // 近的先分，整屏用完了远的就少生
        LIVE.sort(Comparator.comparingDouble(l -> l.place.distanceToSqr(eye)));
        float share = EmitterScene.share() * (mc.options.graphicsMode().get() == GraphicsStatus.FAST ? 0.5f : 1);
        float left = TOTAL * share;
        for (Live l : LIVE) {
            double d = Math.sqrt(l.place.distanceToSqr(eye));
            float far = (float) Mth.clamp(1.5 - d / 64, 0.25, 1), want = l.sim.capacity * (share + (1 - share) * Math.max(0, far - 0.75f)) * far;
            float give = Math.min(want, left);
            left -= give;
            l.sim.keep = give / l.sim.capacity;
            BlockPos at = BlockPos.containing(l.place.x, l.place.y + 0.1, l.place.z);
            l.sim.light = l.level.getBrightness(LightLayer.BLOCK, at) + 16 * l.level.getBrightness(LightLayer.SKY, at);
        }
    }

    private static Vector3f relative(Vec3 to, Vec3 from) { return new Vector3f((float) (to.x - from.x), (float) (to.y - from.y), (float) (to.z - from.z)); }

    private static void advance(Live l, float partial) {
        var p = l.play;
        float half = 0.3f, height = 1.8f;
        if (p.entity() >= 0) {
            Entity e = l.level.getEntity(p.entity());
            if (e == null || e.isRemoved()) l.gone = true;
            else {
                l.place = e.getPosition(partial).add(0, p.y(), 0);
                half = e.getBbWidth() / 2;
                height = e.getBbHeight();
            }
        }
        Vec3 end = p.end();
        if (p.endEntity() >= 0) {
            Entity e = l.level.getEntity(p.endEntity());
            if (e != null) end = e.getPosition(partial).add(0, e.getBbHeight() * 0.5, 0);
        }
        double time = l.clock != null ? l.clock.getAsDouble() : (l.level.getGameTime() - p.start() + partial) / 20.0;
        l.sim.place(relative(l.place, l.origin), l.direction, relative(end, l.origin), half, height);
        if (l.gone) l.sim.keep = 0;
        var cursor = new BlockPos.MutableBlockPos();
        l.sim.advance(Math.max(0, time), (x, y, z) -> {
            double wx = l.origin.x + x, wy = l.origin.y + y, wz = l.origin.z + z;
            cursor.set(wx, wy, wz);
            var state = l.level.getBlockState(cursor);
            if (state.isAir()) return false;
            var shape = state.getCollisionShape(l.level, cursor, CollisionContext.empty());
            if (shape.isEmpty()) return false;
            double dx = wx - cursor.getX(), dy = wy - cursor.getY(), dz = wz - cursor.getZ();
            for (var b : shape.toAabbs()) if (b.contains(dx, dy, dz)) return true;
            return false;
        });
    }

    @SubscribeEvent
    static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || LIVE.isEmpty()) return;
        long began = System.nanoTime();
        var mc = Minecraft.getInstance();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 eye = event.getCamera().getPosition();
        particles = 0;
        List<Live> shown = new ArrayList<>();
        for (Live l : LIVE) {
            if (l.level != mc.level) continue;
            advance(l, partial);
            particles += l.sim.live();
            if (l.sim.live() == 0) continue;
            if (l.place.distanceToSqr(eye) < FAR * FAR) shown.add(l);
            if (l.play.spec().light() > 0 && !l.gone) {
                var s = l.play.spec();
                int c = new Gradient(s.color()).sample(0.2f);
                SceneLights.glow(0x454D4954L << 32 ^ l.play.handle(), l.place, c & 0xFFFFFF, s.light() * Math.min(1, l.sim.live() / 8f), 6 + 6 * s.light());
            }
        }
        if (shown.isEmpty()) return;
        shown.sort(Comparator.comparingDouble(l -> -l.place.distanceToSqr(eye)));
        mc.gameRenderer.lightTexture().turnOnLightLayer();
        if (onCpu || failed || !RenderMode.custom()) byProcessor(shown, eye, event.getModelViewMatrix(), partial);
        else {
            boolean measure = asked > 0 && !timing && org.lwjgl.opengl.GL.getCapabilities().OpenGL33;
            if (measure) {
                if (TIMER[0] == 0) glGenQueries(TIMER);
                org.lwjgl.opengl.GL33C.glQueryCounter(TIMER[0], org.lwjgl.opengl.GL33C.GL_TIMESTAMP);
            }
            byCard(shown, eye, event.getModelViewMatrix(), event.getProjectionMatrix());
            if (measure) {
                org.lwjgl.opengl.GL33C.glQueryCounter(TIMER[1], org.lwjgl.opengl.GL33C.GL_TIMESTAMP);
                timing = true;
            } else if (timing && glGetQueryObjecti(TIMER[1], GL_QUERY_RESULT_AVAILABLE) != 0) {
                cardNanos = org.lwjgl.opengl.GL33C.glGetQueryObjecti64(TIMER[1], GL_QUERY_RESULT) - org.lwjgl.opengl.GL33C.glGetQueryObjecti64(TIMER[0], GL_QUERY_RESULT);
                timing = false;
            }
            if (asked > 0) asked--;
        }
        mc.gameRenderer.lightTexture().turnOffLightLayer();
        EmitterScene.drawn();
        drawNanos = System.nanoTime() - began;
    }

    // ---- 贴图 ----

    private static final ResourceLocation DOT = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "emitter_dot"), WHITE = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "emitter_white");
    private static boolean plain;

    /** 没写贴图用一个柔边的圆点；写了还没下载好是 null，先不画。 */
    private static @Nullable ResourceLocation texture(EmitterSpec s) {
        if (!s.texture().isEmpty()) return ClientAssets.texture(s.texture());
        if (!plain) {
            plain = true;
            var dot = new NativeImage(32, 32, false);
            var white = new NativeImage(1, 1, false);
            white.setPixelRGBA(0, 0, -1);
            for (int x = 0; x < 32; x++) for (int y = 0; y < 32; y++) {
                float dx = (x - 15.5f) / 16, dy = (y - 15.5f) / 16, a = Math.max(0, 1 - (float) Math.sqrt(dx * dx + dy * dy));
                dot.setPixelRGBA(x, y, Math.round(255 * a * a * (3 - 2 * a)) << 24 | 0xFFFFFF);
            }
            var smooth = new DynamicTexture(dot);
            smooth.setFilter(true, false);
            Minecraft.getInstance().getTextureManager().register(DOT, smooth);
            Minecraft.getInstance().getTextureManager().register(WHITE, new DynamicTexture(white));
        }
        return s.render() == EmitterSpec.Render.MESH ? WHITE : DOT;
    }

    // ---- 显卡算 ----

    private static int at(String name) { return glGetUniformLocation(program, name); }

    private static void byCard(List<Live> shown, Vec3 eye, Matrix4f view, Matrix4f projection) {
        int depth = shown.stream().anyMatch(l -> l.play.spec().soft()) ? EmitterScene.depth() : 0;
        int lightmap = RenderSystem.getShaderTexture(2);
        glActiveTexture(GL_TEXTURE3);
        int before = glGetInteger(GL_TEXTURE_BINDING_BUFFER);
        glActiveTexture(GL_TEXTURE0);
        try (var saved = new PassState(3); var stack = MemoryStack.stackPush()) {
            if (program == 0) {
                program = PassState.program("emitter", "emitter", new String[0]);
                vao = glGenVertexArrays();
            }
            glUseProgram(program);
            glBindVertexArray(vao);
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glEnable(GL_BLEND);
            glBlendEquation(GL_FUNC_ADD);
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D, lightmap);
            glActiveTexture(GL_TEXTURE2);
            glBindTexture(GL_TEXTURE_2D, depth);
            glUniform1i(at("Texture"), 0);
            glUniform1i(at("Lightmap"), 1);
            glUniform1i(at("SceneDepth"), 2);
            glUniform1i(at("Particles"), 3);
            glUniformMatrix4fv(at("View"), false, view.get(stack.mallocFloat(16)));
            glUniformMatrix4fv(at("Proj"), false, projection.get(stack.mallocFloat(16)));
            glUniform4fv(at("FogColor"), RenderSystem.getShaderFogColor());
            glUniform2f(at("Fog"), RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd());
            glUniform1i(at("FogShape"), RenderSystem.getShaderFogShape().getIndex());
            glUniform4f(at("Tint"), 1, 1, 1, 1);
            for (Live l : shown) {
                EmitterSpec s = l.play.spec();
                var texture = texture(s);
                if (texture == null) continue;
                upload(l);
                glActiveTexture(GL_TEXTURE0);
                glBindTexture(GL_TEXTURE_2D, Minecraft.getInstance().getTextureManager().getTexture(texture).getId());
                boolean add = s.blend() == EmitterSpec.Blend.ADD, solid = s.render() == EmitterSpec.Render.MESH && !add;
                glBlendFuncSeparate(GL_SRC_ALPHA, add ? GL_ONE : GL_ONE_MINUS_SRC_ALPHA, add ? GL_ZERO : GL_ONE, add ? GL_ONE : GL_ONE_MINUS_SRC_ALPHA);
                Vec3 origin = s.local() ? l.place : l.origin;
                glUniform3f(at("Origin"), (float) (origin.x - eye.x), (float) (origin.y - eye.y), (float) (origin.z - eye.z));
                glUniform1f(at("Now"), l.sim.clock());
                glUniform3f(at("Motion"), s.gravity(), s.drag(), s.turbulence());
                glUniform4f(at("Range"), s.scaleMin(), s.scaleMax(), s.spinMin(), s.spinMax());
                float[] sizes = new float[s.size().size() * 2], times = new float[s.color().size()], colors = new float[times.length * 4];
                for (int i = 0; i < s.size().size(); i++) {
                    sizes[i * 2] = s.size().get(i).t();
                    sizes[i * 2 + 1] = s.size().get(i).v();
                }
                for (int i = 0; i < times.length; i++) {
                    int c = s.color().get(i).argb();
                    times[i] = s.color().get(i).t();
                    for (int k = 0; k < 4; k++) colors[i * 4 + k] = (c >> (k == 3 ? 24 : 16 - 8 * k) & 255) / 255f;
                }
                glUniform2fv(at("SizeKeys"), sizes);
                glUniform1fv(at("ColorTimes"), times);
                glUniform4fv(at("Colors"), colors);
                glUniform2i(at("Keys"), s.size().size(), times.length);
                glUniform1i(at("Render"), s.render().ordinal());
                glUniform1f(at("Glow"), s.light());
                glUniform2i(at("Frames"), s.columns(), s.rows());
                glUniform1i(at("Add"), add ? 1 : 0);
                glUniform4f(at("Soft"), projection.m22(), projection.m32(), 0.4f, s.soft() && depth != 0 ? 1 : 0);
                if (s.trailSeconds() > 0) {
                    glUniform1i(at("Solid"), 0);
                    glDepthMask(false);
                    glUniform2f(at("Trail"), s.trailSeconds(), s.trailWidth());
                    glDrawArraysInstanced(GL_TRIANGLES, 0, TRAIL_STEPS * 6, l.sim.capacity);
                }
                glUniform1i(at("Solid"), solid ? 1 : 0);
                glDepthMask(solid);
                glUniform2f(at("Trail"), 0, 0);
                glDrawArraysInstanced(GL_TRIANGLES, 0, s.render() == EmitterSpec.Render.MESH ? 36 : 6, l.sim.capacity);
            }
        } catch (RuntimeException e) {
            failed = true;
            LogUtils.getLogger().error("Emitter shader failed, particles are computed on the CPU instead", e);
        } finally {
            glActiveTexture(GL_TEXTURE3);
            glBindTexture(GL_TEXTURE_BUFFER, before);
            glActiveTexture(GL_TEXTURE0);
        }
    }

    /** 只传改过的那几条。 */
    private static void upload(Live l) {
        var sim = l.sim;
        glActiveTexture(GL_TEXTURE3);
        if (l.buffer == 0) {
            glBindBuffer(GL_ARRAY_BUFFER, l.buffer = glGenBuffers());
            glBufferData(GL_ARRAY_BUFFER, sim.data, GL_DYNAMIC_DRAW);
            glBindTexture(GL_TEXTURE_BUFFER, l.view = glGenTextures());
            glTexBuffer(GL_TEXTURE_BUFFER, GL_RGBA32F, l.buffer);
        } else {
            glBindTexture(GL_TEXTURE_BUFFER, l.view);
            if (sim.dirtyTo > sim.dirtyFrom) {
                glBindBuffer(GL_ARRAY_BUFFER, l.buffer);
                glBufferSubData(GL_ARRAY_BUFFER, sim.dirtyFrom * EmitterSim.STRIDE * 4L,
                        java.util.Arrays.copyOfRange(sim.data, sim.dirtyFrom * EmitterSim.STRIDE, sim.dirtyTo * EmitterSim.STRIDE));
            }
        }
        sim.dirtyFrom = Integer.MAX_VALUE;
        sim.dirtyTo = 0;
    }

    // ---- 处理器算 ----

    private static float fract(float f) { return f - (float) Math.floor(f); }

    private static void byProcessor(List<Live> shown, Vec3 eye, Matrix4f view, float partial) {
        var stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        stack.set(view);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setShader(GameRenderer::getParticleShader);
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        var viewRight = new Vector3f(view.m00(), view.m10(), view.m20());
        var viewUp = new Vector3f(view.m01(), view.m11(), view.m21());
        var p = new Vector3f();
        var v = new Vector3f();
        var right = new Vector3f();
        var up = new Vector3f();
        for (Live l : shown) {
            EmitterSpec s = l.play.spec();
            var texture = texture(s);
            if (texture == null) continue;
            RenderSystem.setShaderTexture(0, texture);
            boolean add = s.blend() == EmitterSpec.Blend.ADD, mesh = s.render() == EmitterSpec.Render.MESH;
            RenderSystem.blendFuncSeparate(GL_SRC_ALPHA, add ? GL_ONE : GL_ONE_MINUS_SRC_ALPHA, add ? GL_ZERO : GL_ONE, add ? GL_ONE : GL_ONE_MINUS_SRC_ALPHA);
            var size = new Curve(s.size());
            var color = new Gradient(s.color());
            Vec3 o = s.local() ? l.place : l.origin;
            float ox = (float) (o.x - eye.x), oy = (float) (o.y - eye.y), oz = (float) (o.z - eye.z), now = l.sim.clock();
            for (int pass = s.trailSeconds() > 0 ? 0 : 1; pass < 2; pass++) {
                RenderSystem.depthMask(pass == 1 && mesh && !add);
                BufferBuilder out = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
                for (int i = 0; i < l.sim.capacity; i++) {
                    if (!l.sim.alive(i, now)) continue;
                    int k = i * EmitterSim.STRIDE;
                    float age = now - l.sim.data[k + 8], life = age / l.sim.data[k + 9], r = l.sim.data[k + 7];
                    float half = size.evaluate(life) * Mth.lerp(fract(r * 37), s.scaleMin(), s.scaleMax());
                    float spin = (s.spinMin() == s.spinMax() ? 0 : fract(r * 17) * 6.2831855f) + Mth.lerp(fract(r * 91), s.spinMin(), s.spinMax()) * age;
                    int argb = color.sample(life), packed = (int) l.sim.data[k + 10], glow = Math.round(s.light() * 15);
                    int light = Math.max(packed & 15, glow) << 4 | (packed >> 4) << 20;
                    if (pass == 0) {
                        trail(out, l.sim, i, now, Math.min(s.trailSeconds(), age), half * s.trailWidth(), ox, oy, oz, argb, light);
                        continue;
                    }
                    l.sim.at(i, now, p);
                    p.add(ox, oy, oz);
                    float sin = Mth.sin(spin), cos = Mth.cos(spin);
                    int frames = s.columns() * s.rows(), f = Math.min(frames - 1, (int) (life * frames));
                    float u0 = f % s.columns() / (float) s.columns(), v0 = f / s.columns() / (float) s.rows(), du = 1f / s.columns(), dv = 1f / s.rows();
                    if (mesh) {
                        cube(out, p, half, sin, cos, u0, v0, du, dv, argb, light, s.light());
                        continue;
                    }
                    boolean stretched = false;
                    float speed = 0;
                    right.set(viewRight);
                    up.set(viewUp);
                    if (s.render() == EmitterSpec.Render.STRETCH) {
                        l.sim.velocity(i, now, v);
                        speed = v.length();
                        if (speed > 0.05f) {
                            stretched = true;
                            up.set(v).div(speed);
                            up.cross(p, v);
                            if (v.lengthSquared() > 1e-10f) right.set(v).normalize();
                        }
                    } else if (s.render() == EmitterSpec.Render.FLAT) {
                        right.set(1, 0, 0);
                        up.set(0, 0, -1);
                    }
                    for (float[] c : CORNERS) {
                        float a = stretched ? c[0] * half : (c[0] * cos - c[1] * sin) * half, b = stretched ? c[1] * (half + speed * 0.05f) : (c[0] * sin + c[1] * cos) * half;
                        out.addVertex(p.x + right.x * a + up.x * b, p.y + right.y * a + up.y * b, p.z + right.z * a + up.z * b)
                                .setUv(u0 + (c[0] * 0.5f + 0.5f) * du, v0 + (0.5f - c[1] * 0.5f) * dv).setColor(argb).setLight(light);
                    }
                }
                var built = out.build();
                if (built != null) BufferUploader.drawWithShader(built);
            }
        }
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.defaultBlendFunc();
        stack.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }

    private static void trail(BufferBuilder out, EmitterSim sim, int i, float now, float back, float width, float ox, float oy, float oz, int argb, int light) {
        var p = new Vector3f();
        var n = new Vector3f();
        var side = new Vector3f();
        float[] row = new float[6], last = new float[6];
        for (int step = 0; step <= TRAIL_STEPS; step++) {
            float along = step / (float) TRAIL_STEPS;
            sim.at(i, now - along * back, p);
            sim.at(i, now - Math.min(1, along + 0.125f) * back, n);
            sim.at(i, now - Math.max(0, along - 0.125f) * back, side);
            p.add(ox, oy, oz);
            side.sub(n).cross(p);
            float len = side.length(), w = len < 1e-6f ? 0 : width * (1 - along) / len;
            for (int k = 0; k < 2; k++) {
                float d = (k * 2 - 1) * w;
                row[k * 3] = p.x + side.x * d;
                row[k * 3 + 1] = p.y + side.y * d;
                row[k * 3 + 2] = p.z + side.z * d;
            }
            if (step > 0) {
                int a = fade(argb, 1 - (step - 1) / (float) TRAIL_STEPS), b = fade(argb, 1 - along);
                out.addVertex(last[0], last[1], last[2]).setUv(0, 0.5f).setColor(a).setLight(light);
                out.addVertex(last[3], last[4], last[5]).setUv(1, 0.5f).setColor(a).setLight(light);
                out.addVertex(row[3], row[4], row[5]).setUv(1, 0.5f).setColor(b).setLight(light);
                out.addVertex(row[0], row[1], row[2]).setUv(0, 0.5f).setColor(b).setLight(light);
            }
            System.arraycopy(row, 0, last, 0, 6);
        }
    }

    private static int fade(int argb, float k) { return Math.round((argb >>> 24) * k) << 24 | argb & 0xFFFFFF; }

    private static void cube(BufferBuilder out, Vector3f p, float half, float sin, float cos, float u0, float v0, float du, float dv, int argb, int light, float glow) {
        var v = new Vector3f();
        var n = new Vector3f();
        for (int face = 0; face < 6; face++) {
            float z = face % 2 == 0 ? 1 : -1;
            int axis = face / 2;
            turn(n, axis, 0, 0, z, sin, cos);
            float shade = Mth.lerp(glow, 0.75f + 0.25f * n.y - 0.15f * Math.abs(n.x), 1);
            int c = argb & 0xFF000000 | Math.round((argb >> 16 & 255) * shade) << 16 | Math.round((argb >> 8 & 255) * shade) << 8 | Math.round((argb & 255) * shade);
            for (float[] q : CORNERS) {
                turn(v, axis, q[0], q[1], z, sin, cos);
                out.addVertex(p.x + v.x * half, p.y + v.y * half, p.z + v.z * half).setUv(u0 + (q[0] * 0.5f + 0.5f) * du, v0 + (0.5f - q[1] * 0.5f) * dv).setColor(c).setLight(light);
            }
        }
    }

    private static void turn(Vector3f out, int axis, float x, float y, float z, float sin, float cos) {
        if (axis == 0) out.set(z, x, y);
        else if (axis == 1) out.set(y, z, x);
        else out.set(x, y, z);
        out.set(out.x * cos + out.z * sin, out.y, out.z * cos - out.x * sin);
        out.set(out.x, out.y * cos - out.z * sin, out.y * sin + out.z * cos);
    }

    @EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    static final class Reload {
        @SubscribeEvent
        static void onReload(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) manager -> {
                if (program != 0) glDeleteProgram(program);
                program = 0;
                failed = plain = false;
            });
        }
    }
}
