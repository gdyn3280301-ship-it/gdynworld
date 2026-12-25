package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.render.GpuCompute;
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL;
import org.slf4j.Logger;

import static org.lwjgl.opengl.GL43C.*;

/** 计算着色器的 OpenGL 执行（「GPU 执行」层）：编译、绑资源、派发、屏障。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ComputePasses {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<String, Prog> PROGRAMS = new LinkedHashMap<>();
    private static final List<Every> EVERY = new ArrayList<>();
    private static int frameIndex;
    private static int resourceGeneration;

    private ComputePasses() {}

    @Nullable
    public static String unavailable() {
        var caps = GL.getCapabilities();
        if (caps.OpenGL43 || caps.GL_ARB_compute_shader && caps.GL_ARB_shader_image_load_store) return null;
        return "compute_unsupported";
    }

    public static GpuCompute.Program program(String id, @Nullable String source, @Nullable ResourceLocation resource) {
        var old = PROGRAMS.remove(id);
        if (old != null) old.close();
        var p = new Prog(id, source, resource);
        PROGRAMS.put(id, p);
        return p;
    }

    /** 资源重载：资源包里的程序下次派发时重读。 */
    static void onResourceReload() {
        resourceGeneration++;
    }

    @SubscribeEvent
    static void onStage(RenderLevelStageEvent event) {
        if (com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.active()) return;
        GpuCompute.Stage stage;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            stage = GpuCompute.Stage.BEFORE_TERRAIN;
            frameIndex++;
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) stage = GpuCompute.Stage.AFTER_LEVEL;
        else return;
        if (EVERY.isEmpty()) return;
        for (Every e : EVERY.toArray(Every[]::new)) {
            if (e.stage != stage || e.closed) continue;
            try {
                int[] g = e.groups.get();
                if (g != null && g.length >= 3) e.program.dispatch(g[0], g[1], g[2]);
            } catch (RuntimeException error) {
                LOGGER.warn("Compute pass {} failed, stopping it", e.program.id, error);
                e.close();
            }
        }
    }

    public static void purge(Predicate<Class<?>> stale) {
        for (Prog p : PROGRAMS.values().toArray(Prog[]::new)) if (ScriptOwner.stale(stale, p.owner)) p.close();
        for (Every e : EVERY.toArray(Every[]::new)) if (ScriptOwner.stale(stale, e.owner)) e.close();
    }

    public static void clear() {
        for (Prog p : PROGRAMS.values().toArray(Prog[]::new)) p.close();
        EVERY.clear();
    }

    static final class Prog implements GpuCompute.Program {
        final String id;
        final String source;
        final ResourceLocation resource;
        final Class<?> owner = ScriptOwner.caller();
        final Map<String, Supplier<float[]>> uniforms = new LinkedHashMap<>();
        final Map<String, Integer> locations = new LinkedHashMap<>();
        int program, builtFor = -1;
        boolean failed, closed;
        String error;
        /** 现在这个程序是用哪份源码编的。 */
        private String builtText;

        Prog(String id, @Nullable String source, @Nullable ResourceLocation resource) {
            this.id = id;
            this.source = source;
            this.resource = resource;
        }

        @Override public String id() { return id; }
        @Override public String error() { return error; }

        @Override
        public GpuCompute.Program uniform(String name, Supplier<float[]> value) {
            uniforms.put(name, value);
            return this;
        }

        private boolean ensure() {
            String text = source;
            if (resource != null && builtFor != resourceGeneration) {
                text = read(resource);
                if (program != 0 && text != null && text.equals(builtText)) {   // 换了资源，这个程序没变
                    builtFor = resourceGeneration;
                    return true;
                }
                delete();
                failed = false;
            }
            if (program != 0) return true;
            if (failed) return false;
            if (text == null) text = read(resource);
            builtFor = resourceGeneration;
            if (text == null) {
                failed = true;
                error = "missing source " + resource;
                return false;
            }
            int shader = glCreateShader(GL_COMPUTE_SHADER);
            glShaderSource(shader, text);
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) {
                error = glGetShaderInfoLog(shader);
                glDeleteShader(shader);
                failed = true;
                LOGGER.warn("Compute shader {} failed to compile: {}", id, error);
                return false;
            }
            int p = glCreateProgram();
            glAttachShader(p, shader);
            glLinkProgram(p);
            glDeleteShader(shader);
            if (glGetProgrami(p, GL_LINK_STATUS) == GL_FALSE) {
                error = glGetProgramInfoLog(p);
                glDeleteProgram(p);
                failed = true;
                LOGGER.warn("Compute shader {} failed to link: {}", id, error);
                return false;
            }
            program = p;
            builtText = text;
            error = null;
            locations.clear();
            return true;
        }

        @Nullable
        private static String read(ResourceLocation id) {
            var location = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), "shaders/compute/" + id.getPath() + ".comp");
            var res = Minecraft.getInstance().getResourceManager().getResource(location);
            if (res.isEmpty()) return null;
            try (InputStream in = res.get().open()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return null;
            }
        }

        private int loc(String name) {
            return locations.computeIfAbsent(name, n -> glGetUniformLocation(program, n));
        }

        @Override
        public boolean dispatch(int x, int y, int z) {
            if (closed) return false;
            RenderSystem.assertOnRenderThread();
            if (unavailable() != null || x <= 0 || y <= 0 || z <= 0 || !ensure()) return false;
            int previous = glGetInteger(GL_CURRENT_PROGRAM), unit = glGetInteger(GL_ACTIVE_TEXTURE);
            try {
                GpuRes.bindImages(this, program);   // 已 glUseProgram
                int l;
                if ((l = loc("Time")) >= 0) glUniform1f(l, (float) (net.minecraft.Util.getMillis() % 3_600_000L / 1000.0));
                if ((l = loc("FrameIndex")) >= 0) glUniform1ui(l, frameIndex);
                var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
                if ((l = loc("CameraPos")) >= 0) glUniform3f(l, (float) camera.x, (float) camera.y, (float) camera.z);
                if ((l = loc("SunDir")) >= 0) {
                    var sun = com.gaodynasty.gdynworld.api.render.SkyState.current().sun();
                    glUniform3f(l, (float) sun.x, (float) sun.y, (float) sun.z);
                }
                for (var e : uniforms.entrySet()) {
                    if ((l = loc(e.getKey())) < 0) continue;
                    float[] v = e.getValue().get();
                    if (v == null) continue;
                    switch (v.length) {
                        case 1 -> glUniform1f(l, v[0]);
                        case 2 -> glUniform2f(l, v[0], v[1]);
                        case 3 -> glUniform3f(l, v[0], v[1], v[2]);
                        default -> { if (v.length >= 4) glUniform4f(l, v[0], v[1], v[2], v[3]); }
                    }
                }
                glDispatchCompute(x, y, z);
                glMemoryBarrier(GL_SHADER_IMAGE_ACCESS_BARRIER_BIT | GL_TEXTURE_FETCH_BARRIER_BIT | GL_TEXTURE_UPDATE_BARRIER_BIT
                        | GL_BUFFER_UPDATE_BARRIER_BIT | GL_SHADER_STORAGE_BARRIER_BIT);
                RenderProfile.draw();
                return true;
            } finally {
                glUseProgram(previous);
                glActiveTexture(unit);
            }
        }

        @Override
        public RenderHooks.Binding every(GpuCompute.Stage stage, Supplier<int[]> groups) {
            var e = new Every(this, stage, groups);
            EVERY.add(e);
            return e;
        }

        private void delete() {
            if (program != 0) glDeleteProgram(program);
            program = 0;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            delete();
            PROGRAMS.remove(id, this);
            EVERY.removeIf(e -> e.program == this);
        }
    }

    static final class Every implements RenderHooks.Binding {
        final Prog program;
        final GpuCompute.Stage stage;
        final Supplier<int[]> groups;
        final Class<?> owner = ScriptOwner.caller();
        boolean closed;

        Every(Prog program, GpuCompute.Stage stage, Supplier<int[]> groups) {
            this.program = program;
            this.stage = stage;
            this.groups = groups;
        }

        @Override
        public void close() {
            closed = true;
            EVERY.remove(this);
        }
    }
}
