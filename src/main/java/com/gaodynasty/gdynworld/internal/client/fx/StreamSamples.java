package com.gaodynasty.gdynworld.internal.client.fx;

import static org.lwjgl.opengl.GL32C.*;

/** One GPU-only circular buffer per opted-in stream, ordered by simulation step. */
final class StreamSamples implements AutoCloseable {
    private final int capacity, lanes, count, frameBytes;
    private int buffer, texture, sampler, newest, length;
    private int head = -1, valid;

    StreamSamples(int steps, int count, boolean signals) {
        lanes = signals ? 3 : 2;
        if (steps < 2 || steps > 64 || (long)steps*count*lanes > 1048576)
            throw new IllegalArgumentException("GPU stream sample limits");
        capacity = steps;
        this.count = count;
        frameBytes = count*lanes*16;
    }

    String vertexSource(boolean mesh) {
        return """
                uniform samplerBuffer SampleBuffer;
                uniform int SampleHead, SampleCount;
                vec4 streamSample(int age, int lane) {
                    if (age < 0 || age >= SampleCount) return vec4(0);
                    int frame = (SampleHead + %1$d - age) %% %1$d;
                    return texelFetch(SampleBuffer,(frame*%2$d+%3$s)*%4$d+lane);
                }
                vec4 sampleA(int age) { return streamSample(age,0); }
                vec4 sampleB(int age) { return streamSample(age,1); }
                """.formatted(capacity,count,mesh ? "gl_InstanceID" : "gl_VertexID",lanes);
    }

    void allocate(int display) {
        if (capacity*count*lanes > glGetInteger(GL_MAX_TEXTURE_BUFFER_SIZE))
            throw new IllegalArgumentException("GPU sample buffer exceeds device limit");
        sampler = glGetUniformLocation(display,"SampleBuffer");
        newest = glGetUniformLocation(display,"SampleHead");
        length = glGetUniformLocation(display,"SampleCount");
        glBindBuffer(GL_COPY_WRITE_BUFFER,buffer = glGenBuffers());
        glBufferData(GL_COPY_WRITE_BUFFER,(long)capacity*frameBytes,GL_STREAM_COPY);
        if (glGetBufferParameteri(GL_COPY_WRITE_BUFFER,GL_BUFFER_SIZE) != capacity*frameBytes)
            throw new IllegalStateException("GPU sample allocation failed");
        glActiveTexture(GL_TEXTURE4);
        glBindTexture(GL_TEXTURE_BUFFER,texture = glGenTextures());
        glTexBuffer(GL_TEXTURE_BUFFER,GL_RGBA32F,buffer);
        glActiveTexture(GL_TEXTURE0);
    }

    void reset() { valid = 0; }

    void capture(int source) {
        head = (head+1)%capacity;
        glBindBuffer(GL_ARRAY_BUFFER,source);
        glBindBuffer(GL_COPY_WRITE_BUFFER,buffer);
        glCopyBufferSubData(GL_ARRAY_BUFFER,GL_COPY_WRITE_BUFFER,0L,(long)head*frameBytes,frameBytes);
        valid = Math.min(capacity,valid+1);
    }

    void bind() {
        glActiveTexture(GL_TEXTURE4);
        glBindTexture(GL_TEXTURE_BUFFER,texture);
        glActiveTexture(GL_TEXTURE0);
        glUniform1i(sampler,4);
        glUniform1i(newest,head);
        glUniform1i(length,valid);
    }

    static final class Binding implements AutoCloseable {
        private final int write = glGetInteger(GL_COPY_WRITE_BUFFER);
        private final int saved;
        Binding() {
            glActiveTexture(GL_TEXTURE4);
            saved = glGetInteger(GL_TEXTURE_BINDING_BUFFER);
            glActiveTexture(GL_TEXTURE0);
        }
        @Override public void close() {
            glBindBuffer(GL_COPY_WRITE_BUFFER,write);
            glActiveTexture(GL_TEXTURE4);
            glBindTexture(GL_TEXTURE_BUFFER,saved);
            glActiveTexture(GL_TEXTURE0);
        }
    }

    @Override public void close() {
        if (texture != 0) glDeleteTextures(texture);
        if (buffer != 0) glDeleteBuffers(buffer);
        texture = buffer = valid = 0;
        head = -1;
    }
}
