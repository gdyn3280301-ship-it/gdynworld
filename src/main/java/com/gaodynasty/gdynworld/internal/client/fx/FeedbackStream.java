package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.GpuStream;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.joml.Vector4fc;
import java.util.HashSet;
import java.util.Set;
import static org.lwjgl.opengl.GL32C.*;

/** OpenGL 3.2 ping-pong transform feedback. No CPU particle copies after initialization. */
public final class FeedbackStream implements GpuStream {
    private static final Set<FeedbackStream> live = new HashSet<>();
    private static final String ENVIRONMENT = "#moj_import <gdynworld:stream_environment.glsl>";
    private static final String LIGHT = "#moj_import <gdynworld:stream_light.glsl>";
    private static final String SCENE = "#moj_import <gdynworld:stream_scene.glsl>";
    private static final String DEPTH = "#moj_import <gdynworld:stream_depth.glsl>";
    private static final String HISTORY = "#moj_import <gdynworld:stream_history.glsl>";
    private static final String COMMON = """
            #version 150
            uniform vec4 Control;
            uniform float Time;
            """;
    private static final String INPUT = COMMON + "in vec4 StateA, StateB;\n";
    private final int count;
    private final Class<?> owner = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.caller();
    private final String update, point, shade;
    private final boolean environment, depthStep, depthDraw;
    private final boolean lighting, scene;
    private int lightData, lightCenter, skyDarken, sceneSampler, hasScene;
    private int[] uploadedLights;
    private final boolean history;
    private final int[] records;
    private final StreamMesh mesh;
    private StreamSamples samples;
    private int previousSampler;
    private final org.joml.Matrix4f inverse = new org.joml.Matrix4f();
    private int stepVP, stepOrigin, stepInverse, stepValid, drawInverse, drawValid;
    private int cells, center;
    private int[] uploaded;
    private final int[] buffers = new int[2], arrays = new int[2];
    private final float[] matrix = new float[16];
    private final float[] data = new float[MAX_INPUTS * 4];
    private int dataLocation, sizeLocation, size;
    private boolean dirty;
    private int simulation, display, current;
    private String textureId;
    private int sampler, hasTexture, viewSize;
    private int stepTime, stepDt, stepControl, drawTime, drawControl, projection, origin;
    private long step = -1;
    private boolean closed;

    public FeedbackStream(int count, String update, String point, String shade) {
        this(count,update,point,shade,null,false);
    }

    public FeedbackStream(int count, String update, String point, String shade,
                          com.gaodynasty.gdynworld.api.script.client.Mesh shape, boolean opaque) {
        if (count < 1 || count > 16384 || update.length() > 65536 || point.length() > 65536 || shade.length() > 65536)
            throw new IllegalArgumentException("GPU stream limits");
        this.count = count;
        this.update = update;
        this.environment = update.contains(ENVIRONMENT);
        lighting = point.contains(LIGHT);
        scene = shade.contains(SCENE);
        history = update.contains(HISTORY);
        mesh = shape == null ? null : new StreamMesh(shape,count,opaque);
        records = history || mesh != null ? new int[2] : null;
        depthStep = update.contains(DEPTH);
        depthDraw = shade.contains(DEPTH);
        this.point = point;
        this.shade = shade;
    }

    @Override public void samples(int steps) {
        if (closed || simulation != 0) throw new IllegalStateException("Configure samples before drawing");
        samples = new StreamSamples(steps,count,history);
    }

    @Override public void inputs(float[] values, int vectors) {
        if (closed) throw new IllegalStateException("closed GPU stream");
        if (vectors < 0 || vectors > MAX_INPUTS || values.length < vectors*4)
            throw new IllegalArgumentException("GPU stream input size");
        for (int i=0; i<vectors*4; i++)
            if (!Float.isFinite(values[i])) throw new IllegalArgumentException("nonfinite GPU stream input");
        System.arraycopy(values, 0, data, 0, vectors*4);
        if (vectors < size) java.util.Arrays.fill(data, vectors*4, size*4, 0);
        size = vectors;
        dirty = true;
    }

    @Override public void texture(@javax.annotation.Nullable String id) {
        if (closed) throw new IllegalStateException("closed GPU stream");
        textureId = id;
    }

    private int program(String vertex, String fragment) {
        int id = glCreateProgram();
        try {
            PassState.compile(id, GL_VERTEX_SHADER, vertex);
            boolean template = fragment != null && mesh != null;
            glBindAttribLocation(id, 0, template ? "MeshPosition" : "StateA");
            glBindAttribLocation(id, 1, template ? "MeshUV" : "StateB");
            if (template) glBindAttribLocation(id,2,"MeshColor");
            if (fragment == null)
                glTransformFeedbackVaryings(id, !history ? new String[]{"NextA","NextB"}
                        : new String[]{"NextA","NextB","NextSignal"}, GL_INTERLEAVED_ATTRIBS);
            else PassState.compile(id, GL_FRAGMENT_SHADER, fragment);
            glLinkProgram(id);
            if (glGetProgrami(id, GL_LINK_STATUS) == 0) throw new IllegalStateException(glGetProgramInfoLog(id));
            return id;
        } catch (RuntimeException | Error ex) {
            glDeleteProgram(id);
            throw ex;
        }
    }

    private void allocate() {
        String source = update;
        String fragment = shade;
        String vertex = point;
        try {
            if (lighting) vertex = vertex.replace(LIGHT, PassState.resources.read("stream_light.glsl"));
            if (scene) fragment = fragment.replace(SCENE, PassState.resources.read("stream_scene.glsl"));
            if (environment) source = source.replace(ENVIRONMENT, PassState.resources.read("stream_environment.glsl"));
            if (history) source = source.replace(HISTORY, PassState.resources.read("stream_history.glsl"));
            if (depthStep || depthDraw) {
                String helper = PassState.resources.read("stream_depth.glsl");
                source = source.replace(DEPTH, "#define STREAM_UPDATE\n" + helper);
                fragment = fragment.replace(DEPTH, helper);
            }
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        simulation = program(INPUT + "uniform vec4 StreamData[" + MAX_INPUTS + "];\n" + """
                uniform int StreamSize;
                out vec4 NextA, NextB;
                uniform float Dt;
                """ + source + "\n" + """
                void main() {
                    vec4 a = StateA, b = StateB;
                    update(a,b);
                    NextA = a; NextB = b;
                """ + (!history ? "" : "NextSignal = StreamSignal;\n") + """
                    gl_Position = vec4(0,0,0,1);
                }
                """, null);
        String displayInput = mesh == null ? INPUT : COMMON + """
                in vec3 MeshPosition;
                in vec2 MeshUV;
                in uint MeshColor;
                out vec2 ParticleUV;
                uniform samplerBuffer StreamRecords;
                """;
        String main = mesh == null ? "void main(){point(StateA,StateB);}" : """
                void main() {
                    int i = gl_InstanceID * %d;
                    vec4 rgba = vec4((MeshColor>>16u)&255u,(MeshColor>>8u)&255u,MeshColor&255u,MeshColor>>24u)/255.0;
                    ParticleUV = MeshUV;
                    vertex(texelFetch(StreamRecords,i),texelFetch(StreamRecords,i+1),MeshPosition,MeshUV,rgba);
                }
                """.formatted(history ? 3 : 2);
        if (samples != null) displayInput += samples.vertexSource(mesh != null);
        display = program(displayInput + """
                uniform mat4 ViewProjection;
                uniform vec3 Origin;
                uniform vec2 ViewSize;
                out vec4 Tint;
                """ + vertex + "\n" + main, """
                #version 150
                in vec4 Tint;
                uniform sampler2D StreamTexture;
                uniform bool HasTexture;
                out vec4 Pixel;
                """ + (mesh == null ? "" : "in vec2 ParticleUV;\n") + fragment +
                "\nvoid main(){Pixel=shade(Tint," + (mesh == null ? "gl_PointCoord" : "ParticleUV") + ");}");
        if (mesh != null) mesh.allocate(display);
        if (samples != null) samples.allocate(display);
        if (depthStep) {
            stepVP = glGetUniformLocation(simulation,"ViewProjection");
            stepOrigin = glGetUniformLocation(simulation,"Origin");
            stepInverse = glGetUniformLocation(simulation,"InverseVP");
            stepValid = glGetUniformLocation(simulation,"HasDepth");
        }
        if (depthDraw) {
            drawInverse = glGetUniformLocation(display,"InverseVP");
            drawValid = glGetUniformLocation(display,"HasDepth");
        }
        stepTime = glGetUniformLocation(simulation,"Time");
        if (history) previousSampler = glGetUniformLocation(simulation,"PreviousStream");
        stepDt = glGetUniformLocation(simulation,"Dt");
        stepControl = glGetUniformLocation(simulation,"Control");
        dataLocation = glGetUniformLocation(simulation,"StreamData[0]");
        sizeLocation = glGetUniformLocation(simulation,"StreamSize");
        cells = glGetUniformLocation(simulation,"WorldCells[0]");
        center = glGetUniformLocation(simulation,"WorldCenter");
        drawTime = glGetUniformLocation(display,"Time");
        if (lighting) {
            lightData = glGetUniformLocation(display,"StreamLights[0]");
            lightCenter = glGetUniformLocation(display,"LightCenter");
            skyDarken = glGetUniformLocation(display,"SkyDarken");
        }
        if (scene) {
            sceneSampler = glGetUniformLocation(display,"StreamScene");
            hasScene = glGetUniformLocation(display,"HasScene");
        }
        viewSize = glGetUniformLocation(display,"ViewSize");
        sampler = glGetUniformLocation(display,"StreamTexture");
        hasTexture = glGetUniformLocation(display,"HasTexture");
        drawControl = glGetUniformLocation(display,"Control");
        projection = glGetUniformLocation(display,"ViewProjection");
        origin = glGetUniformLocation(display,"Origin");
        int stride = history ? 48 : 32;
        for (int i=0; i<2; i++) {
            glBindVertexArray(arrays[i] = glGenVertexArrays());
            glBindBuffer(GL_ARRAY_BUFFER, buffers[i] = glGenBuffers());
            if (i == 0) glBufferData(GL_ARRAY_BUFFER, new float[count*stride/4], GL_STREAM_COPY);
            else glBufferData(GL_ARRAY_BUFFER, (long)count*stride, GL_STREAM_COPY);
            if (glGetBufferParameteri(GL_ARRAY_BUFFER, GL_BUFFER_SIZE) != count*stride)
                throw new IllegalStateException("GPU stream allocation failed");
            if (records != null) {
                glActiveTexture(GL_TEXTURE3);
                glBindTexture(GL_TEXTURE_BUFFER, records[i] = glGenTextures());
                glTexBuffer(GL_TEXTURE_BUFFER, GL_RGBA32F, buffers[i]);
                glActiveTexture(GL_TEXTURE0);
            }
            for (int j=0; j<2; j++) {
                glEnableVertexAttribArray(j);
                glVertexAttribPointer(j, 4, GL_FLOAT, false, stride, j*16L);
            }
        }
        live.add(this);
    }

    @Override public boolean draw(WorldDraw draw, Vec3 origin, double seconds, Vector4fc control) {
        if (closed || !RenderFrame.canRoute()) return false;
        EffectBlocks.Snapshot snapshot = null;
        if (lighting || environment && step < Math.floor(seconds*60)) {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            if (level == null || !Double.isFinite(origin.lengthSqr())) return false;
            snapshot = EffectBlocks.snapshot(level, origin, lighting);
        }
        draw.flush();
        var resource = textureId == null ? null :
                com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.texture(textureId);
        int texture = resource == null ? 0 :
                net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(resource).getId();
        int visible = RenderProfile.budget.particles(count);
        boolean needsDepth = depthDraw || depthStep && step < Math.floor(seconds*60);
        boolean captured = RenderFrame.captureStream(scene,needsDepth);
        boolean ok = render(RenderFrame.viewProjection, origin.subtract(draw.camera()), seconds, control, visible,
                snapshot, captured && needsDepth ? RenderFrame.depthTexture() : 0, texture,
                captured && scene ? RenderFrame.streamColor() : 0);
        if (ok && mesh != null && mesh.opaque) RenderFrame.invalidate();
        else if (ok) RenderFrame.colorChanged();
        return ok;
    }

    boolean render(Matrix4fc vp, Vec3 offset, double seconds, Vector4fc control, int visible, EffectBlocks.Snapshot snapshot) {
        return render(vp,offset,seconds,control,visible,snapshot,0);
    }

    boolean render(Matrix4fc vp, Vec3 offset, double seconds, Vector4fc control, int visible,
                   EffectBlocks.Snapshot snapshot, int depth) {
        return render(vp,offset,seconds,control,visible,snapshot,depth,0);
    }

    boolean render(Matrix4fc vp, Vec3 offset, double seconds, Vector4fc control, int visible,
                   EffectBlocks.Snapshot snapshot, int depth, int texture) {
        return render(vp,offset,seconds,control,visible,snapshot,depth,texture,0);
    }

    boolean render(Matrix4fc vp, Vec3 offset, double seconds, Vector4fc control, int visible,
                   EffectBlocks.Snapshot snapshot, int depth, int texture, int color) {
        if (lighting && (snapshot == null || snapshot.lights() == null)) return false;
        if (closed || !(seconds >= 0 && seconds <= 1e9) || !control.isFinite()
                || !Double.isFinite(offset.lengthSqr()) || visible < 1 || visible > count
                || simulation == 0 && live.size() >= 8) return false;
        if (glIsEnabled(GL_RASTERIZER_DISCARD) || glGetIntegeri(GL_TRANSFORM_FEEDBACK_BUFFER_BINDING,0) != 0)
            return false;
        int oldBuffer = glGetInteger(GL_TRANSFORM_FEEDBACK_BUFFER_BINDING);
        boolean sized = glIsEnabled(GL_PROGRAM_POINT_SIZE);
        try (var state = new PassState(scene ? 3 : 2);
             var binding = records == null ? null : new RecordBinding();
             var sampleBinding = samples == null ? null : new StreamSamples.Binding()) {
            if (simulation == 0) allocate();
            long target = (long)Math.floor(seconds*60);
            if (target < step) return false;
            if (depthStep || depthDraw) {
                if (depth != 0 && !inverse.set(vp).invert().isFinite()) depth = 0;
                // PassState selects and restores texture unit zero. Samplers default to zero.
                glBindTexture(GL_TEXTURE_2D,depth);
            }
            // Drop long stalls rather than issuing an unbounded backlog of simulation draws.
            if (step < target) {
                if (environment && snapshot == null) return false;
                if (samples != null && step < target-4) samples.reset();
                step = Math.max(step, target-4);
                glEnable(GL_RASTERIZER_DISCARD);
                glUseProgram(simulation);
                if (history) glUniform1i(previousSampler, 3);
                if (depthStep) {
                    glUniform1i(stepValid,depth != 0 ? 1 : 0);
                    glUniformMatrix4fv(stepVP,false,vp.get(matrix));
                    glUniform3f(stepOrigin,(float)offset.x,(float)offset.y,(float)offset.z);
                    if (depth != 0) glUniformMatrix4fv(stepInverse,false,inverse.get(matrix));
                }
                if (dirty) {
                    if (dataLocation >= 0) glUniform4fv(dataLocation, data);
                    glUniform1i(sizeLocation, size);
                    dirty = false;
                }
                if (environment) {
                    if (uploaded != snapshot.cells()) {
                        glUniform4uiv(cells, snapshot.cells());
                        uploaded = snapshot.cells();
                    }
                    glUniform3f(center, snapshot.x(), snapshot.y(), snapshot.z());
                }
                uniform(stepControl, control);
                glUniform1f(stepDt, 1f/60);

                while (step < target) {
                    glUniform1f(stepTime, ++step / 60f);
                    glBindVertexArray(arrays[current]);
                    if (history) {
                        glActiveTexture(GL_TEXTURE3);
                        glBindTexture(GL_TEXTURE_BUFFER, records[current]);
                        glActiveTexture(GL_TEXTURE0);
                    }
                    glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER, 0, buffers[1-current]);
                    glBeginTransformFeedback(GL_POINTS);
                    try { glDrawArrays(GL_POINTS, 0, count); }
                    finally { glEndTransformFeedback(); }
                    current = 1-current;
                    if (samples != null) samples.capture(buffers[current]);
                }
                glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER, 0, 0);
                glDisable(GL_RASTERIZER_DISCARD);
            }
            glUseProgram(display);
            if (samples != null) samples.bind();
            if (lighting) {
                if (uploadedLights != snapshot.lights()) {
                    glUniform4uiv(lightData,snapshot.lights());
                    uploadedLights = snapshot.lights();
                }
                glUniform3f(lightCenter,snapshot.x(),snapshot.y(),snapshot.z());
                glUniform1f(skyDarken,snapshot.skyDarken());
            }
            if (scene) {
                glActiveTexture(GL_TEXTURE2);
                glBindTexture(GL_TEXTURE_2D,color);
                glActiveTexture(GL_TEXTURE0);
                glUniform1i(sceneSampler,2);
                glUniform1i(hasScene,color != 0 ? 1 : 0);
            }
            state.uploadViewSize(viewSize);
            if (sampler >= 0) {
                glActiveTexture(GL_TEXTURE1);
                glBindTexture(GL_TEXTURE_2D, texture);
                glActiveTexture(GL_TEXTURE0);
                glUniform1i(sampler,1);
            }
            glUniform1i(hasTexture,texture != 0 ? 1 : 0);
            if (depthDraw) {
                glUniform1i(drawValid,depth != 0 ? 1 : 0);
                if (depth != 0) glUniformMatrix4fv(drawInverse,false,inverse.get(matrix));
            }
            uniform(drawControl, control);
            glUniform1f(drawTime, (float)seconds);
            glUniform3f(origin, (float)offset.x,(float)offset.y,(float)offset.z);
            glUniformMatrix4fv(projection, false, vp.get(matrix));
            glEnable(GL_PROGRAM_POINT_SIZE);
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            boolean opaque = mesh != null && mesh.opaque;
            glDepthMask(opaque);
            if (!opaque) {
                glEnable(GL_BLEND);
                glBlendEquation(GL_FUNC_ADD);
                glBlendFuncSeparate(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA,GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
            }
            if (mesh != null) mesh.draw(records[current],visible);
            else {
                glBindVertexArray(arrays[current]);
                glDrawArrays(GL_POINTS,0,visible);
            }
            return true;
        } catch (RuntimeException | Error ex) {
            close();
            throw ex;
        } finally {
            glDisable(GL_RASTERIZER_DISCARD);
            if (!sized) glDisable(GL_PROGRAM_POINT_SIZE);
            glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER, 0, 0);
            glBindBuffer(GL_TRANSFORM_FEEDBACK_BUFFER, oldBuffer);
        }
    }

    private static final class RecordBinding implements AutoCloseable {
        private final int saved;
        RecordBinding() {
            glActiveTexture(GL_TEXTURE3);
            saved = glGetInteger(GL_TEXTURE_BINDING_BUFFER);
            glActiveTexture(GL_TEXTURE0);
        }
        @Override public void close() {
            glActiveTexture(GL_TEXTURE3);
            glBindTexture(GL_TEXTURE_BUFFER, saved);
            glActiveTexture(GL_TEXTURE0);
        }
    }

    private static void uniform(int location, Vector4fc c) {
        glUniform4f(location, c.x(), c.y(), c.z(), c.w());
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        free();
    }

    /** 让出世界渲染（光影包打开、自定义渲染关掉）：显存放掉，句柄还能用，下次画从初始状态重新开始。 */
    static void release() {
        for (var stream : Set.copyOf(live)) stream.free();
    }

    private void free() {
        uploaded = null;
        uploadedLights = null;
        if (mesh != null) mesh.close();
        if (samples != null) samples.close();
        live.remove(this);
        if (simulation != 0) glDeleteProgram(simulation);
        if (display != 0) glDeleteProgram(display);
        for (int i=0; i<2; i++) {
            if (arrays[i] != 0) glDeleteVertexArrays(arrays[i]);
            if (records != null && records[i] != 0) glDeleteTextures(records[i]);
            if (buffers[i] != 0) glDeleteBuffers(buffers[i]);
            arrays[i] = buffers[i] = 0;
            if (records != null) records[i] = 0;
        }
        simulation = display = current = 0;
        step = -1;
        dirty = size > 0;
    }

    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        for (var stream : Set.copyOf(live)) if (com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.stale(stale, stream.owner)) stream.close();
    }

    public static void clearAll() {
        for (var stream : Set.copyOf(live)) stream.close();
    }
}
