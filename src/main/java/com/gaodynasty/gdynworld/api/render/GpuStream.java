package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import com.gaodynasty.gdynworld.internal.client.fx.FeedbackStream;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector4fc;

/**
 * Client render thread only. Each independent record contains two initially zero vec4s.
 * GLSL 150 snippets define update(inout vec4 a, inout vec4 b), point(vec4 a, vec4 b)
 * and vec4 shade(vec4 tint, vec2 uv). See the external persistent-particles example.
 * The point function writes gl_Position, gl_PointSize and Tint. Close on effect teardown.
 */
public interface GpuStream extends AutoCloseable {
    int MAX_INPUTS = 48;

    static GpuStream create(int count, String update, String point, String shade) {
        return new FeedbackStream(count, update, point, shade);
    }

    /** Snapshot one triangle template for all records. vertex(vec4 a, vec4 b, vec3 position,
     * vec2 uv, vec4 color) writes gl_Position and Tint. shade gets interpolated mesh UVs.
     * Opaque mode writes depth without blending. Use discard for cutouts. */
    static GpuStream mesh(int count, Mesh shape, boolean opaque, String update, String vertex, String shade) {
        return new FeedbackStream(count,update,vertex,shade,java.util.Objects.requireNonNull(shape),opaque);
    }

    /** Copy the first vectors * 4 floats for the next simulation step. GLSL reads StreamSize and
     * StreamData[0..StreamSize-1]. Values persist until replaced. Passing zero vectors clears them. */
    void inputs(float[] data, int vectors);

    /** Optional shared texture, e.g. server:textures/fx/sparks. Null clears it.
     * point gets ViewSize in pixels. shade gets StreamTexture and HasTexture. */
    void texture(@javax.annotation.Nullable String id);

    /** Before first draw, retain 2..64 fixed steps for the display vertex shader.
     * sampleA(0) and sampleB(0) are current. SampleCount excludes unwritten history. */
    void samples(int steps);

    /** Advance from elapsed game seconds and render, or return false when the pass is unavailable. */
    boolean draw(WorldDraw draw, Vec3 origin, double seconds, Vector4fc control);
    @Override void close();
}
