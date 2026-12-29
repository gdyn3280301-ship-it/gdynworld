package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryUtil;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.lwjgl.opengl.GL43C.*;

/** Render thread only. Write the ordinary BLOCK VBO so shadows and terrain see identical vertices. */
final class PieceCompute {
    private static final String SOURCE = """
        #version 430 core
        layout(local_size_x=128) in;
        layout(std430,binding=0) readonly buffer Source { uint raw[]; };
        layout(std430,binding=1) writeonly buffer Target { uint dst[]; };
        layout(location=0) uniform int count;
        layout(location=1) uniform vec3 lo;
        layout(location=2) uniform vec3 span;
        layout(location=3) uniform float t;
        layout(location=4) uniform int width;
        layout(location=5) uniform int lamps[8];
        vec3 point(uint i) {
            return uintBitsToFloat(uvec3(raw[i],raw[i+1u],raw[i+2u]));
        }
        void main() {
            uint id=gl_GlobalInvocationID.x;
            if (id>=uint(count)) return;
            uint i=id*uint(width), o=id*8u;
            vec3 p=point(i);
            vec3 uv=clamp((p-lo-0.5)/max(span,vec3(1)),0.0,1.0)*step(vec3(1),span);
            vec2 light=vec2(0);
            for (int j=0;j<8;++j) {
                vec3 w=mix(1.0-uv,uv,notEqual(ivec3(j)&ivec3(1,2,4),ivec3(0)));
                light+=w.x*w.y*w.z*vec2(lamps[j]&65535,lamps[j]>>16);
            }
            uint own=raw[i+3u];
            int block=max(int(own&65535u),int(light.x+0.5));
            int sky=max(0,int(own>>16u)-240+int(light.y+0.5));
            dst[o+6u]=uint(block)|(uint(sky)<<16u);
            if (width==10) p+=mix(point(i+4u),point(i+7u),t);
            dst[o]=floatBitsToUint(p.x);
            dst[o+1u]=floatBitsToUint(p.y);
            dst[o+2u]=floatBitsToUint(p.z);
        }
        """;
    private static int program;
    private static long used;
    private static boolean unavailable;
    private int input, target, bytes;
    private boolean changed = true;

    void invalidate() { changed = true; }

    void close() {
        if (input != 0) glDeleteBuffers(input);
        used -= bytes;
        input = target = bytes = 0;
        changed = true;
    }

    static void reset() {
        if (program != 0) glDeleteProgram(program);
        program = 0;
        unavailable = false;
    }

    private static int link() {
        int shader = glCreateShader(GL_COMPUTE_SHADER);
        int id = glCreateProgram();
        try {
            glShaderSource(shader, SOURCE);
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0)
                throw new IllegalStateException(glGetShaderInfoLog(shader));
            glAttachShader(id, shader);
            glLinkProgram(id);
            if (glGetProgrami(id, GL_LINK_STATUS) == 0)
                throw new IllegalStateException(glGetProgramInfoLog(id));
            return id;
        } catch (RuntimeException failure) {
            glDeleteProgram(id);
            throw failure;
        } finally {
            glDeleteShader(shader);
        }
    }

    private static final int SSBO = GL_SHADER_STORAGE_BUFFER;
    private static final int BINDING = GL_SHADER_STORAGE_BUFFER_BINDING;
    private record Binding(int id, long start, long size) {
        Binding(int slot) {
            this(glGetIntegeri(BINDING,slot), glGetInteger64i(GL_SHADER_STORAGE_BUFFER_START,slot),
                glGetInteger64i(GL_SHADER_STORAGE_BUFFER_SIZE,slot));
        }
        void restore(int slot) {
            if (id == 0 || size == 0) glBindBufferBase(SSBO,slot,id);
            else glBindBufferRange(SSBO,slot,id,start,size);
        }
    }

    // The layer VAO is bound and already populated by its first ordinary upload.
    boolean update(byte[] vertices, int[] ownLight, float[] a, float[] b, float t, int[] low, int[] high, int[] lights) {
        int n = vertices.length / 32, width = a == null ? 4 : 10;
        if (unavailable || n < (a == null ? 4096 : 1024) || n > 1_048_576
                || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN || !GdynClientConfig.pieceCompute()
                || !GL.getCapabilities().OpenGL43) return false;
        int need = n * width * 4;
        if (used - bytes + need > (64L << 20)) return false;
        if (target == 0) target = glGetVertexAttribi(0,GL_VERTEX_ATTRIB_ARRAY_BUFFER_BINDING);
        if (target == 0) return false;
        int last = glGetInteger(GL_CURRENT_PROGRAM), bound = glGetInteger(BINDING);
        Binding first = new Binding(0), second = new Binding(1);
        try {
            if (program == 0) program = link();
            if (changed) {
                if (input == 0) input = glGenBuffers();
                glBindBuffer(SSBO,input);
                ByteBuffer data = MemoryUtil.memAlloc(need);
                try {
                    var src = ByteBuffer.wrap(vertices).order(ByteOrder.nativeOrder());
                    for (int i=0; i<n; i++) {
                        int k=i*32;
                        data.putInt(src.getInt(k)).putInt(src.getInt(k+4)).putInt(src.getInt(k+8)).putInt(ownLight==null ? src.getInt(k+24) : ownLight[ownLight.length==1 ? 0 : i]);
                        if (a != null) data.putFloat(a[i*3]).putFloat(a[i*3+1]).putFloat(a[i*3+2])
                                .putFloat(b[i*3]).putFloat(b[i*3+1]).putFloat(b[i*3+2]);
                    }
                    glBufferData(SSBO,data.flip(),GL_DYNAMIC_DRAW);
                    if (glGetBufferParameteri(SSBO,GL_BUFFER_SIZE) != need) return false;
                } finally {
                    MemoryUtil.memFree(data);
                }
                used += need - bytes;
                bytes = need;
                changed = false;
            }
            glUseProgram(program);
            glBindBufferBase(SSBO,0,input);
            glBindBufferBase(SSBO,1,target);
            glUniform1i(0,n);
            glUniform3f(1,low[0],low[1],low[2]);
            glUniform3f(2,high[0]-low[0],high[1]-low[1],high[2]-low[2]);
            glUniform1f(3,t);
            glUniform1i(4,width);
            glUniform1iv(5,lights);
            glDispatchCompute((n+127)/128,1,1);
            glMemoryBarrier(GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT | GL_SHADER_STORAGE_BARRIER_BIT | GL_BUFFER_UPDATE_BARRIER_BIT);
            return true;
        } catch (RuntimeException failure) {
            unavailable = true;
            com.mojang.logging.LogUtils.getLogger().warn("Piece compute unavailable",failure);
            return false;
        } finally {
            first.restore(0);
            second.restore(1);
            glBindBuffer(SSBO,bound);
            glUseProgram(last);
        }
    }
}
